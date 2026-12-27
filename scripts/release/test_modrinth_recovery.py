#!/usr/bin/env python3
"""Unit tests for modrinth-recovery.py and the workflow that uses it. No network.

Runnable directly or by pytest; build.yml runs it.
"""
import importlib.util
import io
import json
import urllib.error
from pathlib import Path

HERE = Path(__file__).resolve().parent
WORKFLOWS = HERE.parents[1] / ".github" / "workflows"
_spec = importlib.util.spec_from_file_location("modrinth_recovery", HERE / "modrinth-recovery.py")
mr = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(mr)

LISTED = [{"version_number": "v0.2419.0", "id": "aaa"}, {"version_number": "v0.999.0", "id": "bbb"}]


def refused(fn, *args):
    try:
        fn(*args)
    except mr.RecoveryError as err:
        return str(err)
    raise AssertionError("expected a refusal")


def with_responses(responses, fn):
    """Run fn with urlopen answering from `responses` (bytes, or an exception to raise)."""
    queue, real_open, real_sleep = list(responses), mr.urllib.request.urlopen, mr.time.sleep

    def fake(*_, **__):
        item = queue.pop(0)
        if isinstance(item, Exception):
            raise item
        return io.BytesIO(item)

    mr.urllib.request.urlopen, mr.time.sleep = fake, lambda _: None
    try:
        return fn(), len(queue)
    finally:
        mr.urllib.request.urlopen, mr.time.sleep = real_open, real_sleep


def http(code):
    return urllib.error.HTTPError("https://example.invalid", code, "x", None, None)


def test_missing_and_newest_is_allowed():
    assert "missing" in mr.check_missing("v0.2420.0", LISTED)


def test_present_is_refused_with_or_without_the_v():
    assert "already on Modrinth (version id aaa)" in refused(mr.check_missing, "v0.2419.0", LISTED)
    assert "already" in refused(mr.check_missing, "v0.2419.0", [{"version_number": "0.2419.0", "id": "c"}])


def test_newer_present_is_refused_by_number_not_text():
    assert "newer v0.2419.0" in refused(mr.check_missing, "v0.1000.0", LISTED)


def test_bad_tag_and_empty_list_are_refused():
    assert "not a v" in refused(mr.check_missing, "main", LISTED)
    assert "no versions" in refused(mr.check_missing, "v1.0.0", [])


def test_fetch_retries_a_500():
    got, left = with_responses([http(500), json.dumps(LISTED).encode()], lambda: mr.fetch_versions("p"))
    assert got == LISTED and left == 0


def test_fetch_outage_is_an_error_not_missing():
    outage = [http(500)] * mr.ATTEMPTS
    assert "Could not read" in with_responses(outage, lambda: refused(mr.fetch_versions, "p"))[0]


def test_fetch_4xx_is_not_retried():
    message, left = with_responses([http(404), b"[]"], lambda: refused(mr.fetch_versions, "p"))
    assert "HTTP 404" in message and left == 1


def test_dependencies_match_release_yml():
    deps = mr.modrinth_dependencies((WORKFLOWS / "release.yml").read_text(encoding="utf-8"))
    assert "sable(required)" in deps
    assert "moonlight(required)" in deps and "selene(required)" not in deps  # Modrinth's list, not CurseForge's
    assert "sableragdoll-patch(optional)" in deps
    assert not any(d.startswith("#") for d in deps)


def test_dependencies_missing_block_is_refused():
    assert "dependencies" in refused(mr.modrinth_dependencies, "jobs:\n  x: 1\n")


def _upload_settings(name):
    """The mc-publish inputs both workflows must agree on."""
    keys = ("uses: Kir-Antipov/mc-publish", "loaders:", "game-versions:", "java:", "modrinth-id:")
    lines = [line.strip() for line in (WORKFLOWS / name).read_text(encoding="utf-8").splitlines()]
    found = {k: next((line for line in lines if line.startswith(k)), None) for k in keys}
    return {k: v for k, v in found.items() if k != "modrinth-id:"}, found["modrinth-id:"]


def test_reupload_matches_release_and_is_modrinth_only():
    release, _ = _upload_settings("release.yml")
    reupload, modrinth_id = _upload_settings("reupload-modrinth.yml")
    assert reupload == release and None not in release.values()
    assert modrinth_id
    text = (WORKFLOWS / "reupload-modrinth.yml").read_text(encoding="utf-8")
    assert "curseforge-id" not in text and "curseforge-token" not in text


def test_release_yml_points_at_the_recovery_workflow():
    assert "gh workflow run reupload-modrinth.yml" in (WORKFLOWS / "release.yml").read_text(encoding="utf-8")


if __name__ == "__main__":
    for name, fn in sorted(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
            print(f"ok  {name}")
