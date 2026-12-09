#!/usr/bin/env python3
"""Unit tests for pin-modrinth-deps.py: which dependencies get a version, and nothing else changes.

No network: these cover the pure merge/pin logic, plus one check against the real config so a
sibling or Sable can't silently move into or out of the pinned set.

Run: python3 scripts/modpack/test_pin_modrinth_deps.py   (or via pytest)
"""
import importlib.util
import json
import os
import sys
from pathlib import Path

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(os.path.dirname(HERE))

_spec = importlib.util.spec_from_file_location("pin_modrinth_deps", os.path.join(HERE, "pin-modrinth-deps.py"))
pin = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(pin)


def dep(project_id, dependency_type="required", version_id=None):
    return {"version_id": version_id, "project_id": project_id, "file_name": None,
            "dependency_type": dependency_type}


CONFIG = {
    "sable": {"modrinth_project": "sable", "modrinth_version": "SABLE205"},
    "optional_mods": [
        {"slug": "vista", "modrinth_project": "vista_tv", "modrinth_version": "VISTA557"},
        {"slug": "adventure-item-names", "modrinth_project": "adventureitemnames",
         "modrinth_version": "AIN053", "modrinth_pin": False},
        {"slug": "keep-trim", "curseforge_only": True},
        {"slug": "jei", "modrinth_project": "jei", "modrinth_version": "JEI1"},
        {"slug": "windy-configurable", "modrinth_project": None, "modrinth_version": None},
    ],
}


def test_wanted_pins_skips_siblings_and_curseforge_only():
    assert pin.wanted_pins(CONFIG) == {"sable": "SABLE205", "vista_tv": "VISTA557", "jei": "JEI1"}


def test_merge_pins_required_only_and_keeps_everything_else():
    current = [dep("P_SABLE"), dep("P_VISTA"), dep("P_AIN"), dep("P_JEI", "optional"),
               dep("P_OTHER"), {**dep("P_X", "incompatible"), "extra": 1}]
    pins = {"P_SABLE": "SABLE205", "P_VISTA": "VISTA557", "P_JEI": "JEI1"}
    merged, changed = pin.merge_dependencies(current, pins)
    assert changed == ["P_SABLE", "P_VISTA"]
    assert merged[0]["version_id"] == "SABLE205" and merged[1]["version_id"] == "VISTA557"
    assert merged[2] == current[2]          # sibling with no pin: untouched
    assert merged[3]["version_id"] is None  # optional: never pinned
    assert merged[4] == current[4] and merged[5] == current[5]
    assert len(merged) == len(current)
    assert current[0]["version_id"] is None  # input not mutated


def test_merge_is_idempotent():
    pins = {"P_SABLE": "SABLE205"}
    merged, _ = pin.merge_dependencies([dep("P_SABLE")], pins)
    again, changed = pin.merge_dependencies(merged, pins)
    assert changed == [] and again == merged


def test_merge_replaces_a_stale_pin():
    merged, changed = pin.merge_dependencies([dep("P_SABLE", version_id="OLD")], {"P_SABLE": "NEW"})
    assert changed == ["P_SABLE"] and merged[0]["version_id"] == "NEW"


def test_unpin_removes_only_pinned_versions():
    current = [dep("P_SABLE", version_id="SABLE205"), dep("P_AIN", version_id="AIN1"),
               dep("P_JEI", "optional", version_id="JEI1")]
    merged, changed = pin.merge_dependencies(current, {"P_SABLE": "SABLE205", "P_JEI": "JEI1"}, unpin=True)
    assert changed == ["P_SABLE"]
    assert merged[0]["version_id"] is None
    assert merged[1] == current[1] and merged[2] == current[2]
    again, changed = pin.merge_dependencies(merged, {"P_SABLE": "SABLE205"}, unpin=True)
    assert changed == [] and again == merged


def test_check_pins_maps_slugs_to_ids():
    pins = {"sable": "V1", "vista_tv": "V2"}
    out = pin.check_pins(pins, {"sable": "P1", "vista_tv": "P2"}, {"V1": "P1", "V2": "P2"})
    assert out == {"P1": "V1", "P2": "V2"}


def test_check_pins_rejects_version_from_another_project():
    try:
        pin.check_pins({"sable": "V1"}, {"sable": "P1"}, {"V1": "SOMEONE_ELSE"})
    except pin.PinError as e:
        assert "belongs to project SOMEONE_ELSE" in str(e)
    else:
        raise AssertionError("expected PinError")


def test_check_pins_rejects_unknown_project_and_version():
    try:
        pin.check_pins({"gone": "V1", "sable": "V9"}, {"sable": "P1"}, {})
    except pin.PinError as e:
        assert "gone: Modrinth has no such project" in str(e)
        assert "sable: Modrinth has no version V9" in str(e)
    else:
        raise AssertionError("expected PinError")


def test_unpinned_required_reports_only_misses():
    pins = {"P1": "V1", "P2": "V2"}
    deps = [dep("P1", version_id="V1"), dep("P2"), dep("P3"), dep("P2", "optional")]
    assert pin.unpinned_required(deps, pins) == ["P2"]


def test_optional_projects_skips_required_and_curseforge_only():
    config = {"optional_mods": [
        {"modrinth_project": "patch", "dependency_type": "optional"},
        {"modrinth_project": "jei"},
        {"modrinth_project": "ragdolls", "dependency_type": "required"},
        {"modrinth_project": "kt", "curseforge_only": True},
        {"modrinth_project": None},
    ]}
    assert pin.optional_projects(config) == {"patch", "jei"}


def test_relax_dependencies_makes_only_required_listed_ones_optional():
    current = [dep("PATCH", version_id="V1"), dep("RAG", version_id="V2"), dep("JEI", "optional")]
    before = json.dumps(current)
    relaxed, changed = pin.relax_dependencies(current, {"PATCH", "JEI"})
    assert changed == ["PATCH"]
    assert relaxed[0] == dep("PATCH", "optional")
    assert relaxed[1:] == current[1:]
    assert json.dumps(current) == before  # input untouched
    assert pin.relax_dependencies(relaxed, {"PATCH", "JEI"})[1] == []  # idempotent


def test_real_config_ragdoll_patch_is_optional_and_ragdolls_required():
    with open(os.path.join(REPO_ROOT, "modpack", "modpack.config.json")) as f:
        config = json.load(f)
    optional = pin.optional_projects(config)
    assert "sableragdoll-patch" in optional  # else the Modrinth app installs Ragdoll Corpse with DT
    assert "sable-ragdolls" not in optional  # DT's own death body


def test_real_config_pins_sable_and_vista_but_not_siblings():
    with open(os.path.join(REPO_ROOT, "modpack", "modpack.config.json")) as f:
        config = json.load(f)
    pins = pin.wanted_pins(config)
    assert pins["sable"] == config["sable"]["modrinth_version"]
    assert "vista_tv" in pins
    siblings = {o["modrinth_project"] for o in config["optional_mods"] if o.get("modrinth_pin") is False}
    assert siblings == {"adventureitemnames", "adventure-items-stats", "interactive-player-mobs",
                        "ender-chest-persistence", "trade-everything"}
    assert not (siblings & pins.keys())


def test_version_id_is_escaped_whole_in_the_api_path():
    """A '/' in a version id must not reach another API route (quote's default keeps '/')."""
    seen = []

    class Stop(Exception):
        pass

    def fake(method, path, token=None, body=None):
        seen.append(path)
        raise Stop

    real, pin.request = pin.request, fake
    try:
        pin.run("abc/../../project/x", Path(REPO_ROOT, "modpack", "modpack.config.json"), dry_run=True)
    except Stop:
        pass
    finally:
        pin.request = real
    assert seen == ["/version/abc%2F..%2F..%2Fproject%2Fx"], seen


if __name__ == "__main__":
    tests = [v for k, v in sorted(globals().items()) if k.startswith("test_")]
    for t in tests:
        t()
        print(f"ok  {t.__name__}")
    print(f"{len(tests)} passed")
    sys.exit(0)
