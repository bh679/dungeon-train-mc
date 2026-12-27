#!/usr/bin/env python3
"""Unit tests for build-serverpack.py: which files reach the server pack, and the manifest format.

No network. The module is loaded by path because its filename has a hyphen. Hand-rolled runner
(no pytest needed) so it runs on a bare CI runner.

Run: python3 scripts/modpack/test_build_serverpack.py   (or via pytest)
"""
import importlib.util
import os
import sys
import tempfile
import zipfile
from pathlib import Path

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(os.path.dirname(HERE))


def _load_module():
    spec = importlib.util.spec_from_file_location(
        "build_serverpack", os.path.join(HERE, "build-serverpack.py")
    )
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


bs = _load_module()

SHA = "ab" * 64


def _file(name, server="required", client="required", url=None, sha=SHA, size=10):
    return {
        "path": f"mods/{name}",
        "hashes": {"sha1": "0" * 40, "sha512": sha},
        "env": {"client": client, "server": server},
        "downloads": [url or f"https://cdn.modrinth.com/data/x/versions/y/{name}"],
        "fileSize": size,
    }


def _index(files):
    return {
        "formatVersion": 1,
        "versionId": "0.300.0",
        "files": files,
        "dependencies": {"minecraft": "1.21.1", "neoforge": "21.1.268"},
    }


def _raises(fn, needle):
    try:
        fn()
    except ValueError as err:
        assert needle in str(err), f"expected {needle!r} in {err!r}"
        return
    raise AssertionError(f"expected ValueError containing {needle!r}")


def test_only_server_required_files_are_kept():
    files = [
        _file("dungeontrain.jar"),
        _file("sodium.jar", server="unsupported"),
        _file("jei.jar", server="optional", client="optional"),
        _file("sable.jar"),
    ]
    kept = [f["path"] for f in bs.server_files(_index(files))]
    assert kept == ["mods/dungeontrain.jar", "mods/sable.jar"], kept


def test_manifest_has_header_and_one_row_per_mod():
    text = bs.manifest_from_index(_index([_file("a.jar", size=5), _file("b c.jar", size=7, url="https://cdn.modrinth.com/data/x/versions/y/b%20c.jar")]))
    lines = text.splitlines()
    assert lines[:3] == ["#minecraft\t1.21.1", "#neoforge\t21.1.268", "#version\t0.300.0"], lines[:3]
    assert lines[3] == f"mods/a.jar\t5\t{SHA}\thttps://cdn.modrinth.com/data/x/versions/y/a.jar"
    assert lines[4].startswith("mods/b c.jar\t7\t"), lines[4]
    assert text.endswith("\n") and len(lines) == 5


def test_path_outside_mods_is_refused():
    for bad in ("../evil.jar", "mods/../evil.jar", "mods/a/b.jar", "config/x.jar", "mods/x.txt"):
        entry = _file("ok.jar")
        entry["path"] = bad
        _raises(lambda e=entry: bs.manifest_rows([e]), "mods/<name>.jar")


def test_unknown_download_host_is_refused():
    entry = _file("a.jar", url="https://example.com/a.jar")
    _raises(lambda: bs.manifest_rows([entry]), "not allowed")
    plain_http = _file("a.jar", url="http://cdn.modrinth.com/a.jar")
    _raises(lambda: bs.manifest_rows([plain_http]), "not allowed")


def test_bad_hash_size_and_duplicates_are_refused():
    _raises(lambda: bs.manifest_rows([_file("a.jar", sha="abc")]), "sha512")
    _raises(lambda: bs.manifest_rows([_file("a.jar", size=0)]), "fileSize")
    _raises(lambda: bs.manifest_rows([_file("a.jar"), _file("A.jar")]), "duplicate")


def test_empty_server_set_is_refused():
    _raises(lambda: bs.manifest_from_index(_index([_file("sodium.jar", server="unsupported")])), "empty")


def test_missing_loader_version_is_refused():
    index = _index([_file("a.jar")])
    index["dependencies"] = {"minecraft": "1.21.1"}
    _raises(lambda: bs.manifest_from_index(index), "neoforge")


def test_pack_zip_holds_installer_and_manifest():
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "pack.zip"
        names = bs.write_pack("#minecraft\t1.21.1\n", bs.DEFAULT_STATIC, out)
        with zipfile.ZipFile(out) as zf:
            assert set(zf.namelist()) == set(names)
            for required in ("Install.java", "install.sh", "install.bat", "README.txt", "server-mods.tsv"):
                assert required in names, f"{required} missing from the pack"
            assert not any(n.endswith(".jar") for n in names), "the pack must hold no mod jars"
            assert zf.getinfo("install.sh").external_attr >> 16 == 0o755


def test_installer_and_builder_agree_on_allowed_hosts():
    java = (Path(REPO_ROOT) / "modpack" / "server" / "Install.java").read_text(encoding="utf-8")
    for prefix in bs.ALLOWED_URL_PREFIXES:
        assert f'"{prefix}"' in java, f"Install.java does not allow {prefix}"


def test_resolve_without_dt_uses_config_pins():
    class FakeMrpack:
        @staticmethod
        def modrinth_entries(config):
            return config["optional_mods"]

        @staticmethod
        def resolve_version(version_id, fetch=None):
            side = "unsupported" if version_id == "clientonly" else "required"
            return {"filename": f"{version_id}.jar", "url": f"https://cdn.modrinth.com/{version_id}.jar",
                    "sha1": "0" * 40, "sha512": SHA, "size": 3,
                    "client_side": "required", "server_side": side}

        @staticmethod
        def build_index(*, resolved_files, version, config, gradle_props):
            files = [
                {"path": f"mods/{r['filename']}", "hashes": {"sha512": r["sha512"]},
                 "env": {"client": "required",
                         "server": "unsupported" if r["server_side"] == "unsupported"
                         else ("required" if r["required"] else "optional")},
                 "downloads": [r["url"]], "fileSize": r["size"]}
                for r in resolved_files
            ]
            return {"versionId": version, "files": files,
                    "dependencies": {"minecraft": "1.21.1", "neoforge": "21.1.268"}}

    config = {
        "sable": {"modrinth_version": "sable"},
        "optional_mods": [
            {"name": "Both", "modrinth_version": "both", "required": True},
            {"name": "Client", "modrinth_version": "clientonly", "required": True},
            {"name": "OptIn", "modrinth_version": "optin", "required": False},
        ],
    }
    index = bs.resolve_index_without_dt(config, {"mod_version": "0.1.0"}, bm=FakeMrpack)
    kept = [f["path"] for f in bs.server_files(index)]
    assert kept == ["mods/sable.jar", "mods/both.jar"], kept
    assert index["versionId"] == "0.1.0-dev"


def _run():
    tests = [(n, f) for n, f in sorted(globals().items()) if n.startswith("test_") and callable(f)]
    failed = 0
    for name, fn in tests:
        try:
            fn()
            print(f"PASS {name}")
        except Exception as err:  # noqa: BLE001 - report every failure, then exit non-zero
            failed += 1
            print(f"FAIL {name}: {err!r}")
    print(f"\n{len(tests) - failed}/{len(tests)} passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(_run())
