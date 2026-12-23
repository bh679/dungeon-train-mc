#!/usr/bin/env python3
"""Unit tests for notify-perks-channel.py (held perk notes → private Value Adders channel).

Runnable directly or by pytest; build.yml runs it.
"""
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
from types import SimpleNamespace

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "notify-perks-channel.py")
_spec = importlib.util.spec_from_file_location("notify_perks_channel", SCRIPT)
npc = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(npc)

HELD = npc.HELD_DIR


def test_previous_tag_is_highest_lower_semver():
    tags = ["v0.2094.0", "v0.999.0", "v0.2095.0", "v0.2093.3", "not-a-tag"]
    assert npc.previous_tag("v0.2095.0", tags) == "v0.2094.0"
    assert npc.previous_tag("v0.2094.0", tags) == "v0.2093.3"
    assert npc.previous_tag("v0.1.0", tags) is None
    assert npc.previous_tag("bad", tags) is None


def test_held_files_skips_batch_and_other_folders():
    paths = [f"{HELD}/b.json", f"{HELD}/batch.json", f"{HELD}/a.json", f"{HELD}/a.json",
             ".github/release-notes/unreleased/x.json", f"{HELD}/sub/c.json", f"{HELD}/notes.md"]
    assert npc.held_files(paths) == [f"{HELD}/a.json", f"{HELD}/b.json"]


def test_entry_block_title_summary_highlights():
    block = npc.entry_block({"title": " Perks menu ", "summary": "Press P.", "highlights": ["One", " ", "Two"]})
    assert block == "**Perks menu**\nPress P.\n- One\n- Two"


def test_build_messages_one_when_small():
    msgs = npc.build_messages([{"title": "A", "summary": "a"}, {"title": "B"}], "Perks in v1.2.0")
    assert msgs == ["# Perks in v1.2.0\n\n**A**\na\n\n**B**"]


def test_build_messages_splits_under_cap():
    entries = [{"title": f"T{i}", "summary": "x" * 600} for i in range(8)]
    msgs = npc.build_messages(entries, "Perks in v1.2.0")
    assert len(msgs) > 1
    assert all(len(m) <= npc.CONTENT_LIMIT for m in msgs)
    assert msgs[1].startswith("# Perks in v1.2.0 (continued)")
    assert sum(m.count("**T") for m in msgs) == 8


def test_payload_never_pings():
    assert npc.payload("hi")["allowed_mentions"] == {"parse": []}


def test_no_webhook_skips_cleanly():
    env = {k: v for k, v in os.environ.items() if k not in ("DISCORD_PERKS_WEBHOOK_URL", "DRY_RUN")}
    r = subprocess.run([sys.executable, SCRIPT, "--all"], capture_output=True, text=True, env=env)
    assert r.returncode == 0
    assert "not set" in r.stdout


def test_dry_run_all_reads_real_backlog():
    env = {**os.environ, "DRY_RUN": "1"}
    env.pop("DISCORD_PERKS_WEBHOOK_URL", None)
    r = subprocess.run([sys.executable, SCRIPT, "--all"], capture_output=True, text=True, env=env)
    assert r.returncode == 0, r.stderr
    if os.path.isdir(os.path.join(npc.REPO_ROOT, npc.HELD_DIR)):
        assert "# Perks changelog so far" in r.stdout
    else:  # launched: the backlog is in unreleased/, nothing is held
        assert "nothing posted" in r.stdout
    assert "batch.json" not in r.stdout


class _ReleaseRepo:
    """A throwaway repo shaped like a release run that main overtook: v1.0.0 → built commit (adds
    shipped.json) → a later merge (adds later.json, rewords shipped.json), checked out at the latter."""

    def __enter__(self):
        self._tmp = tempfile.TemporaryDirectory()
        self._root, npc.REPO_ROOT = npc.REPO_ROOT, self._tmp.name
        self.git("init", "-q")
        self.write("old", "Old")
        self.commit()
        self.git("tag", "v1.0.0")
        self.write("shipped", "Shipped")
        self.built = self.commit()
        self.write("later", "Later")
        self.write("shipped", "Reworded later")
        self.commit()
        return self

    def __exit__(self, *_):
        npc.REPO_ROOT = self._root
        self._tmp.cleanup()

    def git(self, *args):
        return subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.invalid",
                               "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null", *args],
                              cwd=self._tmp.name, check=True, capture_output=True, text=True).stdout.strip()

    def write(self, name, title):
        folder = os.path.join(self._tmp.name, HELD)
        os.makedirs(folder, exist_ok=True)
        with open(os.path.join(folder, f"{name}.json"), "w", encoding="utf-8") as f:
            json.dump({"id": name, "title": title}, f)

    def commit(self):
        self.git("add", "-A")
        self.git("commit", "-qm", "x")
        return self.git("rev-parse", "HEAD")


def _titles(**kw):
    args = SimpleNamespace(**{"all": False, "tag": "v1.1.0", "since": "v1.0.0", "until": None, **kw})
    files, _, ref = npc.pick_files(args)
    return [npc.load_entry(p, ref)["title"] for p in files]


def test_until_leaves_out_merges_after_the_built_commit():
    with _ReleaseRepo() as repo:
        assert _titles(until=repo.built) == ["Shipped"]  # not Later, and not the reworded text


def test_default_until_is_the_tag():
    with _ReleaseRepo() as repo:
        repo.git("tag", "v1.1.0", repo.built)
        assert _titles() == ["Shipped"]


def test_missing_tag_is_fetched_from_origin():
    with _ReleaseRepo() as repo, tempfile.TemporaryDirectory() as origin:
        repo.git("tag", "v1.1.0", repo.built)
        repo.git("clone", "-q", "--bare", ".", origin)
        repo.git("tag", "-d", "v1.1.0")
        repo.git("remote", "add", "origin", origin)
        assert _titles() == ["Shipped"]


def test_unknown_commit_stops_instead_of_using_head():
    with _ReleaseRepo():
        for kw in ({}, {"until": "0" * 40}, {"since": "v0.9.0", "until": "HEAD"}):
            try:
                _titles(**kw)
            except SystemExit as err:
                assert "not a known commit" in str(err)
            else:
                raise AssertionError(f"{kw} should have stopped")


def test_release_workflow_bounds_the_perk_notes():
    with open(os.path.join(HERE, "..", "..", ".github", "workflows", "release.yml"), encoding="utf-8") as f:
        assert 'notify-perks-channel.py --tag "$RELEASE_TAG" --until "$RELEASE_SHA"' in f.read()


if __name__ == "__main__":
    for name, fn in sorted(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
            print(f"ok  {name}")
