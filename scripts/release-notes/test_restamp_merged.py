#!/usr/bin/env python3
"""Tests for restamp-merged.py: a merge's added entries get the version main gave it."""
import importlib.util
import json
import os
import subprocess
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "restamp-merged.py")
_spec = importlib.util.spec_from_file_location("restamp_merged", SCRIPT)
restamp_merged = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(restamp_merged)

UNRELEASED = ".github/release-notes/unreleased"


def _git(repo: str, *args: str) -> str:
    return subprocess.run(
        ["git", *args], cwd=repo, check=True, stdout=subprocess.PIPE, text=True,
        env={**os.environ, "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t",
             "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t"},
    ).stdout.strip()


def _entry(entry_id: str, version: str, released: bool = False) -> dict:
    return {"id": entry_id, "version": version, "type": "fix", "tags": ["fix"],
            "title": "t", "summary": "s", "date": "2026-12-13", "released": released,
            "released_in": None, "released_at": None}


def _write(repo: str, entry: dict) -> str:
    rel = os.path.join(UNRELEASED, entry["id"] + ".json")
    os.makedirs(os.path.join(repo, UNRELEASED), exist_ok=True)
    with open(os.path.join(repo, rel), "w") as f:
        json.dump(entry, f, indent=2)
        f.write("\n")
    return rel


def _repo_with_two_merges() -> tuple[str, str, str]:
    """A repo where merge A added 'a' and merge B added 'b', both stamped 0.10.0 on their branches."""
    repo = tempfile.mkdtemp(prefix="restamp-test-")
    _git(repo, "init", "-q")
    _write(repo, _entry("old", "0.9.0"))
    _git(repo, "add", "-A")
    _git(repo, "commit", "-qm", "base")
    _write(repo, _entry("a", "0.10.0"))
    _git(repo, "add", "-A")
    _git(repo, "commit", "-qm", "merge A")
    sha_a = _git(repo, "rev-parse", "HEAD")
    _write(repo, _entry("b", "0.10.0"))
    _git(repo, "add", "-A")
    _git(repo, "commit", "-qm", "merge B")
    sha_b = _git(repo, "rev-parse", "HEAD")
    return repo, sha_a, sha_b


def _version(repo: str, entry_id: str) -> str:
    with open(os.path.join(repo, UNRELEASED, entry_id + ".json")) as f:
        return json.load(f)["version"]


def test_only_the_merges_own_entries_are_restamped() -> None:
    repo, sha_a, sha_b = _repo_with_two_merges()
    cwd = os.getcwd()
    os.chdir(repo)
    try:
        assert restamp_merged.added_entry_files(sha_a) == [f"{UNRELEASED}/a.json"]
        restamp_merged.restamp(restamp_merged.added_entry_files(sha_a), "0.10.0")
        restamp_merged.restamp(restamp_merged.added_entry_files(sha_b), "0.11.0")
    finally:
        os.chdir(cwd)
    assert _version(repo, "a") == "0.10.0"
    assert _version(repo, "b") == "0.11.0"
    assert _version(repo, "old") == "0.9.0"


def test_missing_and_released_files_are_skipped() -> None:
    repo = tempfile.mkdtemp(prefix="restamp-test-")
    rel = _write(repo, _entry("shipped", "0.5.0", released=True))
    path = os.path.join(repo, rel)
    changed = restamp_merged.restamp([path, os.path.join(repo, "gone.json")], "0.6.0")
    assert changed == []
    assert _version(repo, "shipped") == "0.5.0"


def test_no_change_when_version_already_right() -> None:
    repo = tempfile.mkdtemp(prefix="restamp-test-")
    path = os.path.join(repo, _write(repo, _entry("x", "0.7.0")))
    assert restamp_merged.restamp([path], "0.7.0") == []


def test_bad_version_refused() -> None:
    try:
        restamp_merged.restamp([], "0.7")
    except ValueError:
        return
    raise AssertionError("expected ValueError")


def test_merge_adding_no_entries_lists_none() -> None:
    repo, _sha_a, _sha_b = _repo_with_two_merges()
    with open(os.path.join(repo, "README"), "w") as f:
        f.write("x\n")
    _git(repo, "add", "-A")
    _git(repo, "commit", "-qm", "docs")
    assert restamp_merged.added_entry_files(_git(repo, "rev-parse", "HEAD"), cwd=repo) == []


def test_held_launch_move_counts_as_added() -> None:
    repo = tempfile.mkdtemp(prefix="restamp-test-")
    _git(repo, "init", "-q")
    held = ".github/release-notes/held/perks"
    os.makedirs(os.path.join(repo, held))
    with open(os.path.join(repo, held, "p.json"), "w") as f:
        json.dump(_entry("p", "0.3.0"), f, indent=2)
    _git(repo, "add", "-A")
    _git(repo, "commit", "-qm", "held")
    os.makedirs(os.path.join(repo, UNRELEASED))
    _git(repo, "mv", f"{held}/p.json", f"{UNRELEASED}/p.json")
    _git(repo, "commit", "-qm", "launch")
    assert restamp_merged.added_entry_files("HEAD", cwd=repo) == [f"{UNRELEASED}/p.json"]


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
            print(f"ok {name}")
