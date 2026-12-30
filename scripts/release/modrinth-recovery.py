#!/usr/bin/env python3
"""Lookups the re-upload workflows need: reupload-modrinth.yml uses both, reupload-curseforge.yml `deps`.

  check  Is this release really missing from Modrinth, and still the newest? Exit 0 only if so.
         Refuses when the version is there (a second upload would duplicate it), when a newer one is
         (the late upload would become the listing's most recent file, so launchers would offer the
         older build), and when Modrinth can't answer: an outage is what causes these recoveries,
         and "can't tell" is not "missing".
  deps   Print one platform's dependency list from a release.yml, one `slug(type)` per line. The
         workflows pass the TAG's release.yml, so there is no second copy to drift.

Usage:
  python3 scripts/release/modrinth-recovery.py check --tag v0.2420.0 [--project dungeon-train]
  python3 scripts/release/modrinth-recovery.py deps --release-yml .github/workflows/release.yml \\
      [--platform modrinth|curseforge]

Env: MODRINTH_TOKEN (optional; lets `check` see versions that aren't public).
Stdlib only.
"""
import argparse
import importlib.util
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
API = "https://api.modrinth.com/v2"
USER_AGENT = "modrinth-recovery/1.0"
DEFAULT_PROJECT = "dungeon-train"
# The release.yml mc-publish input that holds each platform's list.
DEPENDENCY_KEYS = {"modrinth": "dependencies", "curseforge": "curseforge-dependencies"}
ATTEMPTS = 4
RETRY_DELAY_SECONDS = 15
VERSION_RE = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")


class RecoveryError(Exception):
    """A reason not to upload, worded for the workflow log."""


def parse_version(text: str) -> tuple[int, ...] | None:
    m = VERSION_RE.match(text or "")
    return tuple(int(p) for p in m.groups()) if m else None


def check_missing(tag: str, versions: list[dict]) -> str:
    """Describe why `tag` may be uploaded, or raise RecoveryError. `versions` is Modrinth's list."""
    mine = parse_version(tag)
    if mine is None:
        raise RecoveryError(f"'{tag}' is not a vMAJOR.MINOR.PATCH tag.")
    listed = [(n, v) for v in versions if (n := parse_version(v.get("version_number", ""))) is not None]
    if not listed:
        raise RecoveryError("Modrinth listed no versions at all, so it can't be trusted that this one is missing.")
    for number, v in listed:
        if number == mine:
            raise RecoveryError(f"{tag} is already on Modrinth (version id {v.get('id')}). Nothing to recover.")
    newest, entry = max(listed, key=lambda pair: pair[0])
    if newest > mine:
        raise RecoveryError(
            f"Modrinth already has the newer {entry['version_number']}. Uploading {tag} now would make "
            f"the older build the listing's most recent file.")
    return f"{tag} is missing from Modrinth; newest there is {entry['version_number']}."


def fetch_versions(project: str) -> list[dict]:
    """Every version of `project`. Retries 5xx and transport faults; never reads a failure as 'none'."""
    url = f"{API}/project/{urllib.parse.quote(project, safe='')}/version?include_changelog=false"
    headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    token = os.environ.get("MODRINTH_TOKEN", "").strip()
    if token:
        headers["Authorization"] = token
    last = ""
    for attempt in range(1, ATTEMPTS + 1):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as resp:
                data = json.load(resp)
            if not isinstance(data, list):
                raise RecoveryError("Modrinth's version list was not a list.")
            return data
        except urllib.error.HTTPError as err:
            last = f"HTTP {err.code}"
            if err.code < 500 and err.code != 429:
                break
        except (OSError, ValueError) as err:
            last = str(err)
        if attempt < ATTEMPTS:
            print(f"Modrinth version list failed ({last}); retry {attempt + 1}/{ATTEMPTS}.", file=sys.stderr)
            time.sleep(RETRY_DELAY_SECONDS)
    raise RecoveryError(f"Could not read Modrinth's version list ({last}). Try again once Modrinth answers.")


def dependencies(release_yml: str, platform: str) -> list[str]:
    """`slug(type)` lines of release.yml's dependency block for `platform`, comments dropped."""
    spec = importlib.util.spec_from_file_location(
        "check_relations", REPO_ROOT / "scripts" / "modpack" / "check-relations.py")
    relations = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(relations)
    try:
        parsed = relations.parse_relations(relations.extract_block_scalar(release_yml, DEPENDENCY_KEYS[platform]))
    except ValueError as err:
        raise RecoveryError(f"Could not read the {platform} dependencies: {err}") from err
    if not parsed:
        raise RecoveryError(f"release.yml's {platform} dependency list is empty.")
    return [f"{slug}({kind})" for slug, kind in parsed.items()]


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="command", required=True)
    check = sub.add_parser("check", help="refuse unless the tag is missing from Modrinth and would be its newest")
    check.add_argument("--tag", required=True)
    check.add_argument("--project", default=DEFAULT_PROJECT)
    deps = sub.add_parser("deps", help="print a platform's dependency list from a release.yml")
    deps.add_argument("--release-yml", type=Path, required=True)
    deps.add_argument("--platform", choices=sorted(DEPENDENCY_KEYS), default="modrinth")
    args = ap.parse_args(argv)
    try:
        if args.command == "check":
            if parse_version(args.tag) is None:  # before any network call
                raise RecoveryError(f"'{args.tag}' is not a vMAJOR.MINOR.PATCH tag.")
            print(check_missing(args.tag, fetch_versions(args.project)))
        else:
            print("\n".join(dependencies(args.release_yml.read_text(encoding="utf-8"), args.platform)))
    except RecoveryError as err:
        print(f"::error::{err}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
