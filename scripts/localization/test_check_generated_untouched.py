#!/usr/bin/env python3
"""Tests for check-generated-untouched.py, against throwaway git repos.

Run: python3 scripts/localization/test_check_generated_untouched.py   (or via pytest)
"""
import json
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "check-generated-untouched.py")
ASSETS = "src/main/resources/assets/dungeontrain"
CREDIT = f"{ASSETS}/localization_credits/de_de.json"
CONTRIBUTORS = f"{ASSETS}/translation_contributors.json"
MANIFEST = f"{ASSETS}/localization_provenance/de_de.json"
BASE_CREDIT = {"locale": "de_de", "name": "Someone", "human_reviewed": False,
               "total_keys": 10, "ai_authored": 10, "ai_unreviewed": 10, "counted_keys": 9}


def git(repo, *args):
    subprocess.run(["git", "-C", repo, *args], check=True, capture_output=True,
                   env={**os.environ, "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t",
                        "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t"})


def write(repo, path, data):
    full = os.path.join(repo, path)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, "w", encoding="utf-8") as f:
        f.write(json.dumps(data, indent=2) + "\n")


def repo_on_branch():
    """A repo with main holding every generated file, checked out on a fresh branch."""
    repo = tempfile.mkdtemp(prefix="gen-untouched-test-")
    git(repo, "init", "-q", "-b", "main")
    write(repo, CREDIT, BASE_CREDIT)
    write(repo, CONTRIBUTORS, {"contributors": []})
    write(repo, MANIFEST, {"flagged": {}})
    write(repo, "README.json", {})
    git(repo, "add", "-A")
    git(repo, "commit", "-qm", "base")
    git(repo, "checkout", "-qb", "dev/x")
    return repo


def commit(repo, msg="change"):
    git(repo, "add", "-A")
    git(repo, "commit", "-qm", msg)


def run(repo):
    return subprocess.run([sys.executable, SCRIPT, "--base", "main"], cwd=repo,
                          capture_output=True, text=True,
                          env={**os.environ, "PYTHONPATH": HERE})


def test_unrelated_change_passes():
    repo = repo_on_branch()
    write(repo, "README.json", {"x": 1})
    commit(repo)
    proc = run(repo)
    assert proc.returncode == 0, proc.stderr


def test_count_edit_fails_with_fix():
    repo = repo_on_branch()
    write(repo, CREDIT, dict(BASE_CREDIT, total_keys=11))
    commit(repo)
    proc = run(repo)
    assert proc.returncode == 1
    assert CREDIT in proc.stderr
    assert "git checkout main -- " in proc.stderr


def test_hand_field_edit_passes():
    repo = repo_on_branch()
    write(repo, CREDIT, dict(BASE_CREDIT, name="Someone Else", human_reviewed=True))
    commit(repo)
    assert run(repo).returncode == 0


def test_contributors_and_manifest_edits_fail():
    repo = repo_on_branch()
    write(repo, CONTRIBUTORS, {"contributors": [{"name": "x"}]})
    write(repo, MANIFEST, {"flagged": {"a": 1}})
    commit(repo)
    proc = run(repo)
    assert proc.returncode == 1
    assert CONTRIBUTORS in proc.stderr and MANIFEST in proc.stderr


def test_new_credit_file_passes():
    repo = repo_on_branch()
    write(repo, f"{ASSETS}/localization_credits/fr_fr.json",
          {"locale": "fr_fr", "name": "New", "total_keys": 3})
    commit(repo)
    assert run(repo).returncode == 0


def test_main_merged_in_is_not_blamed_on_the_branch():
    """main's own refresh (version-bump.yml) arrives through a merge: not the PR's edit."""
    repo = repo_on_branch()
    write(repo, "README.json", {"branch": 1})
    commit(repo, "branch work")
    git(repo, "checkout", "-q", "main")
    write(repo, CREDIT, dict(BASE_CREDIT, total_keys=12))
    write(repo, CONTRIBUTORS, {"contributors": [{"name": "bump"}]})
    commit(repo, "version-bump refresh")
    git(repo, "checkout", "-q", "dev/x")
    git(repo, "merge", "-q", "--no-edit", "main")
    proc = run(repo)
    assert proc.returncode == 0, proc.stderr


def _main():
    funcs = [v for k, v in sorted(globals().items()) if k.startswith("test_") and callable(v)]
    failures = 0
    for fn in funcs:
        try:
            fn()
            print(f"ok   {fn.__name__}")
        except AssertionError as exc:
            failures += 1
            print(f"FAIL {fn.__name__}: {exc}")
    print(f"\n{len(funcs) - failures}/{len(funcs)} passed")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(_main())
