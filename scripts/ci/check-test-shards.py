#!/usr/bin/env python3
"""Fail unless the test shards together ran every test class exactly once.

The suite is split over several machines (gradle/test-shards.gradle). This compares the result files
they produced with the test sources, so a class that no machine ran, or that two ran, turns the run red.

    python3 scripts/ci/check-test-shards.py <results dir> --shards 4

<results dir> holds one folder of JUnit XML files per shard and attempt, named as tests.yml uploads them:
test-results-<shard>-attempt-<attempt>. A shard that was rerun has several; only its newest counts, also
when that one is the worse. Stdlib only.
Exit 0 = every class ran once, 1 = not, 2 = bad input.
"""
from __future__ import annotations

import argparse
import re
import sys
from collections import Counter
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
TEST_ROOT = "src/test/java"
TEST_METHOD = re.compile(r"^\s*@(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b", re.MULTILINE)
RESULT_PREFIX = "TEST-"
RESULTS_FOLDER = re.compile(r"test-results-(\d+)-attempt-(\d+)")


def expected_classes(test_root: Path) -> set[str]:
    """Every source file with a test method in it, as a class name."""
    return {
        ".".join(path.relative_to(test_root).with_suffix("").parts)
        for path in test_root.rglob("*.java")
        if TEST_METHOD.search(path.read_text(encoding="utf-8"))
    }


def ran_in(shard: Path) -> set[str]:
    """Top-level classes a shard has results for; a nested class counts as the one it sits in."""
    return {path.stem[len(RESULT_PREFIX):].split("$")[0] for path in shard.rglob(f"{RESULT_PREFIX}*.xml")}


def newest_attempts(results: Path) -> dict[str, Path]:
    """Each shard's folder from its newest attempt. Raises ValueError on a folder whose name says neither."""
    newest: dict[str, tuple[int, Path]] = {}
    for folder in sorted(path for path in results.iterdir() if path.is_dir()):
        named = RESULTS_FOLDER.fullmatch(folder.name)
        if not named:
            raise ValueError(f"not a results folder name: {folder.name}")
        shard, attempt = f"shard {named[1]}", int(named[2])
        if shard not in newest or attempt > newest[shard][0]:
            newest = {**newest, shard: (attempt, folder)}
    return {shard: folder for shard, (_, folder) in newest.items()}


def problems(expected: set[str], shards: dict[str, set[str]], shard_count: int) -> list[str]:
    found = [f"expected results from {shard_count} shards, got {len(shards)}: {', '.join(sorted(shards)) or 'none'}"] \
        if len(shards) != shard_count else []
    found += [f"{name}: no test results at all" for name, classes in sorted(shards.items()) if not classes]
    times_run = Counter(name for classes in shards.values() for name in classes)
    found += [f"{name}: never ran" for name in sorted(expected - set(times_run))]
    found += [f"{name}: ran on {count} shards" for name, count in sorted(times_run.items()) if count > 1]
    found += [f"{name}: ran, but no test source declares it" for name in sorted(set(times_run) - expected)]
    return found


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("results", type=Path)
    ap.add_argument("--shards", type=int, required=True)
    ap.add_argument("--repo", type=Path, default=REPO)
    args = ap.parse_args()
    if not args.results.is_dir():
        sys.stderr.write(f"error: no such folder: {args.results}\n")
        return 2
    expected = expected_classes(args.repo / TEST_ROOT)
    if not expected:
        sys.stderr.write(f"error: no test classes found under {args.repo / TEST_ROOT}\n")
        return 2
    try:
        folders = newest_attempts(args.results)
    except ValueError as e:
        sys.stderr.write(f"error: {e}\n")
        return 2
    shards = {shard: ran_in(folder) for shard, folder in folders.items()}
    found = problems(expected, shards, args.shards)
    if found:
        print("FAIL: the test shards did not run every class exactly once\n")
        print("\n".join(f"  {line}" for line in found))
        return 1
    print(f"ok: {len(expected)} test classes each ran once over {args.shards} shards")
    return 0


if __name__ == "__main__":
    sys.exit(main())
