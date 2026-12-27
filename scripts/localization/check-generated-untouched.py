#!/usr/bin/env python3
"""Fail a PR that edits the generated translation counts.

``translation_contributors.json``, the ``localization_provenance/<locale>.json`` manifests and the
count fields of ``localization_credits/<locale>.json`` are derived from the provenance sidecars.
Every PR that added a lang key used to rewrite the same numbers in ~21 files, so any two such PRs
conflicted and each conflict re-ran a ~15 min CI (8 of 11 re-runs on 40 PRs, Dec 2026). They are
now generated: build.gradle's generateTranslationCounts writes the jar's copies, and
version-bump.yml refreshes main's committed copy after each merge (the relay reads that copy).
So a branch leaves them as main has them. The hand-edited fields of a credit file (name, locale,
human_reviewed) stay editable.

Compares HEAD with its merge-base against ``--base`` (a PR that merged main in is judged on its
own changes only).

Usage:
  python3 scripts/localization/check-generated-untouched.py --base origin/main
"""
import argparse
import json
import subprocess
import sys

import provenance_io

ASSETS = "src/main/resources/assets/dungeontrain"
CONTRIBUTORS = f"{ASSETS}/translation_contributors.json"
MANIFEST_DIR = f"{ASSETS}/localization_provenance/"
CREDITS_DIR = f"{ASSETS}/localization_credits/"
FIX = "git checkout {base} -- {paths}"


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def show(rev: str, path: str) -> dict | None:
    """The JSON at ``rev:path``, or None when the file is absent there or not a JSON object."""
    proc = subprocess.run(["git", "show", f"{rev}:{path}"], capture_output=True, text=True)
    if proc.returncode != 0:
        return None
    try:
        data = json.loads(proc.stdout)
    except json.JSONDecodeError:
        return None
    return data if isinstance(data, dict) else None


def count_fields(credit: dict | None) -> dict:
    return {f: credit.get(f) for f in provenance_io.CREDIT_COUNT_FIELDS} if credit else {}


def offending(changed: list[str], merge_base: str) -> list[str]:
    """The changed paths that edit generated content."""
    bad: list[str] = []
    for path in changed:
        if path == CONTRIBUTORS or (path.startswith(MANIFEST_DIR) and path.endswith(".json")):
            bad.append(path)
        elif path.startswith(CREDITS_DIR) and path.endswith(".json"):
            before = show(merge_base, path)
            after = show("HEAD", path)
            # A new credit file may carry counts (they are overwritten by the build anyway),
            # so only an existing file whose counts moved is an edit to generated content.
            if before is not None and after is not None \
                    and count_fields(before) != count_fields(after):
                bad.append(path)
    return bad


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--base", required=True, help="the PR's target, e.g. origin/main")
    args = parser.parse_args(argv)
    try:
        merge_base = git("merge-base", args.base, "HEAD").strip()
        changed = git("diff", "--name-only", f"{merge_base}...HEAD").split()
    except subprocess.CalledProcessError as exc:
        print(f"ERROR: git failed: {exc.stderr.strip()}", file=sys.stderr)
        return 2
    bad = offending(changed, merge_base)
    if not bad:
        print("OK: no generated translation counts edited.")
        return 0
    print("This PR edits generated translation counts. The build and version-bump.yml make them; "
          "a branch editing them conflicts with every other PR that adds a lang key.",
          file=sys.stderr)
    for path in bad:
        print(f"  - {path}", file=sys.stderr)
    print("fix: " + FIX.format(base=args.base, paths=" ".join(bad)), file=sys.stderr)
    print("(a new credit file's hand-edited fields are fine; keep its counts as main has them)",
          file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
