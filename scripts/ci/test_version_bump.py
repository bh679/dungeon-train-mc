#!/usr/bin/env python3
"""Tests for scripts/ci/version-bump.sh against throwaway git repos.

Each test builds a temp bare "origin" holding a tiny repo (gradle.properties, stub refresh
scripts, the real restamp-merged.py), then runs version-bump.sh in a fresh clone of it,
exactly as the CI runner does. Nothing here touches the real repository.
"""
import json
import os
import shutil
import stat
import subprocess
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(os.path.dirname(HERE))
SCRIPT = os.path.join(HERE, "version-bump.sh")
RELEASE_NOTES = os.path.join(REPO_ROOT, "scripts", "release-notes")
UNRELEASED = ".github/release-notes/unreleased"

GIT_ENV = {
    **os.environ,
    "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t",
    "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t",
}


def git(cwd: str, *args: str) -> str:
    return subprocess.run(["git", *args], cwd=cwd, check=True, env=GIT_ENV,
                          stdout=subprocess.PIPE, text=True).stdout.strip()


def write(path: str, text: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write(text)


def make_origin(version: str = "0.100.0") -> tuple[str, str]:
    """A bare origin with one base commit on main, and a dev clone to merge from."""
    root = tempfile.mkdtemp(prefix="version-bump-test-")
    origin = os.path.join(root, "origin.git")
    dev = os.path.join(root, "dev")
    git(root, "init", "-q", "--bare", "-b", "main", origin)
    git(root, "clone", "-q", origin, dev)
    git(dev, "checkout", "-q", "-B", "main")
    os.makedirs(os.path.join(dev, "scripts/release-notes"))
    for name in ("restamp-merged.py", "changelog_io.py"):
        shutil.copy(os.path.join(RELEASE_NOTES, name), os.path.join(dev, "scripts/release-notes", name))
    write(os.path.join(dev, "scripts/version-history/collect.py"), "pass\n")
    write(os.path.join(dev, "scripts/localization/stamp-provenance.py"), "pass\n")
    write(os.path.join(dev, "docs/version-history/index.json"), "{}\n")
    write(os.path.join(dev, "gradle.properties"), f"mod_version={version}\nother=1\n")
    git(dev, "add", "-A")
    git(dev, "commit", "-qm", "base")
    git(dev, "push", "-q", "origin", "main")
    return root, dev


def merge(dev: str, entry_id: str, guessed: str) -> str:
    """Push a 'squash merge' adding one changelog entry stamped with its branch's guess."""
    entry = {"id": entry_id, "version": guessed, "released": False}
    write(os.path.join(dev, UNRELEASED, f"{entry_id}.json"), json.dumps(entry) + "\n")
    git(dev, "add", "-A")
    git(dev, "commit", "-qm", f"merge {entry_id}")
    git(dev, "push", "-q", "origin", "main")
    return git(dev, "rev-parse", "HEAD")


def run_bump(root: str, sha: str, name: str, bumps: int = 1, held: int = 0,
             hook: str | None = None) -> subprocess.CompletedProcess:
    runner = os.path.join(root, name)
    git(root, "clone", "-q", os.path.join(root, "origin.git"), runner)
    if hook:
        hook_path = os.path.join(runner, ".git", "hooks", "pre-push")
        write(hook_path, hook)
        os.chmod(hook_path, os.stat(hook_path).st_mode | stat.S_IEXEC)
    env = {**GIT_ENV, "SHA": sha, "BUMPS": str(bumps), "HELD": str(held), "RETRY_SLEEP": "0"}
    return subprocess.run(["bash", SCRIPT], cwd=runner, env=env,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def origin_state(root: str, name: str = "check") -> tuple[str, dict, list[str]]:
    clone = os.path.join(root, name)
    git(root, "clone", "-q", os.path.join(root, "origin.git"), clone)
    with open(os.path.join(clone, "gradle.properties")) as f:
        version = next(line.split("=", 1)[1].strip() for line in f if line.startswith("mod_version="))
    versions = {}
    folder = os.path.join(clone, UNRELEASED)
    for name_ in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
        with open(os.path.join(folder, name_)) as f:
            versions[name_[:-5]] = json.load(f)["version"]
    log = git(clone, "log", "--format=%s").splitlines()
    return version, versions, log


def test_two_quick_merges_each_get_their_own_number() -> None:
    root, dev = make_origin("0.100.0")
    sha_a = merge(dev, "a", "0.101.0")
    sha_b = merge(dev, "b", "0.101.0")  # cut from the same main, so the same guess
    for sha, name in ((sha_a, "run-a"), (sha_b, "run-b")):
        result = run_bump(root, sha, name)
        assert result.returncode == 0, result.stdout
    version, entries, log = origin_state(root)
    assert version == "0.102.0"
    assert entries == {"a": "0.101.0", "b": "0.102.0"}
    assert log[0].startswith("chore(version): bump to 0.102.0 (MINOR — Gate 3 merge)")
    assert log[1].startswith("chore(version): bump to 0.101.0 (MINOR — Gate 3 merge)")


def test_rejected_push_resyncs_and_retries() -> None:
    root, dev = make_origin("0.100.0")
    sha_a = merge(dev, "a", "0.101.0")
    sha_b = merge(dev, "b", "0.101.0")
    # Run A pushes its bump from inside run B's first push attempt, so B's push is rejected
    # exactly as on CI ("fetch first") and B must re-sync onto A's bump.
    sidecar = os.path.join(root, "sidecar")
    hook = f"""#!/bin/sh
if [ ! -e "{root}/raced" ]; then
  touch "{root}/raced"
  unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE
  SHA={sha_a} BUMPS=1 HELD=0 RETRY_SLEEP=0 sh -c 'git clone -q "{root}/origin.git" "{sidecar}" && cd "{sidecar}" && bash "{SCRIPT}"' >/dev/null 2>&1
fi
exit 0
"""
    result = run_bump(root, sha_b, "run-b", hook=hook)
    assert result.returncode == 0, result.stdout
    assert "push rejected (attempt 1)" in result.stdout, result.stdout
    version, entries, _log = origin_state(root)
    assert version == "0.102.0"
    assert entries == {"a": "0.101.0", "b": "0.102.0"}


def test_held_launch_bumps_once_per_owed_bump() -> None:
    root, dev = make_origin("0.100.0")
    sha = merge(dev, "perk", "0.101.0")
    result = run_bump(root, sha, "run", bumps=3, held=3)
    assert result.returncode == 0, result.stdout
    version, entries, log = origin_state(root)
    assert version == "0.103.0"
    assert entries == {"perk": "0.103.0"}
    assert [line.split(" (")[0] for line in log[:3]] == [
        "chore(version): bump to 0.103.0",
        "chore(version): bump to 0.102.0",
        "chore(version): bump to 0.101.0",
    ]
    assert "held batch launch 3/3" in log[0]


def test_merge_without_entries_still_bumps() -> None:
    root, dev = make_origin("0.100.0")
    write(os.path.join(dev, "README"), "x\n")
    git(dev, "add", "-A")
    git(dev, "commit", "-qm", "docs")
    git(dev, "push", "-q", "origin", "main")
    result = run_bump(root, git(dev, "rev-parse", "HEAD"), "run")
    assert result.returncode == 0, result.stdout
    version, entries, _log = origin_state(root)
    assert version == "0.101.0"
    assert entries == {}


if __name__ == "__main__":
    for test_name, fn in list(globals().items()):
        if test_name.startswith("test_") and callable(fn):
            fn()
            print(f"ok {test_name}")
