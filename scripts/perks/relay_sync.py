#!/usr/bin/env python3
"""Keep the website's perks page on this repo's tree.json and progression.json.

    python3 scripts/perks/relay_sync.py push [--pr N]   # PUT tree.json + progression.json to the relay, confirm /health
    python3 scripts/perks/relay_sync.py check           # exit 1 when the relay serves a different copy of either
    ... [--only tree|progression]                       # just one of them

progression.json (docs/perks/, from PerkProgressionExportTest) is the Progression tab's per-rank numbers;
the relay keeps it byte for byte too (PUT /perks/source/progression, /health -> perks.perks.progressionSha).

The relay (dp-relay perks-store.js) keeps tree.json byte for byte and reports its sha256 at
/health -> perks.perks.sourceSha, so both sides hash the same bytes: there is no canonical form to drift.
`push` needs PERKS_SYNC_TOKEN (the relay's bearer token); `check` needs nothing. `--pr` names the PR the
push merged, so the relay can drop the owner's pending site draft that PR carried.

Run by .github/workflows/perks-tree-sync.yml on every merge to main touching tree.json, and hourly as
the drift check. Stdlib only.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
TREE = REPO / "src/main/resources/data/dungeontrain/perks/tree.json"
PROGRESSION = REPO / "docs/perks/progression.json"
# What the relay keeps from this repo: file, the route that stores it, its /health sha field.
KINDS = {
    "tree": (TREE, "/perks/source", "sourceSha"),
    "progression": (PROGRESSION, "/perks/source/progression", "progressionSha"),
}
DEFAULT_RELAY = "https://brennan.games/api/dp-relay"
USER_AGENT = "dt-perks-sync/1.0"
TIMEOUT_S = 60
# The relay builds /health at most every few seconds (health-cache.js), so a check right after a push
# can read the old sha: wait for it this long before calling it drift.
SETTLE_S = 60
SETTLE_STEP_S = 5


def relay_base() -> str:
    return (os.environ.get("PERKS_RELAY_BASE") or DEFAULT_RELAY).rstrip("/")


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def pr_from_commit_message(message: str) -> str | None:
    """The PR number GitHub's squash merge puts at the end of the first line: 'feat: x (#2981)'."""
    first = (message or "").splitlines()[0] if message else ""
    m = re.search(r"\(#(\d{1,7})\)\s*$", first)
    return m.group(1) if m else None


def _request(method: str, url: str, data: bytes | None = None, headers: dict | None = None) -> tuple[int, bytes]:
    req = urllib.request.Request(url, data=data, method=method, headers={"User-Agent": USER_AGENT, **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT_S) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def relay_sha(request=_request, kind: str = "tree") -> str | None:
    status, body = request("GET", relay_base() + "/health")
    if status != 200:
        raise SystemExit(f"relay /health answered {status}")
    perks = (json.loads(body).get("perks") or {}).get("perks") or {}
    return perks.get(KINDS[kind][2])


def push(raw: bytes, token: str, pr: str | None, request=_request, kind: str = "tree") -> str:
    if not token:
        raise SystemExit("PERKS_SYNC_TOKEN is not set: the relay refuses an unsigned push")
    url = relay_base() + KINDS[kind][1] + (f"?pr={pr}" if pr and kind == "tree" else "")
    status, body = request("PUT", url, raw, {"Authorization": f"Bearer {token}", "Content-Type": "application/json"})
    if status != 200:
        raise SystemExit(f"relay refused {kind}: {status} {body[:300]!r}")
    got = json.loads(body).get("sha")
    want = sha256(raw)
    if got != want:
        raise SystemExit(f"relay stored sha {got}, {kind} is {want}")
    return got


def check(raw: bytes, request=_request, kind: str = "tree") -> tuple[bool, str]:
    """(in sync, message). The caller prints it, so tests stay quiet."""
    name = KINDS[kind][0].name
    want = sha256(raw)
    got = relay_sha(request, kind)
    if got == want:
        return True, f"perks page is on {name} ({want[:12]})"
    return False, (f"::error::perks page drifted: relay serves {got or 'no source'}, main's {name} is {want}. "
                   "Run the perks-tree-sync workflow (workflow_dispatch) to push it.")


def settled_check(raw: bytes, request=_request, sleep=time.sleep, settle_s: float = SETTLE_S, kind: str = "tree") -> tuple[bool, str]:
    """check(), retried while /health may still be serving its cached body from before a push."""
    waited = 0.0
    while True:
        result = check(raw, request, kind)
        if result[0] or waited >= settle_s:
            return result
        sleep(SETTLE_STEP_S)
        waited += SETTLE_STEP_S


def _report(result: tuple[bool, str]) -> int:
    ok, message = result
    print(message, file=sys.stdout if ok else sys.stderr)
    return 0 if ok else 1


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("action", choices=["push", "check"])
    ap.add_argument("--pr", help="PR number this push merged (else read from COMMIT_MESSAGE)")
    ap.add_argument("--tree", type=Path, default=TREE)
    ap.add_argument("--progression", type=Path, default=PROGRESSION)
    ap.add_argument("--only", choices=sorted(KINDS), help="push or check just this one")
    a = ap.parse_args()
    files = {"tree": a.tree, "progression": a.progression}
    kinds = [a.only] if a.only else list(KINDS)
    worst = 0
    for kind in kinds:
        raw = files[kind].read_bytes()
        if a.action == "check":
            worst = max(worst, _report(check(raw, kind=kind)))
            continue
        pr = a.pr or pr_from_commit_message(os.environ.get("COMMIT_MESSAGE", ""))
        sha = push(raw, os.environ.get("PERKS_SYNC_TOKEN", "").strip(), pr, kind=kind)
        print(f"pushed {files[kind].name} ({sha[:12]}){f' for PR #{pr}' if pr and kind == 'tree' else ''}")
        worst = max(worst, _report(settled_check(raw, kind=kind)))
    return worst


if __name__ == "__main__":
    sys.exit(main())
