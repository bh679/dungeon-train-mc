#!/usr/bin/env python3
"""Unit tests for notify-perks-channel.py (held perk notes → private Value Adders channel).

Runnable directly or by pytest. Local-only, like test_notify_highlights.py.
"""
import importlib.util
import os
import subprocess
import sys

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
    assert "# Perks changelog so far" in r.stdout
    assert "batch.json" not in r.stdout


if __name__ == "__main__":
    for name, fn in sorted(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
            print(f"ok  {name}")
