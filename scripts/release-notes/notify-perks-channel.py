#!/usr/bin/env python3
"""Post the real perk notes a release shipped to the private Value Adders perks channel on Discord.

Perk changes go out publicly as vague "something secret" entries; their real notes live in the
held backlog `.github/release-notes/held/perks/` (one JSON per change). Value Adders test perks, so
this posts those real notes to a Discord channel only they can see, with every release.

"Shipped in this release" = held perk files ADDED between the previous release tag and this one
(git diff --diff-filter=A), read as they were at that commit. release.yml passes --until with the
commit it built: its checkout has moved on to later main by then, and PRs merged mid-run have not
shipped yet. No state is written back, so it never races the mark-released push.
A release with no new held perk entries posts nothing.

Env:
  DISCORD_PERKS_WEBHOOK_URL  Webhook of the Value Adders perks channel (secret). Unset → skip, exit 0.
  GH_TOKEN                   gh CLI auth, to find the previous release (not needed with --since/--all).
  DRY_RUN=1                  Print the messages instead of posting.

Usage:
  python3 scripts/release-notes/notify-perks-channel.py --tag v0.2095.0
  python3 scripts/release-notes/notify-perks-channel.py --tag v0.2095.0 --since v0.2090.0
  python3 scripts/release-notes/notify-perks-channel.py --tag v0.2095.0 --until <built commit>
  python3 scripts/release-notes/notify-perks-channel.py --all     # the whole backlog (seed the channel)
"""
import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request

LOGO_URL = "https://raw.githubusercontent.com/bh679/dungeon-train-mc/main/src/main/resources/logo.png"
USER_AGENT = "DiscordBot (https://github.com/bh679/dungeon-train-mc, 1)"  # Python-urllib is blocked
CONTENT_LIMIT = 2000  # Discord message content cap
REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
HELD_DIR = ".github/release-notes/held/perks"
SKIP_FILES = {"batch.json"}
TAG_RE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)$")


def _version(tag: str) -> tuple[int, int, int] | None:
    m = TAG_RE.match(tag or "")
    return tuple(int(p) for p in m.groups()) if m else None


def previous_tag(tag: str, release_tags: list[str]) -> str | None:
    """The highest release tag below `tag` (by SemVer), or None."""
    mine = _version(tag)
    if mine is None:
        return None
    older = [(v, t) for t in release_tags if (v := _version(t)) is not None and v < mine]
    return max(older)[1] if older else None


def list_release_tags() -> list[str]:
    out = subprocess.run(
        ["gh", "release", "list", "--limit", "200", "--json", "tagName", "--jq", ".[].tagName"],
        capture_output=True, text=True, check=True, cwd=REPO_ROOT,
    ).stdout
    return [line.strip() for line in out.splitlines() if line.strip()]


def _git(*args: str) -> str:
    return subprocess.run(["git", *args], capture_output=True, text=True, check=True, cwd=REPO_ROOT).stdout


def _ref_exists(ref: str) -> bool:
    return subprocess.run(["git", "rev-parse", "--verify", "--quiet", f"{ref}^{{commit}}"],
                          capture_output=True, cwd=REPO_ROOT).returncode == 0


def ensure_ref(ref: str) -> None:
    """Make `ref` usable, fetching it if it is a release tag this clone lacks. Never falls back to
    HEAD: that silently widens the range to changes that haven't shipped."""
    if _ref_exists(ref):
        return
    if _version(ref):
        subprocess.run(["git", "fetch", "--quiet", "--no-tags", "origin", f"refs/tags/{ref}:refs/tags/{ref}"],
                       capture_output=True, cwd=REPO_ROOT)
        if _ref_exists(ref):
            return
    raise SystemExit(f"::error::{ref} is not a known commit or tag; perks channel not posted.")


def held_files(paths: list[str]) -> list[str]:
    """Held perk entry files from a path list: JSON directly in HELD_DIR, minus batch.json, sorted."""
    keep = []
    for p in paths:
        p = p.strip()
        if os.path.dirname(p) == HELD_DIR and p.endswith(".json") and os.path.basename(p) not in SKIP_FILES:
            keep.append(p)
    return sorted(set(keep))


def added_between(since: str, until: str) -> list[str]:
    out = _git("diff", "--name-only", "--diff-filter=A", f"{since}..{until}", "--", HELD_DIR)
    return held_files(out.splitlines())


def all_held() -> list[str]:
    folder = os.path.join(REPO_ROOT, HELD_DIR)
    if not os.path.isdir(folder):  # launched: held.py launch moved the backlog into unreleased/
        return []
    return held_files([f"{HELD_DIR}/{name}" for name in os.listdir(folder)])


def load_entry(path: str, ref: str | None = None) -> dict | None:
    """The entry at commit `ref`, or the working tree's when `ref` is None."""
    try:
        if ref:
            entry = json.loads(_git("show", f"{ref}:{path}"))
        else:
            with open(os.path.join(REPO_ROOT, path), encoding="utf-8") as f:
                entry = json.load(f)
    except (OSError, ValueError, subprocess.CalledProcessError) as err:
        print(f"::warning::couldn't read {path} ({err}); left out of the perks post.")
        return None
    if not isinstance(entry, dict) or not str(entry.get("title") or "").strip():
        print(f"::warning::{path} has no title; left out of the perks post.")
        return None
    return entry


def _truncate(text: str, limit: int) -> str:
    return text if len(text) <= limit else text[: limit - 1].rstrip() + "…"


def entry_block(entry: dict) -> str:
    lines = [f"**{entry['title'].strip()}**"]
    summary = str(entry.get("summary") or "").strip()
    if summary:
        lines.append(summary)
    for h in entry.get("highlights") or []:
        if str(h).strip():
            lines.append(f"- {str(h).strip()}")
    return _truncate("\n".join(lines), CONTENT_LIMIT - 200)


def build_messages(entries: list[dict], heading: str) -> list[str]:
    """Discord message texts: the heading, then one block per entry, split to fit the 2000 cap.
    A follow-on message repeats the heading with "(continued)"."""
    messages, current = [], f"# {heading}"
    for entry in entries:
        block = entry_block(entry)
        if len(current) + 2 + len(block) > CONTENT_LIMIT:
            messages.append(current)
            current = f"# {heading} (continued)"
        current += "\n\n" + block
    messages.append(current)
    return messages


def payload(content: str) -> dict:
    return {"username": "Dungeon Train", "avatar_url": LOGO_URL, "content": content,
            "allowed_mentions": {"parse": []}}


def post(webhook: str, content: str) -> None:
    req = urllib.request.Request(
        webhook, data=json.dumps(payload(content)).encode("utf-8"),
        headers={"Content-Type": "application/json", "User-Agent": USER_AGENT}, method="POST",
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        resp.read()


def pick_files(args) -> tuple[list[str], str, str | None]:
    """(held files to post, message heading, commit to read them at; None = working tree)."""
    if args.all:
        return all_held(), "Perks changelog so far", None
    if not args.tag:
        raise SystemExit("--tag is required (or --all).")
    since = args.since or previous_tag(args.tag, list_release_tags())
    if not since:
        print(f"No release before {args.tag}; nothing to compare against. Use --since or --all.")
        return [], "", None
    until = args.until or args.tag
    ensure_ref(since)
    ensure_ref(until)
    print(f"Held perk entries added {since}..{until}:")
    return added_between(since, until), f"Perks in {args.tag}", until


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--tag", help="The release being shipped, e.g. v0.2095.0")
    ap.add_argument("--since", help="Compare against this tag instead of the previous release")
    ap.add_argument("--until", help="The commit the release was built from (default: the release's tag)")
    ap.add_argument("--all", action="store_true", help="Post the whole held perks backlog")
    args = ap.parse_args()

    dry = os.environ.get("DRY_RUN") == "1"
    webhook = os.environ.get("DISCORD_PERKS_WEBHOOK_URL", "").strip()
    if not webhook and not dry:
        print("::warning::DISCORD_PERKS_WEBHOOK_URL is not set; perks channel not posted.")
        return 0

    files, heading, ref = pick_files(args)
    entries = sorted((e for e in (load_entry(p, ref) for p in files) if e),
                     key=lambda e: (str(e.get("date") or ""), str(e.get("id") or "")))
    for p in files:
        print(f"  {p}")
    if not entries:
        print("No new perk notes in this release; nothing posted.")
        return 0

    messages = build_messages(entries, heading)
    for i, content in enumerate(messages, 1):
        if dry:
            print(f"--- message {i}/{len(messages)} ({len(content)} chars) ---\n{content}")
            continue
        try:
            post(webhook, content)
        except (urllib.error.URLError, OSError) as err:  # never echo the webhook URL
            print(f"::error::perks channel post {i}/{len(messages)} failed: {err}")
            return 1
    if not dry:
        print(f"Posted {len(entries)} perk note(s) in {len(messages)} message(s).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
