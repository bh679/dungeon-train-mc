#!/usr/bin/env python3
"""Unit tests for the changelog ledger scripts (append / render / mark).

Subprocess-based, mirroring scripts/auto-release/test_apply_change.py. Runnable
directly (`python3 scripts/release-notes/test_release_notes.py`) and discoverable
by pytest (bare test_* functions). Local-only — not CI-gated, matching the
auto-release test convention.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(os.path.dirname(HERE))
APPEND = os.path.join(HERE, "append-entry.py")
RENDER = os.path.join(HERE, "render-unreleased.py")
RENDER_LAST = os.path.join(HERE, "render-last-released.py")
MARK = os.path.join(HERE, "mark-released.py")
SET_TAGS = os.path.join(HERE, "set-tags.py")
SET_MAJOR = os.path.join(HERE, "set-major.py")
SET_BILIBILI = os.path.join(HERE, "set-bilibili.py")
sys.path.insert(0, HERE)
import changelog_io  # noqa: E402
SCHEMA_FILE = os.path.join(
    REPO_ROOT, ".github/release-notes/schema/changelog.schema.json"
)
SHIPPED_CHANGELOG = os.path.join(REPO_ROOT, ".github/release-notes/changelog.json")


def make_workspace() -> str:
    ws = tempfile.mkdtemp(prefix="release-notes-test-")
    os.makedirs(os.path.join(ws, ".github/release-notes"), exist_ok=True)
    return ws


def changelog_path(ws: str) -> str:
    return os.path.join(ws, ".github/release-notes/changelog.json")


def write_gradle(ws: str, mod_version: str = "0.290.3") -> None:
    with open(os.path.join(ws, "gradle.properties"), "w") as f:
        f.write(
            f"mod_version={mod_version}\n"
            "adventureitemnames_version=0.25.0\n"
            "sable_version=1.2.1+mc1.21.1\n"
        )


def write_changelog(ws: str, data: dict) -> None:
    with open(changelog_path(ws), "w") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def read_changelog(ws: str) -> dict:
    """The merged ledger view: changelog.json plus unreleased/<id>.json."""
    return changelog_io.load_changelog(changelog_path(ws))


def run(script: str, ws: str, *args: str, **extra_env: str) -> subprocess.CompletedProcess:
    env = {
        **os.environ,
        "CHANGELOG_FILE": changelog_path(ws),
        "GRADLE_PROPERTIES_FILE": os.path.join(ws, "gradle.properties"),
    }
    env.pop("GITHUB_OUTPUT", None)
    for k, v in extra_env.items():
        if v is None:
            env.pop(k, None)
        else:
            env[k] = v
    return subprocess.run(
        [sys.executable, script, *args], cwd=ws, env=env,
        capture_output=True, text=True,
    )


def append(ws: str, entry_id: str, *args: str, **extra_env: str) -> subprocess.CompletedProcess:
    base = [
        "--id", entry_id,
        "--type", "feat",
        "--title", f"Title {entry_id}",
        "--summary", f"Summary for {entry_id}.",
    ]
    # A tag decision is mandatory; tests that don't make one get the explicit "none".
    if "--tag" not in args and "--no-topical-tags" not in args:
        base.append("--no-topical-tags")
    return run(APPEND, ws, *base, *args, **extra_env)


# ---------------------------------------------------------------------------
# append-entry.py
# ---------------------------------------------------------------------------

def test_append_computes_minor_bump_when_patch_nonzero() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "feature-a")
    assert r.returncode == 0, r.stderr
    entries = read_changelog(ws)["entries"]
    assert len(entries) == 1
    assert entries[0]["version"] == "0.291.0", entries[0]["version"]


def test_append_computes_minor_bump_when_patch_zero() -> None:
    # Branches leave mod_version alone, so version-bump.yml bumps MINOR on every merge,
    # PATCH 0 included.
    ws = make_workspace()
    write_gradle(ws, "0.291.0")
    r = append(ws, "feature-b")
    assert r.returncode == 0, r.stderr
    assert read_changelog(ws)["entries"][0]["version"] == "0.292.0"


def test_append_version_override() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "feature-c", "--version", "1.4.0")
    assert r.returncode == 0, r.stderr
    assert read_changelog(ws)["entries"][0]["version"] == "1.4.0"


def test_append_records_all_fields() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = run(
        APPEND, ws,
        "--id", "rich",
        "--type", "fix",
        "--title", "A fix",
        "--summary", "It fixes things.",
        "--highlight", "one",
        "--highlight", "two",
        "--tag", "ui",
        "--pr", "360",
    )
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["id"] == "rich"
    assert e["type"] == "fix"
    assert e["highlights"] == ["one", "two"]
    assert e["pr"] == 360
    assert e["released"] is False
    assert e["released_in"] is None
    assert e["released_at"] is None
    assert len(e["date"]) == 10 and e["date"][4] == "-"


def test_append_addresses_recorded_and_ordered() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "fixes", "--addresses", "train_vanished", "--addresses", "lag",
               "--addresses", "lag")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["addresses"] == ["lag", "train_vanished"]
    keys = list(e.keys())
    assert keys.index("highlights") < keys.index("addresses") < keys.index("date")


def test_append_addresses_omitted_when_none() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "plain").returncode == 0
    assert "addresses" not in read_changelog(ws)["entries"][0]


def test_append_unknown_address_rejected() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "bad-issue", "--addresses", "crash")
    assert r.returncode != 0
    assert not os.path.exists(changelog_path(ws)) or \
        read_changelog(ws)["entries"] == []


def test_append_duplicate_id_refused() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "dup").returncode == 0
    r2 = append(ws, "dup")
    assert r2.returncode == 1
    assert "already exists" in r2.stderr
    assert len(read_changelog(ws)["entries"]) == 1


def test_append_bad_version_override_rejected() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "bad", "--version", "not-a-version")
    assert r.returncode == 1
    assert "X.Y.Z" in r.stderr


def test_append_creates_file_when_missing() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    # No changelog.json written yet.
    assert not os.path.exists(changelog_path(ws))
    assert append(ws, "first").returncode == 0
    assert len(read_changelog(ws)["entries"]) == 1


def test_append_rejects_non_positive_pr() -> None:
    # The schema requires pr >= 1; "--pr 0" once slipped into the ledger and broke the schema test.
    for bad in ("0", "-5"):
        ws = make_workspace()
        write_gradle(ws, "0.290.3")
        r = run(
            APPEND, ws,
            "--id", "bad-pr", "--type", "fix", "--title", "t", "--summary", "s",
            "--no-topical-tags", "--pr", bad,
        )
        assert r.returncode != 0
        assert "--pr" in r.stderr
        assert not os.path.exists(changelog_path(ws))


def test_make_entry_rejects_non_positive_pr() -> None:
    try:
        changelog_io.make_entry("x", "1.0.0", "fix", "t", "s", "2026-01-01", pr=0)
    except ValueError:
        return
    raise AssertionError("make_entry accepted pr=0")


def test_append_type_derived_tag_always_present() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "tagged-feat")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["tags"] == ["feature"]
    # tags sits right after type, in the same slot make_entry uses.
    keys = list(e.keys())
    assert keys.index("tags") == keys.index("type") + 1


def test_append_topical_tags_merged_and_ordered() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = run(
        APPEND, ws, "--id", "tagged-fix", "--type", "fix",
        "--title", "t", "--summary", "s",
        "--tag", "editor", "--tag", "fix", "--tag", "ui", "--tag", "editor",
    )
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["tags"] == ["fix", "editor", "ui"]


def test_append_unknown_tag_rejected() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "bad-tag", "--tag", "nonsense")
    assert r.returncode != 0
    assert not os.path.exists(changelog_path(ws))


def test_normalise_tags_chore_derives_internal() -> None:
    assert changelog_io.normalise_tags("chore", []) == ["internal"]
    assert changelog_io.normalise_tags("chore", ["ui"]) == ["ui", "internal"]
    assert changelog_io.normalise_tags("ci", ["internal"]) == ["internal"]
    assert changelog_io.normalise_tags("feat", ["internal"]) == ["feature", "internal"]
    assert changelog_io.normalise_tags("perf", None) == ["performance"]
    try:
        changelog_io.normalise_tags("feat", ["feature", "bogus"])
    except ValueError as e:
        assert "bogus" in str(e)
    else:
        raise AssertionError("unknown tag accepted")


# ---------------------------------------------------------------------------
# tag decision is mandatory
# ---------------------------------------------------------------------------

def test_append_refuses_without_tag_decision() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = run(APPEND, ws, "--id", "undecided", "--type", "feat", "--title", "t", "--summary", "s")
    assert r.returncode != 0
    assert "no tag decision" in r.stderr, r.stderr
    assert "multiplayer" in r.stderr, "error should print the tag guide"
    assert not os.path.exists(changelog_path(ws))


def test_append_no_topical_tags_is_explicit_opt_out() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = run(APPEND, ws, "--id", "perf-only", "--type", "perf", "--title", "t", "--summary", "s",
            "--no-topical-tags")
    assert r.returncode == 0, r.stderr
    assert read_changelog(ws)["entries"][0]["tags"] == ["performance"]
    r = run(APPEND, ws, "--id", "contradiction", "--type", "fix", "--title", "t", "--summary", "s",
            "--no-topical-tags", "--tag", "ui")
    assert r.returncode != 0
    assert len(read_changelog(ws)["entries"]) == 1


def test_append_tag_guide_prints_every_topical_tag() -> None:
    ws = make_workspace()
    r = run(APPEND, ws, "--tag-guide")
    assert r.returncode == 0, r.stderr
    for tag in changelog_io.VALID_TAGS:
        assert tag in r.stdout, f"{tag} missing from guide"
    # Every tag the agent can choose has a question; the three pure type-derived ones do not.
    assert set(changelog_io.TAG_GUIDE) == set(changelog_io.VALID_TAGS) - {"feature", "content", "fix"}


# ---------------------------------------------------------------------------
# set-tags.py
# ---------------------------------------------------------------------------

def _tagged(entry_id: str, entry_type: str, tags: list[str], title: str = "T") -> dict:
    return {
        "id": entry_id, "version": "0.1.0", "type": entry_type, "tags": tags, "title": title,
        "summary": "s", "highlights": [], "date": "2026-01-01",
        "released": True, "released_in": "v0.1.0", "released_at": "2026-01-01T00:00:00Z",
    }


def _write_mapping(ws: str, mapping: dict) -> str:
    path = os.path.join(ws, "mapping.json")
    with open(path, "w") as f:
        json.dump(mapping, f)
    return path


def test_set_tags_applies_mapping_and_rederives_type_tag() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        _tagged("a", "fix", ["fix", "ui", "train"]),
        _tagged("b", "feat", ["feature", "editor"]),
        _tagged("c", "chore", []),
    ]})
    r = run(SET_TAGS, ws, _write_mapping(ws, {"a": ["multiplayer"], "c": ["ui"]}), "--show-changes")
    assert r.returncode == 0, r.stderr
    by_id = {e["id"]: e for e in read_changelog(ws)["entries"]}
    assert by_id["a"]["tags"] == ["fix", "multiplayer"], "topical tags replaced, type tag kept"
    assert by_id["b"]["tags"] == ["feature", "editor"], "unmapped entry untouched"
    assert by_id["c"]["tags"] == ["ui", "internal"]
    assert "2 changed" in r.stdout, r.stdout
    assert "- a: ['fix', 'ui', 'train'] -> ['fix', 'multiplayer']" in r.stdout, r.stdout


def test_set_tags_rejects_unknown_id_or_tag_without_writing() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [_tagged("a", "fix", ["fix"])]})
    before = read_changelog(ws)
    r = run(SET_TAGS, ws, _write_mapping(ws, {"a": ["ui"], "ghost": ["ui"]}))
    assert r.returncode != 0 and "ghost" in r.stderr, r.stderr
    r = run(SET_TAGS, ws, _write_mapping(ws, {"a": ["bogus"]}))
    assert r.returncode != 0 and "bogus" in r.stderr, r.stderr
    assert read_changelog(ws) == before


def test_set_tags_dry_run_writes_nothing() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [_tagged("a", "fix", ["fix"])]})
    r = run(SET_TAGS, ws, _write_mapping(ws, {"a": ["ui"]}), "--dry-run")
    assert r.returncode == 0, r.stderr
    assert "1 changed" in r.stdout and "ui" in r.stdout, r.stdout
    assert read_changelog(ws)["entries"][0]["tags"] == ["fix"]


def test_render_leads_with_tag_counts() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    run(APPEND, ws, "--id", "one", "--type", "feat", "--title", "One", "--summary", "s",
        "--tag", "editor")
    run(APPEND, ws, "--id", "two", "--type", "fix", "--title", "Two", "--summary", "s",
        "--tag", "editor", "--version", "0.292.0")
    out = run(RENDER, ws).stdout
    first = out.splitlines()[0]
    assert first == "**Editor ×2 · New Feature ×1 · Bug Fix ×1**", first
    assert out.index(first) < out.index("### 0.292.0")


def test_render_tag_line_empty_when_untagged() -> None:
    assert changelog_io.render_tag_line([{"tags": []}, {}]) == ""
    assert changelog_io.tag_counts([{"tags": ["ui", "fix"]}, {"tags": ["ui"]}]) == [("ui", 2), ("fix", 1)]


# ---------------------------------------------------------------------------
# render-unreleased.py
# ---------------------------------------------------------------------------

def test_render_groups_by_version_newest_first() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    append(ws, "older", "--version", "0.290.0")
    append(ws, "newer", "--version", "0.291.0")
    r = run(RENDER, ws)
    assert r.returncode == 0, r.stderr
    out = r.stdout
    assert "### 0.291.0" in out and "### 0.290.0" in out
    # Newer version section comes first.
    assert out.index("### 0.291.0") < out.index("### 0.290.0")
    assert "**Title newer**" in out and "**Title older**" in out


def test_render_only_unreleased() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "shipped", "version": "0.289.0", "type": "feat", "title": "Shipped",
         "summary": "Already out.", "highlights": [], "date": "2026-06-01",
         "released": True, "released_in": "v0.289.0", "released_at": "2026-06-01T00:00:00Z"},
        {"id": "pending", "version": "0.290.0", "type": "feat", "title": "Pending",
         "summary": "Not yet.", "highlights": [], "date": "2026-06-10",
         "released": False, "released_in": None, "released_at": None},
    ]})
    r = run(RENDER, ws)
    assert r.returncode == 0, r.stderr
    assert "Pending" in r.stdout
    assert "Shipped" not in r.stdout
    assert "### 0.290.0" in r.stdout and "### 0.289.0" not in r.stdout


def test_render_empty_when_nothing_unreleased() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "shipped", "version": "0.289.0", "type": "feat", "title": "Shipped",
         "summary": "Out.", "highlights": [], "date": "2026-06-01",
         "released": True, "released_in": "v0.289.0", "released_at": "2026-06-01T00:00:00Z"},
    ]})
    r = run(RENDER, ws)
    assert r.returncode == 0, r.stderr
    assert r.stdout == ""
    assert "No unreleased" in r.stderr


# ---------------------------------------------------------------------------
# render-last-released.py
# ---------------------------------------------------------------------------

def test_render_last_picks_highest_released_in() -> None:
    # Two real releases on the ledger; carry-forward must pick the newest tag's
    # entries and ignore the older release's entries.
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "old", "version": "0.289.0", "type": "feat", "title": "Old",
         "summary": "Old release.", "highlights": [], "date": "2026-06-01",
         "released": True, "released_in": "v0.289.0", "released_at": "2026-06-01T00:00:00Z"},
        {"id": "new", "version": "0.291.0", "type": "feat", "title": "New",
         "summary": "New release.", "highlights": ["shiny"], "date": "2026-06-10",
         "released": True, "released_in": "v0.291.0", "released_at": "2026-06-10T00:00:00Z"},
    ]})
    r = run(RENDER_LAST, ws)
    assert r.returncode == 0, r.stderr
    assert "### 0.291.0" in r.stdout and "**New**" in r.stdout
    assert "shiny" in r.stdout
    assert "### 0.289.0" not in r.stdout and "Old" not in r.stdout


def test_render_last_groups_multiple_versions_in_one_release() -> None:
    # A single real release can ship entries tagged with different `version`
    # values (back-to-back Gate-3 merges sharing an X.Y.0). All share the same
    # released_in and must render together, newest version first.
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "a", "version": "0.290.0", "type": "feat", "title": "Aaa",
         "summary": "From the same release.", "highlights": [], "date": "2026-06-09",
         "released": True, "released_in": "v0.291.0", "released_at": "2026-06-10T00:00:00Z"},
        {"id": "b", "version": "0.291.0", "type": "feat", "title": "Bbb",
         "summary": "Also same release.", "highlights": [], "date": "2026-06-10",
         "released": True, "released_in": "v0.291.0", "released_at": "2026-06-10T00:00:00Z"},
    ]})
    r = run(RENDER_LAST, ws)
    assert r.returncode == 0, r.stderr
    assert "### 0.291.0" in r.stdout and "### 0.290.0" in r.stdout
    assert r.stdout.index("### 0.291.0") < r.stdout.index("### 0.290.0")


def test_render_last_ignores_unreleased() -> None:
    # Unreleased entries (e.g. a freshly merged feature) must not leak into the
    # carry-forward — only the last *real* release's notes.
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "shipped", "version": "0.289.0", "type": "feat", "title": "Shipped",
         "summary": "Out.", "highlights": [], "date": "2026-06-01",
         "released": True, "released_in": "v0.289.0", "released_at": "2026-06-01T00:00:00Z"},
        {"id": "pending", "version": "0.290.0", "type": "feat", "title": "Pending",
         "summary": "Not yet.", "highlights": [], "date": "2026-06-10",
         "released": False, "released_in": None, "released_at": None},
    ]})
    r = run(RENDER_LAST, ws)
    assert r.returncode == 0, r.stderr
    assert "Shipped" in r.stdout and "### 0.289.0" in r.stdout
    assert "Pending" not in r.stdout


def test_render_last_empty_when_nothing_released() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "pending", "version": "0.290.0", "type": "feat", "title": "Pending",
         "summary": "Not yet.", "highlights": [], "date": "2026-06-10",
         "released": False, "released_in": None, "released_at": None},
    ]})
    r = run(RENDER_LAST, ws)
    assert r.returncode == 0, r.stderr
    assert r.stdout == ""
    assert "No released" in r.stderr


# ---------------------------------------------------------------------------
# mark-released.py
# ---------------------------------------------------------------------------

def test_mark_flips_and_stamps() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    append(ws, "a", "--version", "0.290.0")
    append(ws, "b", "--version", "0.291.0")
    r = run(MARK, ws, "--released-in", "v0.291.0")
    assert r.returncode == 0, r.stderr
    assert "changed=true" in r.stdout
    assert "count=2" in r.stdout
    for e in read_changelog(ws)["entries"]:
        assert e["released"] is True
        assert e["released_in"] == "v0.291.0"
        assert e["released_at"].endswith("Z")


def test_mark_noop_when_nothing_unreleased() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "shipped", "version": "0.289.0", "type": "feat", "title": "Shipped",
         "summary": "Out.", "highlights": [], "date": "2026-06-01",
         "released": True, "released_in": "v0.289.0", "released_at": "2026-06-01T00:00:00Z"},
    ]})
    before = read_changelog(ws)
    r = run(MARK, ws, "--released-in", "v0.290.0")
    assert r.returncode == 0, r.stderr
    assert "changed=false" in r.stdout
    assert "count=0" in r.stdout
    assert read_changelog(ws) == before  # untouched


def test_mark_leaves_already_released_alone() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [
        {"id": "old", "version": "0.289.0", "type": "feat", "title": "Old",
         "summary": "Out.", "highlights": [], "date": "2026-06-01",
         "released": True, "released_in": "v0.289.0", "released_at": "2026-06-01T00:00:00Z"},
        {"id": "new", "version": "0.290.0", "type": "feat", "title": "New",
         "summary": "Fresh.", "highlights": [], "date": "2026-06-10",
         "released": False, "released_in": None, "released_at": None},
    ]})
    r = run(MARK, ws, "--released-in", "v0.290.0")
    assert r.returncode == 0, r.stderr
    assert "count=1" in r.stdout
    entries = {e["id"]: e for e in read_changelog(ws)["entries"]}
    assert entries["old"]["released_in"] == "v0.289.0"  # unchanged
    assert entries["new"]["released_in"] == "v0.290.0"


def _entry(entry_id: str, version: str = "0.291.0", released_in: str | None = None) -> dict:
    return {"id": entry_id, "version": version, "type": "feat", "title": f"T {entry_id}",
            "summary": "S.", "highlights": [], "date": "2026-06-10",
            "released": released_in is not None, "released_in": released_in,
            "released_at": "2026-06-01T00:00:00Z" if released_in else None}


def write_release_ledger(ws: str, entries: list[dict]) -> str:
    path = os.path.join(ws, "release-changelog.json")
    with open(path, "w") as f:
        json.dump({"entries": entries}, f)
    return path


def test_mark_release_ledger_skips_entries_merged_after_cut() -> None:
    ws = make_workspace()
    shipped = [_entry("old", "0.290.0", "v0.290.0"), _entry("a"), _entry("b")]
    ledger = write_release_ledger(ws, shipped)
    # main moved on: "late" merged after the cut and shares the same next-release version.
    write_changelog(ws, {"entries": [*shipped, _entry("late")]})
    r = run(MARK, ws, "--released-in", "v0.291.0", "--release-ledger", ledger)
    assert r.returncode == 0, r.stderr
    assert "count=2" in r.stdout
    entries = {e["id"]: e for e in read_changelog(ws)["entries"]}
    assert entries["a"]["released_in"] == entries["b"]["released_in"] == "v0.291.0"
    assert entries["late"]["released"] is False and entries["late"]["released_in"] is None
    assert entries["old"]["released_in"] == "v0.290.0"


def test_mark_release_ledger_rerun_is_noop() -> None:
    ws = make_workspace()
    ledger = write_release_ledger(ws, [_entry("a")])
    # Already marked by hand (e.g. a fix-up PR) with its own stamp.
    write_changelog(ws, {"entries": [_entry("a", released_in="v0.291.0"), _entry("late")]})
    before = read_changelog(ws)
    r = run(MARK, ws, "--released-in", "v0.291.0", "--release-ledger", ledger)
    assert r.returncode == 0, r.stderr
    assert "changed=false" in r.stdout
    assert read_changelog(ws) == before


def test_mark_release_ledger_warns_on_missing_id() -> None:
    ws = make_workspace()
    ledger = write_release_ledger(ws, [_entry("a"), _entry("gone")])
    write_changelog(ws, {"entries": [_entry("a")]})
    r = run(MARK, ws, "--released-in", "v0.291.0", "--release-ledger", ledger)
    assert r.returncode == 0, r.stderr
    assert "count=1" in r.stdout
    assert "'gone'" in r.stderr and "::warning::" in r.stderr


def test_mark_release_ledger_unreadable_fails_without_writing() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [_entry("a")]})
    before = read_changelog(ws)
    missing = run(MARK, ws, "--released-in", "v0.291.0", "--release-ledger", os.path.join(ws, "nope.json"))
    assert missing.returncode != 0 and "::error::" in missing.stderr
    bad = os.path.join(ws, "bad.json")
    with open(bad, "w") as f:
        f.write("{not json")
    broken = run(MARK, ws, "--released-in", "v0.291.0", "--release-ledger", bad)
    assert broken.returncode != 0 and "::error::" in broken.stderr
    assert read_changelog(ws) == before


def test_mark_released_is_immutable_and_scoped() -> None:
    entries = [_entry("a"), _entry("b"), _entry("c", released_in="v0.290.0")]
    snapshot = json.loads(json.dumps(entries))
    out, count = changelog_io.mark_released(entries, {"a", "c"}, "v0.291.0", "2026-06-11T00:00:00Z")
    assert count == 1
    assert entries == snapshot  # input untouched
    assert out[0]["released_in"] == "v0.291.0" and out[0] is not entries[0]
    assert out[1] is entries[1] and out[2] is entries[2]
    all_out, all_count = changelog_io.mark_released(entries, None, "v0.291.0", "x")
    assert all_count == 2 and all_out[1]["released"] is True


# ---------------------------------------------------------------------------
# mark-released-and-push.sh (git race, against a scratch bare repo)
# ---------------------------------------------------------------------------

MARK_PUSH = os.path.join(HERE, "mark-released-and-push.sh")

# On the first push, a "parallel merge" lands on main (a new unreleased/ entry file)
# before receive-pack takes the ref lock, so the push is rejected exactly like main
# moving mid-release.
_RACE_HOOK = """#!/usr/bin/env bash
set -e
origin=$(cd "$GIT_DIR" && pwd)
[ -e "$origin/raced" ] && exit 0
touch "$origin/raced"
unset GIT_DIR GIT_QUARANTINE_PATH GIT_OBJECT_DIRECTORY GIT_ALTERNATE_OBJECT_DIRECTORIES
tmp=$(mktemp -d)
git clone -q "$origin" "$tmp/c"
cd "$tmp/c"
mkdir -p .github/release-notes/unreleased
python3 - <<'PY'
import json
p = ".github/release-notes/unreleased/late.json"
json.dump({"id": "late", "version": "0.291.0", "type": "feat", "title": "Late",
    "summary": "S.", "highlights": [], "date": "2026-06-10",
    "released": False, "released_in": None, "released_at": None}, open(p, "w"), indent=2)
PY
git add .github/release-notes/unreleased/late.json
git -c user.name=t -c user.email=t@t commit -qm "feat: late merge"
git push -q origin HEAD:main
"""


def _git(cwd: str, *args: str) -> str:
    return subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", *args], cwd=cwd,
                          check=True, capture_output=True, text=True).stdout.strip()


def _race_repo(race: bool) -> tuple[str, str, str]:
    """(bare origin, release checkout, release sha) with entries a, b unreleased."""
    root = tempfile.mkdtemp(prefix="mark-push-test-")
    origin = os.path.join(root, "origin.git")
    _git(root, "init", "-q", "--bare", "-b", "main", origin)
    seed = os.path.join(root, "seed")
    _git(root, "clone", "-q", origin, seed)
    os.makedirs(os.path.join(seed, "scripts/release-notes"))
    os.makedirs(os.path.join(seed, ".github/release-notes"))
    for name in ("mark-released.py", "changelog_io.py"):
        with open(os.path.join(HERE, name)) as src, open(os.path.join(seed, "scripts/release-notes", name), "w") as dst:
            dst.write(src.read())
    write_changelog(seed, {"entries": [_entry("old", "0.290.0", "v0.290.0"), _entry("a"), _entry("b")]})
    _git(seed, "add", ".")
    _git(seed, "commit", "-qm", "seed")
    _git(seed, "push", "-q", "origin", "HEAD:main")
    if race:
        hook = os.path.join(origin, "hooks", "pre-receive")
        with open(hook, "w") as f:
            f.write(_RACE_HOOK)
        os.chmod(hook, 0o755)
    work = os.path.join(root, "work")
    _git(root, "clone", "-q", origin, work)
    return origin, work, _git(work, "rev-parse", "HEAD")


def _run_mark_push(work: str, sha: str) -> subprocess.CompletedProcess:
    env = {**os.environ, "MARK_BACKOFF_BASE": "0", "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t",
           "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t"}
    env.pop("GITHUB_OUTPUT", None)
    env.pop("CHANGELOG_FILE", None)
    return subprocess.run(["bash", MARK_PUSH, "v0.291.0", sha], cwd=work, env=env,
                          capture_output=True, text=True)


def _origin_entries(origin: str) -> dict:
    """origin/main's merged ledger (changelog.json + unreleased/), by id."""
    root = tempfile.mkdtemp(prefix="mark-push-origin-")
    _git(root, "clone", "-q", origin, "c")
    ledger = os.path.join(root, "c", ".github/release-notes/changelog.json")
    return {e["id"]: e for e in changelog_io.load_changelog(ledger)["entries"]}


def test_mark_push_retries_from_fresh_main_after_race() -> None:
    origin, work, sha = _race_repo(race=True)
    r = _run_mark_push(work, sha)
    assert r.returncode == 0, r.stdout + r.stderr
    assert "attempt 2" in r.stdout, r.stdout
    entries = _origin_entries(origin)
    assert entries["a"]["released_in"] == entries["b"]["released_in"] == "v0.291.0"
    assert entries["late"]["released"] is False  # merged after the cut: still unreleased
    assert entries["old"]["released_in"] == "v0.290.0"
    log = _git(origin, "log", "--format=%s", "main")
    assert log.splitlines()[:2] == ["chore(release-notes): mark v0.291.0 released [skip ci]", "feat: late merge"]
    # Checkout is left on the pushed commit, with the stamps later steps read.
    assert _git(work, "rev-parse", "HEAD") == _git(origin, "rev-parse", "main")


def test_mark_push_noop_when_already_marked() -> None:
    origin, work, sha = _race_repo(race=False)
    assert _run_mark_push(work, sha).returncode == 0
    head = _git(origin, "rev-parse", "main")
    r = _run_mark_push(work, sha)
    assert r.returncode == 0, r.stdout + r.stderr
    assert "nothing to commit" in r.stdout
    assert _git(origin, "rev-parse", "main") == head


# ---------------------------------------------------------------------------
# End-to-end + schema
# ---------------------------------------------------------------------------

def test_end_to_end_append_render_mark_render() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    append(ws, "feat-one", "--version", "0.290.0")
    append(ws, "feat-two", "--version", "0.291.0")
    assert run(RENDER, ws).stdout.count("### ") == 2
    run(MARK, ws, "--released-in", "v0.291.0")
    # After release, unreleased set is empty.
    assert run(RENDER, ws).stdout == ""
    # A new merge after the release is still unreleased.
    append(ws, "feat-three", "--version", "0.292.0")
    out = run(RENDER, ws).stdout
    assert "feat-three" in out or "Title feat-three" in out
    assert "### 0.292.0" in out


def test_produced_and_shipped_changelog_match_schema() -> None:
    try:
        import jsonschema  # type: ignore
    except ImportError:
        print("  (skipped schema validation — jsonschema not installed)")
        return
    with open(SCHEMA_FILE) as f:
        schema = json.load(f)

    # Shipped ledger validates, alone and merged with its unreleased/ files.
    with open(SHIPPED_CHANGELOG) as f:
        jsonschema.validate(json.load(f), schema)
    jsonschema.validate(changelog_io.load_changelog(SHIPPED_CHANGELOG), schema)

    # A produced ledger validates (append + mark a couple of entries).
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    run(
        APPEND, ws, "--id", "schema-feat", "--type", "feat",
        "--title", "Schema feat", "--summary", "Validates.",
        "--highlight", "h1", "--pr", "42", "--tag", "train",
        "--addresses", "lag",
    )
    run(MARK, ws, "--released-in", "v0.291.0")
    jsonschema.validate(read_changelog(ws), schema)


def test_render_major_opens_notes_outside_versions() -> None:
    major = {"id": "sum", "version": "1.2.0", "type": "docs", "tags": ["internal"],
             "title": "Big Drop", "summary": "Intro.", "highlights": ["Other"], "major": True}
    feat = {"id": "f", "version": "1.2.0", "type": "feat", "tags": ["feature"],
            "title": "Thing", "summary": "Does it."}
    md = changelog_io.render_markdown([feat, major])
    assert md.startswith("# Big Drop\n\nIntro.\n\n## Other significant updates\n\n- Other"), md
    assert "Behind the Scenes" not in md, md
    assert md.count("### 1.2.0") == 1 and "**Big Drop**" not in md, md


# --- link-changelog.py: title heading + "Read more" point at the update page ------------------

LINK = os.path.join(HERE, "link-changelog.py")
UPDATE_PAGE = "https://dungeon.training/update/"
READ_MORE = f"[Read more]({UPDATE_PAGE})"


def run_link(notes: str, *args: str) -> str:
    r = subprocess.run([sys.executable, LINK, *args], input=notes, capture_output=True, text=True)
    assert r.returncode == 0, r.stderr
    return r.stdout


CURATED = "# Capture The View\n\nSnap photos.\n\n## Other significant updates\n\n- Bug fixes\n\n### 0.1148.0\n\n- More carriages\n"


def test_link_changelog_links_title_and_appends_read_more():
    out = run_link(CURATED)
    lines = out.rstrip("\n").split("\n")
    assert lines[0] == f"# [Capture The View]({UPDATE_PAGE})", lines[0]
    assert "## Other significant updates" in lines, "sub-headings are never linked"
    assert "### 0.1148.0" in lines
    assert lines[-1] == READ_MORE and lines[-2] == "", lines[-3:]
    assert out.count(UPDATE_PAGE) == 2


def test_link_changelog_is_idempotent_and_strip_reverses_it():
    once = run_link(CURATED)
    assert run_link(once) == once, "re-linking a published body must not add a second footer"
    assert run_link(once, "--strip") == CURATED


def test_link_changelog_generated_notes_get_footer_only():
    generated = "## What's Changed\n* feat: x by @bh679\n"
    out = run_link(generated)
    assert out.startswith("## What's Changed\n"), out
    assert out.count(UPDATE_PAGE) == 1 and out.rstrip().endswith(READ_MORE)


def test_link_changelog_leaves_a_heading_linking_elsewhere():
    notes = "# [Wiki](https://example.org)\n\ntext\n"
    out = run_link(notes)
    assert out.startswith("# [Wiki](https://example.org)\n"), out
    assert run_link(out, "--strip") == notes


def test_link_changelog_rejects_unknown_args():
    for bad in (["--bogus"], ["--release"], ["--release", "0.1149.0"], ["--release", "v1.2"],
                ["--strip", "--no-footer"]):
        r = subprocess.run([sys.executable, LINK, *bad], input="", capture_output=True, text=True)
        assert r.returncode == 2, bad


def test_link_changelog_release_links_title_to_that_version():
    out = run_link(CURATED, "--release", "v0.1149.0")
    lines = out.rstrip("\n").split("\n")
    assert lines[0] == f"# [Capture The View]({UPDATE_PAGE}#v0.1149.0)", lines[0]
    assert lines[-1] == READ_MORE, "Read more stays on the page itself"
    assert run_link(out, "--release", "v0.1149.0") == out
    assert run_link(out, "--strip") == CURATED


def test_link_changelog_no_footer_keeps_linked_heading_for_discord():
    published = run_link(CURATED, "--release", "v0.1149.0")
    out = run_link(published, "--release", "v0.1149.0", "--no-footer")
    assert out.startswith(f"# [Capture The View]({UPDATE_PAGE}#v0.1149.0)\n"), out
    assert READ_MORE not in out and out.count(UPDATE_PAGE) == 1


def test_render_major_description_and_image() -> None:
    major = {"id": "sum", "version": "1.2.0", "type": "docs", "tags": ["internal"],
             "title": "Big Drop", "summary": "Intro.", "highlights": ["Other"], "major": True,
             "description": "Long *story*.\n\n## More\n\n- a", "image": "https://x.test/p.png"}
    md = changelog_io.render_markdown([major])
    assert md.startswith("# Big Drop\n\n![Big Drop](https://x.test/p.png)\n\nLong *story*.\n\n## More\n\n- a"), md
    assert "Intro." not in md and "Other significant updates" not in md, md


def test_validate_major_fields_rejects_bad_image_and_blank_description() -> None:
    for bad in ("http://x.test/p.png", "javascript:alert(1)", "https://x.test/a b.png", "https://"):
        try:
            changelog_io.validate_major_fields(None, bad)
        except ValueError:
            continue
        raise AssertionError(f"accepted {bad!r}")
    try:
        changelog_io.validate_major_fields("   ", None)
    except ValueError:
        pass
    else:
        raise AssertionError("accepted a blank description")


def test_append_major_with_description_and_image() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    desc = os.path.join(ws, "desc.md")
    with open(desc, "w") as f:
        f.write("# Hi\n\nBody.\n")
    r = append(ws, "big", "--major", "--description-file", desc, "--image", "https://x.test/p.png")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["major"] is True and e["description"] == "# Hi\n\nBody." and e["image"] == "https://x.test/p.png", e
    r = append(ws, "small", "--image", "https://x.test/p.png")
    assert r.returncode == 1 and "need --major" in r.stderr, r.stderr
    r = append(ws, "bad", "--major", "--image", "http://x.test/p.png")
    assert r.returncode == 1 and "https://" in r.stderr, r.stderr


def test_set_major_attaches_and_clears_image() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--image", "https://x.test/p.png")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["major"] is True and e["image"] == "https://x.test/p.png", e
    r = run(SET_MAJOR, ws, "--id", "drop", "--clear-image")
    assert r.returncode == 0 and "image" not in read_changelog(ws)["entries"][0], r.stderr
    r = run(SET_MAJOR, ws, "--id", "nope", "--image", "https://x.test/p.png")
    assert r.returncode == 1 and "no changelog entry" in r.stderr, r.stderr


def test_validate_major_fields_video_and_cover() -> None:
    changelog_io.validate_major_fields(None, None, "https://x.test/clip.MP4", 4.5)
    for bad in ("http://x.test/c.mp4", "https://x.test/c.gif", "https://x.test/a b.mp4", "https://.mp4x"):
        try:
            changelog_io.validate_major_fields(None, None, bad)
        except ValueError:
            continue
        raise AssertionError(f"accepted {bad!r}")
    try:
        changelog_io.validate_major_fields(None, None, None, -1)
    except ValueError:
        pass
    else:
        raise AssertionError("accepted a negative cover time")


def test_append_major_with_video() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "clip", "--major", "--image", "https://x.test/p.gif", "--video", "https://x.test/c.mp4", "--video-cover", "4.5")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["video"] == "https://x.test/c.mp4" and e["video_cover"] == 4.5, e
    r = append(ws, "small", "--video", "https://x.test/c.mp4")
    assert r.returncode == 1 and "need --major" in r.stderr, r.stderr
    r = append(ws, "bad", "--major", "--video", "https://x.test/c.gif")
    assert r.returncode == 1 and ".mp4" in r.stderr, r.stderr
    r = append(ws, "nocover", "--major", "--video-cover", "2")
    assert r.returncode == 1 and "needs a video" in r.stderr, r.stderr


def test_set_major_attaches_and_clears_video() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--video", "https://x.test/c.mp4")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["video"] == "https://x.test/c.mp4" and "video_cover" not in e, e
    r = run(SET_MAJOR, ws, "--id", "drop", "--video-cover", "3")
    assert r.returncode == 0 and read_changelog(ws)["entries"][0]["video_cover"] == 3.0, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--clear-video", "--video-cover", "1")
    assert r.returncode == 1 and "contradict" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--clear-video")
    e = read_changelog(ws)["entries"][0]
    assert r.returncode == 0 and "video" not in e and "video_cover" not in e, (r.stderr, e)


def test_set_major_captions_a_video() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--video-caption", "2", "One")
    assert r.returncode == 1 and "need a video" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--video", "https://x.test/c.mp4", "--video-caption", "2", "One", "--video-caption", "4.5", "Two")
    want = [{"until": 2.0, "text": "One"}, {"until": 4.5, "text": "Two"}]
    assert r.returncode == 0 and read_changelog(ws)["entries"][0]["video_captions"] == want, r.stderr
    for bad in (["2", "a", "2", "b"], ["0", "a"], ["2", " "], ["2", "x" * 61], ["2", "a \u2014 b"]):
        args = [x for i in range(0, len(bad), 2) for x in ("--video-caption", *bad[i:i + 2])]
        assert run(SET_MAJOR, ws, "--id", "drop", *args).returncode == 1, bad
    assert run(SET_MAJOR, ws, "--id", "drop", "--clear-video").returncode == 0
    assert "video_captions" not in read_changelog(ws)["entries"][0]


def test_set_major_attaches_and_clears_loop() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--image", "https://x.test/p.gif", "--loop", "https://x.test/p.loop.mp4")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["loop"] == "https://x.test/p.loop.mp4" and e["image"] == "https://x.test/p.gif", e
    for bad in ("http://x.test/p.mp4", "https://x.test/p.gif", "https://x.test/a b.mp4"):
        r = run(SET_MAJOR, ws, "--id", "drop", "--loop", bad)
        assert r.returncode == 1 and "loop" in r.stderr, (bad, r.stderr)
    r = run(SET_MAJOR, ws, "--id", "drop", "--loop", "https://x.test/q.mp4", "--clear-loop")
    assert r.returncode == 1 and "contradicts" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--clear-loop")
    e = read_changelog(ws)["entries"][0]
    assert r.returncode == 0 and "loop" not in e and e["image"] == "https://x.test/p.gif", (r.stderr, e)


def test_set_major_feed_fit_and_back_to_crop() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--image", "https://x.test/p.png", "--feed", "fit")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["feed"] == "fit" and e["image"] == "https://x.test/p.png", e
    r = run(SET_MAJOR, ws, "--id", "drop", "--feed", "stretch")
    assert r.returncode == 2 and "feed" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--notable")
    assert r.returncode == 0 and read_changelog(ws)["entries"][0]["feed"] == "fit", "other flags keep it"
    r = run(SET_MAJOR, ws, "--id", "drop", "--feed", "crop")
    e = read_changelog(ws)["entries"][0]
    assert r.returncode == 0 and "feed" not in e, (r.stderr, e)
    try:
        changelog_io.validate_major_fields(None, None, feed="stretch")
        raise AssertionError("a bad feed passed")
    except ValueError as err:
        assert "feed" in str(err)


def test_feed_never_rendered_into_notes() -> None:
    entry = {"id": "x", "title": "T", "type": "feature", "major": True, "image": "https://x.test/p.png", "feed": "fit"}
    assert "fit" not in changelog_io._render_major(entry)


def test_loop_never_rendered_into_notes() -> None:
    entry = {"id": "x", "title": "T", "type": "feature", "major": True, "image": "https://x.test/p.gif",
             "loop": "https://x.test/p.loop.mp4"}
    assert "loop.mp4" not in changelog_io._render_major(entry)


def test_videos_per_format_append_set_and_clear() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "site", "--major", "--image", "https://x.test/p.jpg",
               "--video-feed", "https://x.test/feed.mp4", "--video-tiktok", "https://x.test/tt.mp4", "--video-cover", "0.5")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    # A cover time needs only a clip per format, not the single video.
    assert e["videos"] == {"feed": "https://x.test/feed.mp4", "tiktok": "https://x.test/tt.mp4"} and "video" not in e, e
    r = append(ws, "small", "--video-story", "https://x.test/s.mp4")
    assert r.returncode == 1 and "need --major" in r.stderr, r.stderr
    r = append(ws, "bad", "--major", "--video-story", "https://x.test/s.gif")
    assert r.returncode == 1 and "story video" in r.stderr, r.stderr
    # set-major merges a format in over the others, and --clear-video drops every clip.
    r = run(SET_MAJOR, ws, "--id", "site", "--video-story", "https://x.test/st.mp4")
    assert r.returncode == 0, r.stderr
    assert set(read_changelog(ws)["entries"][0]["videos"]) == {"feed", "story", "tiktok"}
    r = run(SET_MAJOR, ws, "--id", "site", "--clear-video")
    e = read_changelog(ws)["entries"][0]
    assert r.returncode == 0 and "videos" not in e and "video_cover" not in e, (r.stderr, e)
    try:
        changelog_io.validate_major_fields(None, None, videos={"square": "https://x.test/q.mp4"})
    except ValueError:
        pass
    else:
        raise AssertionError("accepted an unknown format")


def test_mentions_merge_validate_and_clear() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "event", "--major", "--mention", "AshSeven", "instagram", "@ashyseven7")
    assert r.returncode == 0, r.stderr
    r = run(SET_MAJOR, ws, "--id", "event", "--mention", "AshSeven", "tiktok", "@ashseventh")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["mentions"] == {"AshSeven": {"instagram": "@ashyseven7", "tiktok": "@ashseventh"}}, e
    r = run(SET_MAJOR, ws, "--id", "event", "--mention", "AshSeven", "facebook", "@ash")
    assert r.returncode == 1 and "platform must be one of" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "event", "--mention", "AshSeven", "tiktok", "ashseventh")
    assert r.returncode == 1 and "look like @name" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "event", "--clear-mentions")
    assert r.returncode == 0 and "mentions" not in read_changelog(ws)["entries"][0], r.stderr
    r = append(ws, "small", "--mention", "A", "tiktok", "@a")
    assert r.returncode == 1 and "need --major" in r.stderr, r.stderr


BILIBILI_OK = {
    "title": {"zh": "地牢列车 更新", "en": "Dungeon Train update"},
    "description": {"zh": "第一行\n第二行", "en": "Line one\nLine two"},
    "tags": {"zh": ["我的世界", "模组"], "en": ["Minecraft", "mod"]},
}


def test_validate_bilibili_limits() -> None:
    assert changelog_io.validate_bilibili(BILIBILI_OK) == BILIBILI_OK
    bad = [
        {**BILIBILI_OK, "title": {"zh": "长" * 81, "en": "x"}},
        {**BILIBILI_OK, "title": {"zh": "a", "en": "x \u2014 y"}},
        {**BILIBILI_OK, "description": {"zh": "a" * 2001, "en": "x"}},
        {**BILIBILI_OK, "tags": {"zh": [f"t{i}" for i in range(11)], "en": ["a"]}},
        {**BILIBILI_OK, "tags": {"zh": ["a" * 21], "en": ["a"]}},
        {**BILIBILI_OK, "tags": {"zh": ["a", "a"], "en": ["a"]}},
        {**BILIBILI_OK, "tags": {"zh": [], "en": ["a"]}},
        {**BILIBILI_OK, "title": {"zh": "a"}},
        {"title": BILIBILI_OK["title"], "tags": BILIBILI_OK["tags"]},
        {**BILIBILI_OK, "extra": 1},
    ]
    for b in bad:
        try:
            changelog_io.validate_bilibili(b)
        except ValueError:
            continue
        raise AssertionError(f"accepted {b!r}")


def test_set_bilibili_sets_and_clears() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    path = os.path.join(ws, "bili.json")
    with open(path, "w", encoding="utf-8") as f:
        json.dump(BILIBILI_OK, f, ensure_ascii=False)
    by = ("--by", "Claude Opus 5.5")
    r = run(SET_BILIBILI, ws, "--id", "drop", "--file", path, *by)
    assert r.returncode == 1 and "not a major entry" in r.stderr, r.stderr
    assert run(SET_MAJOR, ws, "--id", "drop", "--image", "https://x.test/p.png").returncode == 0
    r = run(SET_BILIBILI, ws, "--id", "drop", "--file", path)
    assert r.returncode == 2 and "--by is required" in r.stderr, r.stderr
    r = run(SET_BILIBILI, ws, "--id", "drop", "--file", path, *by)
    assert r.returncode == 0, r.stderr
    written = {**BILIBILI_OK, "by": "Claude Opus 5.5"}
    assert read_changelog(ws)["entries"][0]["bilibili"] == written
    with open(path, "w", encoding="utf-8") as f:
        json.dump({**BILIBILI_OK, "title": {"zh": "a" * 81, "en": "x"}}, f)
    r = run(SET_BILIBILI, ws, "--id", "drop", "--file", path, *by)
    assert r.returncode == 1 and "80" in r.stderr, r.stderr
    assert read_changelog(ws)["entries"][0]["bilibili"] == written, "a refused file must not write"
    r = run(SET_BILIBILI, ws, "--id", "drop", "--clear")
    assert r.returncode == 0 and "bilibili" not in read_changelog(ws)["entries"][0], r.stderr
    r = run(SET_BILIBILI, ws, "--id", "nope", "--clear")
    assert r.returncode == 1 and "no changelog entry" in r.stderr, r.stderr


def test_set_major_milestone_sets_keeps_and_drops() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--milestone")
    assert r.returncode == 0, r.stderr
    assert read_changelog(ws)["entries"][0]["milestone"] is True
    r = run(SET_MAJOR, ws, "--id", "drop", "--image", "https://x.test/p.png")
    assert r.returncode == 0 and read_changelog(ws)["entries"][0]["milestone"] is True, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--not-milestone")
    assert r.returncode == 0 and "milestone" not in read_changelog(ws)["entries"][0], r.stderr


def test_set_major_notable_sets_keeps_and_drops() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    assert append(ws, "drop").returncode == 0
    r = run(SET_MAJOR, ws, "--id", "drop", "--notable")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["major"] is True and e["notable"] is True, e
    r = run(SET_MAJOR, ws, "--id", "drop", "--image", "https://x.test/p.png")
    assert r.returncode == 0 and read_changelog(ws)["entries"][0]["notable"] is True, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--milestone")
    assert r.returncode == 1 and "milestone and a notable" in r.stderr, r.stderr
    r = run(SET_MAJOR, ws, "--id", "drop", "--not-notable")
    e = read_changelog(ws)["entries"][0]
    assert r.returncode == 0 and "notable" not in e and e["major"] is True, r.stderr


def test_append_notable_implies_major() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "mid", "--notable", "--image", "https://x.test/p.png")
    assert r.returncode == 0, r.stderr
    e = read_changelog(ws)["entries"][0]
    assert e["major"] is True and e["notable"] is True and e["image"] == "https://x.test/p.png", e


def test_render_full_major_leads_before_notable() -> None:
    notable = {"id": "n", "version": "1.2.0", "type": "feat", "tags": ["feature"],
               "title": "Mid Drop", "summary": "Mid.", "major": True, "notable": True}
    major = {"id": "m", "version": "1.2.0", "type": "feat", "tags": ["feature"],
             "title": "Big Drop", "summary": "Big.", "major": True}
    md = changelog_io.render_markdown([notable, major])
    assert md.startswith("# Big Drop\n\nBig.\n\n# Mid Drop\n\nMid."), md


# ---------------------------------------------------------------------------
# Per-entry layout: unreleased entries live in unreleased/<id>.json so PRs never conflict
# ---------------------------------------------------------------------------

def unreleased_dir(ws: str) -> str:
    return os.path.join(ws, ".github/release-notes/unreleased")


def test_append_writes_only_its_own_entry_file() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    write_changelog(ws, {"entries": [_entry("old", "0.290.0", "v0.290.0")]})
    with open(changelog_path(ws), "rb") as f:
        before = f.read()
    assert append(ws, "feature-x").returncode == 0
    with open(changelog_path(ws), "rb") as f:
        assert f.read() == before  # the shared ledger is never touched by a PR
    assert os.listdir(unreleased_dir(ws)) == ["feature-x.json"]
    with open(os.path.join(unreleased_dir(ws), "feature-x.json")) as f:
        assert json.load(f)["id"] == "feature-x"


def test_append_refuses_id_that_is_not_a_file_slug() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    r = append(ws, "../escape")
    assert r.returncode != 0 and "::error::" in r.stderr
    assert not os.path.exists(os.path.join(ws, ".github/escape.json"))


def test_append_duplicate_of_released_id_refused() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    write_changelog(ws, {"entries": [_entry("old", "0.290.0", "v0.290.0")]})
    r = append(ws, "old")
    assert r.returncode != 0 and "already exists" in r.stderr
    assert not os.path.exists(unreleased_dir(ws))


def test_load_refuses_id_in_both_ledger_and_unreleased() -> None:
    ws = make_workspace()
    write_changelog(ws, {"entries": [_entry("a", released_in="v0.290.0")]})
    os.makedirs(unreleased_dir(ws))
    changelog_io.write_json(os.path.join(unreleased_dir(ws), "a.json"), _entry("a"))
    try:
        changelog_io.load_changelog(changelog_path(ws))
    except ValueError as e:
        assert "both" in str(e)
    else:
        raise AssertionError("duplicate id across ledger and unreleased/ was accepted")


def test_load_refuses_file_name_id_mismatch() -> None:
    ws = make_workspace()
    os.makedirs(unreleased_dir(ws))
    changelog_io.write_json(os.path.join(unreleased_dir(ws), "a.json"), _entry("b"))
    try:
        changelog_io.load_changelog(changelog_path(ws))
    except ValueError as e:
        assert "matches the file name" in str(e)
    else:
        raise AssertionError("an entry file named for another id was accepted")


def test_mark_folds_entry_files_into_ledger() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    write_changelog(ws, {"entries": [_entry("old", "0.290.0", "v0.290.0")]})
    append(ws, "feat-a")
    append(ws, "feat-b")
    r = run(MARK, ws, "--released-in", "v0.291.0")
    assert r.returncode == 0 and "count=2" in r.stdout, r.stdout + r.stderr
    assert os.listdir(unreleased_dir(ws)) == []
    with open(changelog_path(ws)) as f:
        ledger = json.load(f)["entries"]
    assert [e["id"] for e in ledger] == ["old", "feat-a", "feat-b"]
    assert all(e["released"] for e in ledger)


def test_mark_release_ledger_reads_snapshot_unreleased_dir() -> None:
    ws = make_workspace()
    write_gradle(ws, "0.290.3")
    write_changelog(ws, {"entries": [_entry("old", "0.290.0", "v0.290.0")]})
    append(ws, "a")
    append(ws, "b")
    # The release commit's whole release-notes dir (as git archive extracts it).
    snap = os.path.join(ws, "snap/.github/release-notes")
    shutil.copytree(os.path.join(ws, ".github/release-notes"), snap)
    append(ws, "late")  # merged after the cut
    r = run(MARK, ws, "--released-in", "v0.291.0", "--release-ledger", os.path.join(snap, "changelog.json"))
    assert r.returncode == 0 and "count=2" in r.stdout, r.stdout + r.stderr
    assert os.listdir(unreleased_dir(ws)) == ["late.json"]
    entries = {e["id"]: e for e in read_changelog(ws)["entries"]}
    assert entries["a"]["released_in"] == entries["b"]["released_in"] == "v0.291.0"
    assert entries["late"]["released"] is False


def test_legacy_unreleased_in_ledger_still_renders_and_migrates() -> None:
    # A release commit cut before this layout keeps unreleased entries in changelog.json.
    ws = make_workspace()
    write_changelog(ws, {"entries": [_entry("old", "0.290.0", "v0.290.0"), _entry("legacy")]})
    assert "T legacy" in run(RENDER, ws).stdout
    changelog_io.save_changelog(changelog_io.load_changelog(changelog_path(ws)), changelog_path(ws))
    assert os.listdir(unreleased_dir(ws)) == ["legacy.json"]
    assert [e["id"] for e in read_changelog(ws)["entries"]] == ["old", "legacy"]


def test_shipped_ledger_round_trips_byte_identical() -> None:
    ws = make_workspace()
    notes = os.path.join(ws, ".github/release-notes")
    shutil.copy(SHIPPED_CHANGELOG, changelog_path(ws))
    shipped_dir = os.path.join(os.path.dirname(SHIPPED_CHANGELOG), "unreleased")
    if os.path.isdir(shipped_dir):
        shutil.copytree(shipped_dir, unreleased_dir(ws))
    before = {p: open(os.path.join(notes, p), "rb").read() for p in _tree(notes)}
    changelog_io.save_changelog(changelog_io.load_changelog(changelog_path(ws)), changelog_path(ws))
    after = {p: open(os.path.join(notes, p), "rb").read() for p in _tree(notes)}
    assert before == after
    with open(SHIPPED_CHANGELOG) as f:
        assert all(e["released"] for e in json.load(f)["entries"]), "unreleased entry left in changelog.json"


def _tree(root: str) -> list[str]:
    return sorted(os.path.relpath(os.path.join(d, n), root) for d, _, ns in os.walk(root) for n in ns)


def _seed_repo_with_scripts(root: str) -> tuple[str, str]:
    """(bare origin, seed checkout) holding the release-notes scripts and one released entry."""
    origin = os.path.join(root, "origin.git")
    _git(root, "init", "-q", "--bare", "-b", "main", origin)
    seed = os.path.join(root, "seed")
    _git(root, "clone", "-q", origin, seed)
    shutil.copytree(HERE, os.path.join(seed, "scripts/release-notes"),
                    ignore=shutil.ignore_patterns("__pycache__", "test_*"))
    os.makedirs(os.path.join(seed, ".github/release-notes"))
    write_gradle(seed, "0.290.0")
    write_changelog(seed, {"entries": [_entry("old", "0.290.0", "v0.290.0")]})
    _git(seed, "add", ".")
    _git(seed, "commit", "-qm", "seed")
    _git(seed, "push", "-q", "origin", "HEAD:main")
    return origin, seed


def _branch_with_entry(seed: str, name: str) -> None:
    _git(seed, "checkout", "-q", "-b", name, "origin/main")
    r = subprocess.run([sys.executable, "scripts/release-notes/append-entry.py", "--id", name,
                        "--type", "feat", "--title", name, "--summary", "S.", "--no-topical-tags"],
                       cwd=seed, capture_output=True, text=True,
                       env={k: v for k, v in os.environ.items() if k != "CHANGELOG_FILE"})
    assert r.returncode == 0, r.stderr
    _git(seed, "add", ".github/release-notes")
    _git(seed, "commit", "-qm", f"feat: {name}")


def _squash_merge(seed: str, branch: str) -> None:
    """GitHub-style squash merge of `branch` into main; raises on conflict."""
    _git(seed, "checkout", "-q", "main")
    _git(seed, "merge", "-q", "--squash", branch)
    _git(seed, "commit", "-qm", f"merge {branch}")
    _git(seed, "push", "-q", "origin", "main")


def test_two_entry_branches_merge_in_either_order_and_survive_a_release() -> None:
    for order in (("feat-a", "feat-b"), ("feat-b", "feat-a")):
        root = tempfile.mkdtemp(prefix="changelog-merge-order-")
        origin, seed = _seed_repo_with_scripts(root)
        _git(seed, "checkout", "-q", "-B", "main", "origin/main")
        for name in ("feat-a", "feat-b", "feat-c"):
            _branch_with_entry(seed, name)
        for name in order:
            _squash_merge(seed, name)  # no conflict either way
        # A real release marks a and b on main while feat-c is still open.
        work = os.path.join(root, "work")
        _git(root, "clone", "-q", origin, work)
        r = _run_mark_push(work, _git(work, "rev-parse", "HEAD"))
        assert r.returncode == 0, r.stdout + r.stderr
        _git(seed, "fetch", "-q", "origin")
        _git(seed, "checkout", "-q", "-B", "main", "origin/main")
        _squash_merge(seed, "feat-c")  # the open PR still merges clean after the release
        entries = _origin_entries(origin)
        assert entries["feat-a"]["released_in"] == entries["feat-b"]["released_in"] == "v0.291.0"
        assert entries["feat-c"]["released"] is False
        out = subprocess.run([sys.executable, "scripts/release-notes/render-unreleased.py"], cwd=seed,
                             capture_output=True, text=True,
                             env={k: v for k, v in os.environ.items() if k != "CHANGELOG_FILE"}).stdout
        assert "**feat-c**" in out and "feat-a" not in out, out


def main() -> int:
    tests = [
        test_link_changelog_links_title_and_appends_read_more,
        test_link_changelog_is_idempotent_and_strip_reverses_it,
        test_link_changelog_generated_notes_get_footer_only,
        test_link_changelog_leaves_a_heading_linking_elsewhere,
        test_link_changelog_rejects_unknown_args,
        test_link_changelog_release_links_title_to_that_version,
        test_link_changelog_no_footer_keeps_linked_heading_for_discord,
        test_append_computes_minor_bump_when_patch_nonzero,
        test_append_computes_minor_bump_when_patch_zero,
        test_append_version_override,
        test_append_records_all_fields,
        test_append_duplicate_id_refused,
        test_append_addresses_recorded_and_ordered,
        test_append_addresses_omitted_when_none,
        test_append_unknown_address_rejected,
        test_append_bad_version_override_rejected,
        test_append_creates_file_when_missing,
        test_append_type_derived_tag_always_present,
        test_append_topical_tags_merged_and_ordered,
        test_append_unknown_tag_rejected,
        test_normalise_tags_chore_derives_internal,
        test_append_refuses_without_tag_decision,
        test_append_no_topical_tags_is_explicit_opt_out,
        test_append_tag_guide_prints_every_topical_tag,
        test_set_tags_applies_mapping_and_rederives_type_tag,
        test_set_tags_rejects_unknown_id_or_tag_without_writing,
        test_set_tags_dry_run_writes_nothing,
        test_render_leads_with_tag_counts,
        test_render_major_opens_notes_outside_versions,
        test_render_major_description_and_image,
        test_validate_major_fields_rejects_bad_image_and_blank_description,
        test_append_major_with_description_and_image,
        test_set_major_attaches_and_clears_image,
        test_validate_major_fields_video_and_cover,
        test_append_major_with_video,
        test_set_major_attaches_and_clears_video,
        test_set_major_attaches_and_clears_loop,
        test_set_major_feed_fit_and_back_to_crop,
        test_feed_never_rendered_into_notes,
        test_loop_never_rendered_into_notes,
        test_set_major_milestone_sets_keeps_and_drops,
        test_set_major_notable_sets_keeps_and_drops,
        test_validate_bilibili_limits,
        test_set_bilibili_sets_and_clears,
        test_append_notable_implies_major,
        test_render_full_major_leads_before_notable,
        test_render_tag_line_empty_when_untagged,
        test_render_groups_by_version_newest_first,
        test_render_only_unreleased,
        test_render_empty_when_nothing_unreleased,
        test_render_last_picks_highest_released_in,
        test_render_last_groups_multiple_versions_in_one_release,
        test_render_last_ignores_unreleased,
        test_render_last_empty_when_nothing_released,
        test_mark_flips_and_stamps,
        test_mark_noop_when_nothing_unreleased,
        test_mark_leaves_already_released_alone,
        test_mark_release_ledger_skips_entries_merged_after_cut,
        test_mark_release_ledger_rerun_is_noop,
        test_mark_release_ledger_warns_on_missing_id,
        test_mark_release_ledger_unreadable_fails_without_writing,
        test_mark_released_is_immutable_and_scoped,
        test_mark_push_retries_from_fresh_main_after_race,
        test_mark_push_noop_when_already_marked,
        test_end_to_end_append_render_mark_render,
        test_produced_and_shipped_changelog_match_schema,
        test_append_writes_only_its_own_entry_file,
        test_append_refuses_id_that_is_not_a_file_slug,
        test_append_duplicate_of_released_id_refused,
        test_load_refuses_id_in_both_ledger_and_unreleased,
        test_load_refuses_file_name_id_mismatch,
        test_mark_folds_entry_files_into_ledger,
        test_mark_release_ledger_reads_snapshot_unreleased_dir,
        test_legacy_unreleased_in_ledger_still_renders_and_migrates,
        test_shipped_ledger_round_trips_byte_identical,
        test_two_entry_branches_merge_in_either_order_and_survive_a_release,
    ]
    failed = 0
    for t in tests:
        try:
            t()
        except AssertionError as e:
            print(f"FAIL {t.__name__}: {e}")
            failed += 1
        except Exception as e:  # noqa: BLE001 — surface unexpected errors per-test
            print(f"ERROR {t.__name__}: {type(e).__name__}: {e}")
            failed += 1
    print(f"\n{len(tests) - failed}/{len(tests)} passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
