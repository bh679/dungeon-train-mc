#!/usr/bin/env python3
"""Tests for sync-approved-mods-catalog.sh: dry runs over a made-up jar and a made-up relay checkout.

The jar is always given by a path relative to the working directory, the way release.yml gives it
(build/libs/<jar>). On v0.2515.0 the script opened the jar again after moving into the relay
checkout, where that path leads nowhere, and stopped without a word.

Runnable directly or by pytest. Needs bash, git, node and unzip. Nothing is pushed.
"""
import json
import os
import subprocess
import tempfile
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "sync-approved-mods-catalog.sh")

APPROVED = "assets/dungeontrain/cheat/approved_mods.json"
OPTIONS = "assets/dungeontrain/options_catalog.json"
OWN = "assets/dungeontrain/own_projects.json"
JAR_FILES = {
    APPROVED: {"groups": {"modpack": {"ids": ["alpha"]}}},
    OPTIONS: {"mods": [{"tabs": ["Game"]}]},
    OWN: {"curseforge": {"mods": [{"id": "1", "slug": "alpha"}]}},
}
RELAY_PATHS = {
    APPROVED: "web/js/approved-mods-catalog.json",
    OPTIONS: "web/js/options-catalog.json",
    OWN: "public/dungeontrain/live/own-projects.json",
}


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


class SyncApprovedModsCatalogTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = tmp.name
        self.relay = os.path.join(self.root, "relay")

    def git(self, *args):
        return subprocess.run(
            ["git", "-c", "user.name=test", "-c", "user.email=test@example.invalid",
             "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null", *args],
            cwd=self.relay, check=True, capture_output=True, text=True).stdout

    def make_jar(self, files):
        os.makedirs(os.path.join(self.root, "build/libs"))
        with zipfile.ZipFile(os.path.join(self.root, "build/libs/dt.jar"), "w") as z:
            for name, content in files.items():
                z.writestr(name, content if isinstance(content, str) else json.dumps(content))

    def make_relay(self, files):
        for entry, rel in RELAY_PATHS.items():
            if entry in files:
                write(os.path.join(self.relay, rel), json.dumps(files[entry]))
        write(os.path.join(self.relay, "web/js/approved-mod-projects.json"), "{}")
        write(os.path.join(self.relay, "scripts/sync-mod-projects.js"), "// the real one writes the projects file\n")
        write(os.path.join(self.relay, "package.json"), json.dumps({"version": "0.1.2"}, indent=2) + "\n")
        self.git("init", "-q", "-b", "main")
        self.git("add", ".")
        self.git("commit", "-q", "-m", "relay")

    def run_script(self):
        env = {k: v for k, v in os.environ.items() if k != "RELAY_REPO_TOKEN"}
        r = subprocess.run(["bash", SCRIPT, "build/libs/dt.jar", "--dry-run"], cwd=self.root,
                           env={**env, "RELAY_CHECKOUT": self.relay, "RELEASE_TAG": "v9.9.9"},
                           capture_output=True, text=True)
        return r.returncode, r.stdout + r.stderr

    def test_matching_relay_opens_nothing(self):
        self.make_jar(JAR_FILES)
        self.make_relay(JAR_FILES)
        code, out = self.run_script()
        self.assertEqual(code, 0, out)
        self.assertIn("already matches v9.9.9", out)

    def test_every_changed_list_is_carried_over(self):
        self.make_jar(JAR_FILES)
        self.make_relay({APPROVED: {"groups": {"modpack": {"ids": ["old"]}}}, OPTIONS: {}, OWN: {}})
        code, out = self.run_script()
        self.assertEqual(code, 0, out)
        self.assertIn("ids added: alpha", out)
        self.assertIn("ids removed: old", out)
        self.assertIn("[dry-run] would force-push", out)
        for entry, rel in RELAY_PATHS.items():
            self.assertEqual(json.loads(self.git("show", "HEAD:" + rel)), JAR_FILES[entry], rel)
        self.assertEqual(json.loads(self.git("show", "HEAD:package.json"))["version"], "0.1.3")

    def test_relay_from_before_options_still_gets_the_approved_mods(self):
        self.make_jar(JAR_FILES)
        self.make_relay({APPROVED: JAR_FILES[APPROVED]})
        code, out = self.run_script()
        self.assertEqual(code, 0, out)
        self.assertIn("already matches", out)

    def test_a_list_missing_from_the_jar_is_named(self):
        for entry in JAR_FILES:
            with self.subTest(entry):
                self.setUp()
                self.make_jar({k: v for k, v in JAR_FILES.items() if k != entry})
                self.make_relay(JAR_FILES)
                code, out = self.run_script()
                self.assertNotEqual(code, 0)
                self.assertIn("::error::" + entry, out)
                self.assertEqual(self.git("status", "--porcelain"), "")

    def test_an_own_projects_list_that_is_not_one_is_named(self):
        self.make_jar({**JAR_FILES, OWN: "not json"})
        self.make_relay(JAR_FILES)
        code, out = self.run_script()
        self.assertNotEqual(code, 0)
        self.assertIn("::error::" + OWN, out)


if __name__ == "__main__":
    unittest.main()
