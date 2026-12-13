#!/usr/bin/env python3
"""Stamp the changelog entries a merge added with the version main actually got.

append-entry.py guesses an entry's `version` on the feature branch, from the
mod_version it saw there. When other PRs merge first, that guess is a number
another entry already has. version-bump.yml runs this after it bumps main, so
the entries a merge added carry the bump that merge really received.

Usage:
  restamp-merged.py --sha <merge sha> --version X.Y.Z

Only unreleased/<id>.json files that <sha> ADDED are touched; a file already
moved into changelog.json by a release (or since deleted) is skipped. Prints the
paths it rewrote, one per line.
"""
from __future__ import annotations

import argparse
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import changelog_io  # noqa: E402

UNRELEASED_GLOB = ".github/release-notes/unreleased/*.json"


def added_entry_files(sha: str, cwd: str | None = None) -> list[str]:
    """Paths of unreleased entry files the commit `sha` added, relative to the repo root."""
    out = subprocess.run(
        # --no-renames: a held launch MOVES entries from held/ into unreleased/; seen as a
        # rename, the move would not count as an add.
        ["git", "diff", "--no-renames", "--name-only", "--diff-filter=A", f"{sha}^", sha, "--", UNRELEASED_GLOB],
        cwd=cwd,
        check=True,
        stdout=subprocess.PIPE,
        text=True,
    ).stdout
    return [line for line in out.splitlines() if line.strip()]


def restamp(paths: list[str], version: str) -> list[str]:
    """Set `version` on each existing, unreleased entry file. Returns the paths changed."""
    if changelog_io.parse_semver(version) is None:
        raise ValueError(f"version '{version}' is not a strict X.Y.Z version")
    changed: list[str] = []
    for path in paths:
        if not os.path.isfile(path):
            continue
        entry = changelog_io.read_json(path)
        if not isinstance(entry, dict) or entry.get("released", False):
            continue
        if entry.get("version") == version:
            continue
        changelog_io.write_json(path, {**entry, "version": version})
        changed.append(path)
    return changed


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--sha", required=True, help="The merge commit whose added entries to stamp.")
    parser.add_argument("--version", required=True, help="The version main got for that merge.")
    args = parser.parse_args()
    try:
        changed = restamp(added_entry_files(args.sha), args.version)
    except (ValueError, subprocess.CalledProcessError) as exc:
        print(f"::error::restamp-merged: {exc}", file=sys.stderr)
        return 1
    for path in changed:
        print(path)
    return 0


if __name__ == "__main__":
    sys.exit(main())
