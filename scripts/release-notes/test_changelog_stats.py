#!/usr/bin/env python3
"""Tests for changelog-stats.py. Run: python3 scripts/release-notes/test_changelog_stats.py"""
import importlib.util
import unittest
from pathlib import Path

_spec = importlib.util.spec_from_file_location(
    "changelog_stats", Path(__file__).resolve().parent / "changelog-stats.py")
changelog_stats = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(changelog_stats)


def entries(*dates):
    return [{"date": d} for d in dates]


class StatsTest(unittest.TestCase):
    def test_counts_months_and_daily_average(self):
        got = changelog_stats.stats(entries("2026-01-01", *["2026-02-10"] * 588, "2026-03-01"))
        self.assertEqual(got, {"changes": 590, "months": 2, "per_day": 10})

    def test_order_does_not_matter(self):
        self.assertEqual(changelog_stats.stats(entries("2026-03-01", "2026-01-01")),
                         changelog_stats.stats(entries("2026-01-01", "2026-03-01")))

    def test_never_says_zero(self):
        self.assertEqual(changelog_stats.stats(entries("2026-01-01")),
                         {"changes": 1, "months": 1, "per_day": 1})
        self.assertEqual(changelog_stats.stats(entries("2026-01-01", "2026-12-31"))["per_day"], 1)

    def test_empty_changelog_fails(self):
        with self.assertRaises(ValueError):
            changelog_stats.stats([])


if __name__ == "__main__":
    unittest.main()
