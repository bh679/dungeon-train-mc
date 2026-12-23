#!/usr/bin/env python3
"""Count the changelog for loading story 14 ("The Change Log").

Writes {"changes", "months", "per_day"} from every entry, released and unreleased. Run by the
generateChangelogStats Gradle task (gradle/changelog-stats.gradle), so each jar carries the numbers
of its own build. Fails, and so fails the build, when there is nothing to count.

Usage: changelog-stats.py --out <file>
"""
from __future__ import annotations

import argparse
import json
import sys
from datetime import date
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from changelog_io import load_changelog  # noqa: E402

DAYS_PER_MONTH = 365.25 / 12


def stats(entries: list[dict]) -> dict[str, int]:
    """The totals from the first entry's date to the newest one's, both days included."""
    if not entries:
        raise ValueError("the changelog has no entries to count")
    dates = [date.fromisoformat(e["date"][:10]) for e in entries]
    days = (max(dates) - min(dates)).days + 1
    return {
        "changes": len(entries),
        "months": max(1, round(days / DAYS_PER_MONTH)),
        "per_day": max(1, round(len(entries) / days)),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    result = stats(load_changelog()["entries"])
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(result) + "\n", encoding="utf-8")
    print(f"changelog-stats: {result}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
