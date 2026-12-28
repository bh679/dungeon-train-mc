#!/usr/bin/env python3
"""Tests for check-test-shards.py. Run: python3 scripts/ci/test_check_test_shards.py"""
import contextlib
import importlib.util
import io
import tempfile
import unittest
from pathlib import Path
from unittest import mock

_spec = importlib.util.spec_from_file_location("shards", Path(__file__).with_name("check-test-shards.py"))
shards = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(shards)


class ProblemsTest(unittest.TestCase):
    def test_each_class_once_is_fine(self):
        self.assertEqual([], shards.problems({"a.A", "a.B"}, {"1": {"a.A"}, "2": {"a.B"}}, 2))

    def test_class_nobody_ran(self):
        self.assertEqual(["a.B: never ran"], shards.problems({"a.A", "a.B", "a.C"}, {"1": {"a.A"}, "2": {"a.C"}}, 2))

    def test_class_run_twice(self):
        self.assertEqual(["a.A: ran on 2 shards"], shards.problems({"a.A"}, {"1": {"a.A"}, "2": {"a.A"}}, 2))

    def test_missing_and_empty_shards(self):
        found = shards.problems({"a.A"}, {"1": {"a.A"}, "2": set()}, 3)
        self.assertEqual(2, len(found))

    def test_result_without_a_source(self):
        self.assertEqual(1, len(shards.problems({"a.A"}, {"1": {"a.A", "a.Gone"}}, 1)))


class FilesTest(unittest.TestCase):
    def test_reads_sources_and_results(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "src/a").mkdir(parents=True)
            (root / "src/a/ATest.java").write_text("class ATest {\n    @Test\n    void x() {}\n}\n", encoding="utf-8")
            (root / "src/a/Helper.java").write_text("class Helper { /** not an @Test */ }\n", encoding="utf-8")
            (root / "out/s1").mkdir(parents=True)
            (root / "out/s1/TEST-a.ATest$Inner.xml").write_text("", encoding="utf-8")
            self.assertEqual({"a.ATest"}, shards.expected_classes(root / "src"))
            self.assertEqual({"a.ATest"}, shards.ran_in(root / "out/s1"))


class RerunTest(unittest.TestCase):
    """The whole check over a.ATest (shard 1) and b.BTest (shard 2), by the folders the attempts left."""

    CRASHED = ["Gradle-Test-Executor-1"]

    def check(self, folders):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in ("a/ATest", "b/BTest"):
                source = root / f"src/test/java/{name}.java"
                source.parent.mkdir(parents=True)
                source.write_text("class X {\n    @Test\n    void x() {}\n}\n", encoding="utf-8")
            for folder, classes in folders.items():
                (root / "out" / folder).mkdir(parents=True)
                for name in classes:
                    (root / "out" / folder / f"TEST-{name}.xml").write_text("", encoding="utf-8")
            argv = ["check", str(root / "out"), "--shards", "2", "--repo", str(root)]
            with mock.patch("sys.argv", argv), contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                return shards.main()

    def test_crash_then_good_rerun_passes(self):
        # Shard 1 was not rerun, so its results stay at attempt 1.
        self.assertEqual(0, self.check({"test-results-1-attempt-1": ["a.ATest"],
                                        "test-results-2-attempt-1": self.CRASHED, "test-results-2-attempt-2": ["b.BTest"]}))

    def test_good_then_crashed_rerun_fails(self):
        self.assertEqual(1, self.check({"test-results-1-attempt-1": ["a.ATest"],
                                        "test-results-2-attempt-1": ["b.BTest"], "test-results-2-attempt-2": self.CRASHED}))

    def test_crash_without_a_rerun_fails(self):
        self.assertEqual(1, self.check({"test-results-1-attempt-1": ["a.ATest"], "test-results-2-attempt-1": self.CRASHED}))

    def test_attempts_compare_as_numbers(self):
        self.assertEqual(0, self.check({"test-results-1-attempt-1": ["a.ATest"],
                                        "test-results-2-attempt-9": self.CRASHED, "test-results-2-attempt-10": ["b.BTest"]}))

    def test_unreadable_folder_name_is_an_error(self):
        self.assertEqual(2, self.check({"test-results-1-attempt-1": ["a.ATest"], "test-results-2": ["b.BTest"]}))


if __name__ == "__main__":
    unittest.main()
