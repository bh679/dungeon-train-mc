#!/usr/bin/env python3
"""Unit tests for unlist-unsupported-versions.py: which versions change, and nothing else does.

No network. Run: python3 scripts/modpack/test_unlist_unsupported_versions.py   (or via pytest)
"""
import importlib.util
import os

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location(
    "unlist_unsupported_versions", os.path.join(HERE, "unlist-unsupported-versions.py"))
mod = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(mod)


def v(vid: str, number: str, status: str = "listed") -> dict:
    return {"id": vid, "version_number": number, "status": status}


def test_is_below_compares_major_minor():
    assert mod.is_below("v0.2249.9", "0.2250.0")
    assert not mod.is_below("0.2250.3", "0.2250.0")  # patch ticks of the floor's release stay
    assert not mod.is_below("0.2251.0", "0.2250.0")
    assert not mod.is_below("junk", "0.2250.0")
    assert not mod.is_below("0.1.0", None)


def test_plan_unlists_only_listed_versions_below_the_floor_oldest_first():
    versions = [v("c", "v0.2250.0"), v("a", "v0.2201.0"), v("b", "v0.2249.1"),
                v("d", "v0.2100.0", "unlisted"), v("e", "v0.2000.0", "draft"), v("f", "nonsense")]
    assert mod.plan(versions, "0.2250.0") == [
        ("a", "v0.2201.0", "listed", "unlisted"),
        ("b", "v0.2249.1", "listed", "unlisted"),
    ]


def test_plan_never_unlists_a_projects_newest_listed_version():
    # A modpack whose newest version trails the floor keeps that one version.
    versions = [v("a", "0.2201.0"), v("b", "0.2240.0"), v("c", "0.2260.0", "unlisted")]
    assert mod.plan(versions, "0.2250.0") == [("a", "0.2201.0", "listed", "unlisted")]


def test_relist_undoes_only_versions_at_or_above_the_floor():
    versions = [v("a", "0.2201.0", "unlisted"), v("b", "0.2250.2", "unlisted"), v("c", "0.2260.0", "listed")]
    assert mod.plan(versions, "0.2250.0", relist=True) == [("b", "0.2250.2", "unlisted", "listed")]


def test_cf_below_reads_versions_from_file_names():
    files = [{"id": 3, "fileName": "dungeontrain-0.2250.0.jar"},
             {"id": 1, "fileName": "dungeontrain-0.2201.0-curseforge.jar"},
             {"id": 2, "displayName": "Dungeon Train Modpack 0.2240.0"},
             {"id": 4, "fileName": "readme.txt"}]
    assert mod.cf_below(files, "0.2250.0") == [
        (1, "dungeontrain-0.2201.0-curseforge.jar"), (2, "Dungeon Train Modpack 0.2240.0")]


def test_no_floor_does_nothing(capsys=None):
    assert mod.main(["--dry-run", "--floor", "none"]) == 0


def test_set_status_waits_out_a_429_then_succeeds():
    m = mod.modrinth()
    calls = []

    def fake(method, path, token=None, body=None):
        calls.append((method, path, body))
        if len(calls) == 1:
            raise m.PinError(f"{method} {path}: HTTP 429 slow down")
        return None

    original = m.request
    m.request = fake
    try:
        waits = []
        mod.set_status("abc", "unlisted", "t", sleep=waits.append)
        assert calls == [("PATCH", "/version/abc", {"status": "unlisted"})] * 2
        assert mod.RATE_LIMIT_WAIT_S in waits
    finally:
        m.request = original


if __name__ == "__main__":
    for name, fn in sorted(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
            print("ok", name)
