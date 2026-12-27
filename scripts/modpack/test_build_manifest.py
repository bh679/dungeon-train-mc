#!/usr/bin/env python3
"""Unit tests for build-manifest.py — CurseForge modpack manifest rendering.

Invokes the script as a CLI (matching scripts/auto-release/test_apply_change.py) against
an isolated temp config + gradle.properties, so it never depends on repo state.

Run: python3 scripts/modpack/test_build_manifest.py   (or via pytest)
"""
import json
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "build-manifest.py")

CONFIG = {
    "name": "Dungeon Train",
    "author": "Brennan Hatton",
    "dt_project_id": 1527512,
    "sable": {"project_id": 1312371, "file_id": 8003927, "version": "1.2.1+mc1.21.1"},
}
GRADLE_PROPS = "minecraft_version=1.21.1\nneo_version=21.1.228\nmodpack_neo_version=21.1.240\nmod_version=0.293.0\n"


def run(args, gradle_props=GRADLE_PROPS, config=CONFIG):
    """Run build-manifest.py with isolated config + gradle.properties; return CompletedProcess."""
    ws = tempfile.mkdtemp(prefix="modpack-manifest-test-")
    config_path = os.path.join(ws, "modpack.config.json")
    gradle_path = os.path.join(ws, "gradle.properties")
    with open(config_path, "w") as f:
        json.dump(config, f)
    with open(gradle_path, "w") as f:
        f.write(gradle_props)
    return subprocess.run(
        [sys.executable, SCRIPT, "--config", config_path, "--gradle-properties", gradle_path, *args],
        capture_output=True, text=True,
    )


def test_happy_path_strips_v_and_builds_two_file_manifest():
    proc = run(["--dt-file-id", "8123456", "--version", "v0.293.0"])
    assert proc.returncode == 0, proc.stderr
    m = json.loads(proc.stdout)

    assert m["manifestType"] == "minecraftModpack"
    assert m["manifestVersion"] == 1
    assert m["name"] == "Dungeon Train"
    assert m["author"] == "Brennan Hatton"
    assert m["version"] == "0.293.0"  # leading "v" stripped
    assert m["overrides"] == "overrides"
    assert m["minecraft"]["version"] == "1.21.1"
    assert m["minecraft"]["modLoaders"] == [{"id": "neoforge-21.1.240", "primary": True}]

    assert m["files"] == [
        {"projectID": 1527512, "fileID": 8123456, "required": True},
        {"projectID": 1312371, "fileID": 8003927, "required": True},
    ]


def test_version_without_v_is_unchanged():
    proc = run(["--dt-file-id", "1", "--version", "1.0.0"])
    assert proc.returncode == 0, proc.stderr
    assert json.loads(proc.stdout)["version"] == "1.0.0"


def test_zero_file_id_rejected():
    proc = run(["--dt-file-id", "0", "--version", "0.1.0"])
    assert proc.returncode != 0
    assert "positive" in proc.stderr.lower()


def test_missing_modpack_neo_version_rejected():
    """The mod's own minimum (neo_version) must not stand in for the pack's version."""
    proc = run(["--dt-file-id", "5", "--version", "0.1.0"],
               gradle_props="minecraft_version=1.21.1\nneo_version=21.1.228\n")
    assert proc.returncode != 0
    assert "modpack_neo_version" in proc.stderr


def test_missing_sable_key_rejected():
    bad = {**CONFIG, "sable": {"project_id": 1312371, "version": "1.2.1+mc1.21.1"}}  # no file_id
    proc = run(["--dt-file-id", "5", "--version", "0.1.0"], config=bad)
    assert proc.returncode != 0
    assert "file_id" in proc.stderr


def test_optional_mods_honour_required_flag():
    """Each optional_mods entry's own 'required' flag flows into the manifest file entry.

    required=True  -> bundled & enabled by default; required=False (or absent) -> bundled but
    disabled by default (CurseForge ships required:false OFF — see modpack/README.md).
    """
    config = {
        **CONFIG,
        "optional_mods": [
            {"name": "AppleSkin", "project_id": 248787, "file_id": 7854442, "required": True},
            {"name": "Distant Horizons", "project_id": 508933, "file_id": 7375285, "required": False},
            {"name": "Legacy (no flag)", "project_id": 686836, "file_id": 7903156},
        ],
    }
    proc = run(["--dt-file-id", "8123456", "--version", "0.293.0"], config=config)
    assert proc.returncode == 0, proc.stderr
    files = json.loads(proc.stdout)["files"]
    # DT + Sable are always required:true.
    assert files[0] == {"projectID": 1527512, "fileID": 8123456, "required": True}
    assert files[1] == {"projectID": 1312371, "fileID": 8003927, "required": True}
    # on-by-default entry keeps required:true; off-by-default + flag-absent both render false.
    assert {"projectID": 248787, "fileID": 7854442, "required": True} in files
    assert {"projectID": 508933, "fileID": 7375285, "required": False} in files
    assert {"projectID": 686836, "fileID": 7903156, "required": False} in files
    assert len(files) == 5


def test_non_boolean_required_rejected():
    bad = {**CONFIG, "optional_mods": [{"name": "X", "project_id": 1, "file_id": 2, "required": "yes"}]}
    proc = run(["--dt-file-id", "5", "--version", "0.1.0"], config=bad)
    assert proc.returncode != 0
    assert "required" in proc.stderr and "boolean" in proc.stderr


def test_malformed_optional_mod_rejected():
    bad = {**CONFIG, "optional_mods": [{"name": "X", "project_id": 1}]}  # no file_id
    proc = run(["--dt-file-id", "5", "--version", "0.1.0"], config=bad)
    assert proc.returncode != 0
    assert "file_id" in proc.stderr


def test_recommended_ram_absent_by_default():
    proc = run(["--dt-file-id", "8123456", "--version", "0.293.0"])
    assert proc.returncode == 0, proc.stderr
    assert "recommendedRam" not in json.loads(proc.stdout)["minecraft"]


def test_recommended_ram_emitted_in_minecraft_block():
    proc = run(["--dt-file-id", "8123456", "--version", "0.293.0"],
               config={**CONFIG, "recommended_ram_mb": 6144})
    assert proc.returncode == 0, proc.stderr
    assert json.loads(proc.stdout)["minecraft"]["recommendedRam"] == 6144


def test_bad_recommended_ram_rejected():
    for bad in (0, -1, "6144", 6.5, True):
        proc = run(["--dt-file-id", "8123456", "--version", "0.293.0"],
                   config={**CONFIG, "recommended_ram_mb": bad})
        assert proc.returncode != 0, bad
        assert "recommended_ram_mb" in proc.stderr, proc.stderr


def test_real_config_recommends_6gb_on_both_platforms():
    """Guard: CurseForge pre-fills 6 GB, and the Modrinth summary (no RAM field) says the same."""
    repo_root = os.path.dirname(os.path.dirname(HERE))
    with open(os.path.join(repo_root, "modpack", "modpack.config.json"), encoding="utf-8") as f:
        config = json.load(f)
    assert config["recommended_ram_mb"] == 6144
    assert "6 GB" in config["summary"], config.get("summary")


def _render_real_config():
    """Render the *real* shipped modpack.config.json and return its manifest files[]."""
    repo_root = os.path.dirname(os.path.dirname(HERE))
    real_config = os.path.join(repo_root, "modpack", "modpack.config.json")
    real_gradle = os.path.join(repo_root, "gradle.properties")
    proc = subprocess.run(
        [sys.executable, SCRIPT, "--config", real_config, "--gradle-properties", real_gradle,
         "--dt-file-id", "8123456", "--version", "0.0.0"],
        capture_output=True, text=True,
    )
    assert proc.returncode == 0, proc.stderr
    return json.loads(proc.stdout)["files"]


def test_real_config_ships_qol_mods_enabled_by_default():
    """Guard: the on-by-default tier + the library deps it needs ship ENABLED (required:true).

    Renders the *real* repo config so these can't be silently dropped or flipped off. In the
    CurseForge app required:false ships OFF, so on-by-default companions MUST be required:true.
    Iceberg (Advancement Plaques' required dep) ships required:true too — inert on its own, but
    always present so its dependent loads.
    """
    files = _render_real_config()
    assert {"projectID": 248787, "fileID": 7854442, "required": True} in files, files  # AppleSkin
    assert {"projectID": 429235, "fileID": 7524151, "required": True} in files, files  # FerriteCore
    assert {"projectID": 790626, "fileID": 8255560, "required": True} in files, files  # ModernFix
    assert {"projectID": 499826, "fileID": 5905995, "required": True} in files, files  # Advancement Plaques
    assert {"projectID": 520110, "fileID": 6423863, "required": True} in files, files  # Iceberg (AP dep)


def test_real_config_ships_ambientsounds_enabled_by_default():
    """Guard: AmbientSounds + its required CreativeCore lib ship ENABLED (required:true).

    Renders the *real* repo config so they can't be silently dropped or flipped off. CreativeCore
    is AmbientSounds' mandatory dependency — AmbientSounds crashes on load without it — so both
    must ship required:true (required:false would ship OFF in the CurseForge app).
    """
    files = _render_real_config()
    assert {"projectID": 254284, "fileID": 8043019, "required": True} in files, files  # AmbientSounds
    assert {"projectID": 257814, "fileID": 8190065, "required": True} in files, files  # CreativeCore (AmbientSounds dep)


def test_real_config_ships_optins_disabled_by_default():
    """Guard: Mouse Tweaks / Distant Horizons ship OFF by default (opt-in).

    Distant Horizons is pinned to 3.3.3 (file 9004764) — Vista (the TVs) needs DH 3.3.1+. 3.0.x crashed on
    DT world entry; 3.3.x does not.
    Jade is no longer opt-in — see test_real_config_ships_jade_with_sable_compat_enabled.
    """
    files = _render_real_config()
    assert {"projectID": 60089, "fileID": 5637846, "required": False} in files, files   # Mouse Tweaks
    assert {"projectID": 508933, "fileID": 9004764, "required": False} in files, files  # Distant Horizons 3.3.3


def test_real_config_ships_enchantment_descriptions_enabled_on_a_clearable_floor():
    """Guard: Enchantment Descriptions ships ON, pinned to a NeoForge floor DT actually clears.

    The pin is the whole point of this test. ED 21.1.11 (file 8693034) raised its NeoForge floor
    to [21.1.233,) while the pack shipped NeoForge 21.1.228, so a default install hard-failed at mod
    loading with "Mod enchdesc requires neoforge 21.1.233 or above" — same class of bug as the
    JEI floor pin, see modpack/README.md. 21.1.9 (file 7039849) is the newest 1.21.1 build still
    declaring [21.1.61,), so ED ships enabled again on that pin.

    Do NOT bump this to a newer file without re-reading its neoforge.mods.toml floor against
    modpack_neo_version in gradle.properties.

    Bookshelf + Prickle stay required:true on purpose: the CurseForge app gives each manifest
    entry its own checkbox and ticking ED does NOT pull its dependencies in, so shipping the
    libraries OFF would swap one crash for a missing-dependency crash.
    """
    files = _render_real_config()
    assert {"projectID": 250419, "fileID": 7039849, "required": True} in files, files   # Enchantment Descriptions 21.1.9
    assert {"projectID": 228525, "fileID": 7606240, "required": True} in files, files   # Bookshelf (ED dep)
    assert {"projectID": 1023259, "fileID": 6961457, "required": True} in files, files  # Prickle (ED dep)


def test_real_config_ships_jade_with_sable_compat_enabled():
    """Guard: Jade + Jade Sable Compat ship ENABLED (required:true).

    Jade was formerly opt-in because its tooltips read the wrong block for anything on the moving
    train (Sable sub-level). Jade Sable Compat (project 1530988) fixes that with a Sable-aware
    retrace path, so both ship enabled — flipping either OFF would regress the fix or ship a
    client mod that depends on a disabled Jade.
    """
    files = _render_real_config()
    assert {"projectID": 324717, "fileID": 7545219, "required": True} in files, files    # Jade
    assert {"projectID": 1530988, "fileID": 8269260, "required": True} in files, files   # Jade Sable Compat


def _main():
    funcs = [v for k, v in sorted(globals().items()) if k.startswith("test_") and callable(v)]
    failures = 0
    for fn in funcs:
        try:
            fn()
            print(f"ok   {fn.__name__}")
        except AssertionError as exc:
            failures += 1
            print(f"FAIL {fn.__name__}: {exc}")
    print(f"\n{len(funcs) - failures}/{len(funcs)} passed")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(_main())
