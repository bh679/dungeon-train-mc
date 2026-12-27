#!/usr/bin/env python3
"""Tests for scripts/auto-release/reset-anchor.sh against throwaway git repos.

Each test builds a temp bare "origin" holding a tiny repo with a state.json, then runs
reset-anchor.sh in a fresh clone of it, exactly as the CI runner does. A pre-push hook plays
the part of another commit landing on main mid-push. Nothing here touches the real repository.
"""
import json
import os
import stat
import subprocess
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "reset-anchor.sh")
STATE = ".github/auto-release/state.json"
OLD_STATE = {
    "schedule_anchor": "2026-12-23T16:36:06Z",
    "last_auto_release_at": "2026-12-23T17:00:00Z",
    "last_anchor_source": "real_release_v0.1.0",
    "cascade_stopped": True,
}
NEW_STATE = {
    "schedule_anchor": "2026-12-23T18:14:40Z",
    "last_auto_release_at": None,
    "last_anchor_source": "real_release_v0.2.0",
    "cascade_stopped": False,
}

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


def make_origin() -> tuple[str, str]:
    """A bare origin with one base commit on main, and a dev clone that other commits come from."""
    root = tempfile.mkdtemp(prefix="reset-anchor-test-")
    origin = os.path.join(root, "origin.git")
    dev = os.path.join(root, "dev")
    git(root, "init", "-q", "--bare", "-b", "main", origin)
    git(root, "clone", "-q", origin, dev)
    git(dev, "checkout", "-q", "-B", "main")
    write(os.path.join(dev, STATE), json.dumps(OLD_STATE, indent=2) + "\n")
    write(os.path.join(dev, "gradle.properties"), "mod_version=0.2.0\n")
    git(dev, "add", "-A")
    git(dev, "commit", "-qm", "base")
    git(dev, "push", "-q", "origin", "main")
    return root, dev


def racing_hook(root: str, dev: str, times: int) -> str:
    """A pre-push hook that lands a version-bump commit on main during the first `times` pushes."""
    return f"""#!/bin/sh
n=$(cat "{root}/raced" 2>/dev/null || echo 0)
if [ "$n" -lt {times} ]; then
  n=$((n + 1))
  echo "$n" > "{root}/raced"
  cd "{dev}" && unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE \\
    && echo "mod_version=0.2.$n" > gradle.properties \\
    && git commit -qam "bump $n" && git push -q origin main
fi
exit 0
"""


def run_reset(root: str, name: str, hook: str | None = None,
              attempts: int = 5) -> subprocess.CompletedProcess:
    runner = os.path.join(root, name)
    git(root, "clone", "-q", os.path.join(root, "origin.git"), runner)
    if hook:
        hook_path = os.path.join(runner, ".git", "hooks", "pre-push")
        write(hook_path, hook)
        os.chmod(hook_path, os.stat(hook_path).st_mode | stat.S_IEXEC)
    env = {**GIT_ENV, "ANCHOR": "2026-12-23T18:14:40Z", "TAG": "v0.2.0",
           "RESET_ATTEMPTS": str(attempts), "RESET_BACKOFF_BASE": "0"}
    return subprocess.run(["bash", SCRIPT], cwd=runner, env=env,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def origin_state(root: str, name: str = "check") -> tuple[dict, list[str]]:
    clone = os.path.join(root, name)
    git(root, "clone", "-q", os.path.join(root, "origin.git"), clone)
    with open(os.path.join(clone, STATE)) as f:
        state = json.load(f)
    return state, git(clone, "log", "--format=%s").splitlines()


def test_clean_push_writes_the_new_anchor() -> None:
    root, _dev = make_origin()
    result = run_reset(root, "run")
    assert result.returncode == 0, result.stdout
    state, log = origin_state(root)
    assert state == NEW_STATE
    assert log == ["chore(auto): reset cascade anchor after v0.2.0 [skip ci]", "base"]


def test_rejected_push_starts_over_and_keeps_the_other_commits() -> None:
    root, dev = make_origin()
    result = run_reset(root, "run", hook=racing_hook(root, dev, times=2))
    assert result.returncode == 0, result.stdout
    assert "Push rejected (attempt 1)" in result.stdout, result.stdout
    assert "Push rejected (attempt 2)" in result.stdout, result.stdout
    assert "on attempt 3" in result.stdout, result.stdout
    state, log = origin_state(root)
    assert state == NEW_STATE
    assert log == ["chore(auto): reset cascade anchor after v0.2.0 [skip ci]",
                   "bump 2", "bump 1", "base"]


def test_already_anchored_commits_nothing() -> None:
    root, _dev = make_origin()
    assert run_reset(root, "first").returncode == 0
    result = run_reset(root, "second")
    assert result.returncode == 0, result.stdout
    assert "nothing to commit" in result.stdout, result.stdout
    _state, log = origin_state(root)
    assert len(log) == 2, log


def test_gives_up_loudly_after_the_last_attempt() -> None:
    root, dev = make_origin()
    result = run_reset(root, "run", hook=racing_hook(root, dev, times=99), attempts=3)
    assert result.returncode == 1, result.stdout
    assert "::error::Could not push the cascade anchor after 3 attempts" in result.stdout, result.stdout
    state, log = origin_state(root)
    assert state == OLD_STATE
    assert log == ["bump 3", "bump 2", "bump 1", "base"]


def test_missing_tag_fails_before_touching_anything() -> None:
    root, _dev = make_origin()
    runner = os.path.join(root, "run")
    git(root, "clone", "-q", os.path.join(root, "origin.git"), runner)
    env = {**GIT_ENV, "ANCHOR": "2026-12-23T18:14:40Z"}
    env.pop("TAG", None)
    result = subprocess.run(["bash", SCRIPT], cwd=runner, env=env,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    assert result.returncode != 0, result.stdout
    state, log = origin_state(root)
    assert state == OLD_STATE and log == ["base"]


if __name__ == "__main__":
    for test_name, fn in list(globals().items()):
        if test_name.startswith("test_") and callable(fn):
            fn()
            print(f"ok {test_name}")
