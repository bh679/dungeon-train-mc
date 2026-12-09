#!/usr/bin/env python3
"""Stop offering Dungeon Train builds below the minimum supported version to new players.

The relay publishes a minimum version per launcher (``GET <live cap>/versions/minimum``,
``{"modrinth": "0.2250.0", "curseforge": "0.2246.0"}``). Builds below it run in Free Play and lose
online play, so nobody should be able to pick one in a launcher.

Modrinth: every DT version, and every Modrinth modpack version, whose version is below the
Modrinth floor is set to ``unlisted``. Unlisted versions leave the version list and launcher
pickers, but their files stay on Modrinth's CDN, so an old modpack version that points at one
still installs. Versions compare on MAJOR.MINOR, as the relay does: patch ticks of the floor's
release stay listed.

CurseForge: its upload API cannot archive files, so ``--curseforge`` only lists the files below
the CurseForge floor (read-only, ``CURSEFORGE_API_KEY``) for the owner to archive by hand.

Run:
  python3 scripts/modpack/unlist-unsupported-versions.py --dry-run           (no token needed)
  MODRINTH_TOKEN=... python3 scripts/modpack/unlist-unsupported-versions.py [--limit N]
  MODRINTH_TOKEN=... python3 scripts/modpack/unlist-unsupported-versions.py --relist 0.2250.0
  CURSEFORGE_API_KEY=... python3 scripts/modpack/unlist-unsupported-versions.py --curseforge
``--floor <v>`` overrides the relay's floor (a test, or a relist of a mistaken run).
Exit 0 = done (or nothing to do), 1 = failed.
"""
import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO_ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))

API = "https://api.modrinth.com/v2"
USER_AGENT = "bh679/dungeon-train-mc (unlist-unsupported-versions)"
# The live relay cap every release jar carries (DungeonTrain.RELAY_LIVE_BASE_URL); not a secret.
FLOORS_URL = os.environ.get(
    "MINIMUM_VERSION_URL",
    "https://brennan.games/api/dp-relay/adc3dc432f437e9401092c143dec86767dd06c2a5d94f48f/versions/minimum")
DT_PROJECT = "dungeon-train"
PACK_PROJECT = os.environ.get("MODRINTH_MODPACK_PROJECT_ID", "bEFyz3ji")
CF_PROJECT = int(os.environ.get("CURSEFORGE_PROJECT_ID", "1527512"))
CF_PACK_PROJECT = int(os.environ.get("CURSEFORGE_MODPACK_PROJECT_ID", "1556213"))
UNLISTED = "unlisted"
# ~1,700 PATCHes on a first run: a quarter second apart stays inside 300 requests/minute.
PATCH_GAP_S = 0.25
RATE_LIMIT_WAIT_S = 60
RATE_LIMIT_ATTEMPTS = 4
LISTED = "listed"

_pin_spec = None


class UnlistError(Exception):
    """A failure that should stop the run with a readable message."""


# ---------------------------------------------------------------------------------------------
# Pure logic (unit-tested without the network)
# ---------------------------------------------------------------------------------------------

def parse(version):
    """``(major, minor, patch)`` from ``0.2250.1`` / ``v0.2250.1`` / a jar name, else None."""
    if not isinstance(version, str):
        return None
    m = re.search(r"(\d+)\.(\d+)\.(\d+)", version)
    return tuple(int(x) for x in m.groups()) if m else None


def is_below(version, floor):
    """Below the floor on MAJOR.MINOR. Unknown versions or no floor never count."""
    v, f = parse(version), parse(floor)
    return bool(v and f) and v[:2] < f[:2]


def plan(versions, floor, relist=False):
    """The versions to change: ``[(id, version_number, from_status, to_status)]``, oldest first.

    Unlist: listed versions below ``floor``. Relist: unlisted versions at or above ``floor``
    (undoing a run with a floor that was too high). Drafts, archived and anything else: untouched.

    The newest listed version of a project is never unlisted, whatever the floor says: a project
    whose newest build trails the floor (a modpack waiting on its next version) keeps something to
    install.
    """
    listed = [parse(v.get("version_number")) for v in versions if v.get("status") == LISTED]
    newest = max((p for p in listed if p), default=None)
    out = []
    for v in versions:
        number, status = v.get("version_number"), v.get("status")
        if parse(number) is None:
            continue
        if not relist and status == LISTED and is_below(number, floor) and parse(number) != newest:
            out.append((v["id"], number, status, UNLISTED))
        elif relist and status == UNLISTED and not is_below(number, floor):
            out.append((v["id"], number, status, LISTED))
    return sorted(out, key=lambda c: parse(c[1]))


def cf_below(files, floor):
    """``[(file id, file name)]`` of CurseForge files below ``floor``, oldest first."""
    rows = [(f.get("id"), f.get("fileName") or f.get("displayName") or "") for f in files]
    rows = [r for r in rows if r[0] and is_below(r[1], floor)]
    return sorted(rows, key=lambda r: parse(r[1]))


# ---------------------------------------------------------------------------------------------
# Network
# ---------------------------------------------------------------------------------------------

def get_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            return json.loads(resp.read())
    except urllib.error.HTTPError as e:
        if e.code == 404:  # a relay without the endpoint has no floor
            return {}
        raise UnlistError(f"GET {url.split('/api/dp-relay/')[0]}…: HTTP {e.code}") from e
    except (urllib.error.URLError, TimeoutError, ValueError) as e:
        raise UnlistError(f"GET {url.split('/api/dp-relay/')[0]}…: {e}") from e


def modrinth():
    """The Modrinth request helper from pin-modrinth-deps.py (same retries and token handling)."""
    global _pin_spec
    if _pin_spec is None:
        import importlib.util
        spec = importlib.util.spec_from_file_location("pin_modrinth_deps", HERE / "pin-modrinth-deps.py")
        _pin_spec = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(_pin_spec)
        _pin_spec.USER_AGENT = USER_AGENT
    return _pin_spec


def project_versions(project, token):
    """Every version of a project, unlisted ones included when ``token`` can see them."""
    m = modrinth()
    try:
        body = m.request("GET", f"/project/{project}/version?include_changelog=false", token)
    except m.PinError as e:
        raise UnlistError(str(e)) from e
    if not isinstance(body, list):
        raise UnlistError(f"/project/{project}/version: unexpected answer")
    return body


def set_status(version_id: str, status: str, token: str, sleep=time.sleep) -> None:
    """PATCH one version's status, paced under Modrinth's 300 requests/minute; waits out a 429."""
    m = modrinth()
    for attempt in range(RATE_LIMIT_ATTEMPTS):
        sleep(PATCH_GAP_S)
        try:
            m.request("PATCH", f"/version/{version_id}", token, {"status": status})
            return
        except m.PinError as e:
            if "HTTP 429" not in str(e) or attempt == RATE_LIMIT_ATTEMPTS - 1:
                raise UnlistError(str(e)) from e
            print(f"  rate limited; waiting {RATE_LIMIT_WAIT_S}s", file=sys.stderr)
            sleep(RATE_LIMIT_WAIT_S)


def summary(lines):
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")


# ---------------------------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------------------------

def run_modrinth(args, floor, token):
    total = 0
    report = [f"### Modrinth: {'relist' if args.relist else 'unlist'} versions "
              f"{'at or above' if args.relist else 'below'} v{floor}", ""]
    for project, label in ((DT_PROJECT, "Dungeon Train"), (PACK_PROJECT, "Modpack")):
        changes = plan(project_versions(project, token), floor, relist=bool(args.relist))
        if args.limit is not None:
            changes = changes[: args.limit]
        print(f"{label}: {len(changes)} version(s) to set {'listed' if args.relist else 'unlisted'}")
        report.append(f"- {label}: {len(changes)}")
        for vid, number, before, after in changes:
            print(f"  {number:<14} {vid}  {before} -> {after}")
            if not args.dry_run:
                set_status(vid, after, token)
            total += 1
    if args.dry_run:
        print("Dry run: nothing changed.")
        report.append("- Dry run: nothing changed.")
    summary(report)
    return total


def run_curseforge(floor):
    import cf_api
    if not cf_api.is_authoritative():
        raise UnlistError("CURSEFORGE_API_KEY is not set: the file list needs the core API")
    for project, label in ((CF_PROJECT, "Dungeon Train"), (CF_PACK_PROJECT, "Modpack")):
        rows = cf_below(cf_api.list_approved_files(project), floor)
        print(f"CurseForge {label} (project {project}): {len(rows)} public file(s) below v{floor}")
        for fid, name in rows:
            print(f"  {fid}  {name}")
    print("Archive these by hand in the CurseForge author dashboard; the API cannot.")


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--dry-run", action="store_true", help="print the plan, change nothing")
    ap.add_argument("--floor", help="use this floor instead of the relay's")
    ap.add_argument("--relist", action="store_true", help="relist unlisted versions at or above the floor")
    ap.add_argument("--limit", type=int, help="change at most N versions per project (a first careful run)")
    ap.add_argument("--curseforge", action="store_true", help="list CurseForge files below its floor")
    args = ap.parse_args(argv)
    try:
        floors = {} if args.floor else get_json(FLOORS_URL)
        platform = "curseforge" if args.curseforge else "modrinth"
        floor = args.floor or (floors or {}).get(platform)
        if not parse(floor):
            print(f"No {platform} floor yet: nothing to do.")
            return 0
        if args.curseforge:
            run_curseforge(floor)
            return 0
        token = os.environ.get("MODRINTH_TOKEN", "").strip()
        if not token and not args.dry_run:
            raise UnlistError("MODRINTH_TOKEN is not set (use --dry-run to preview)")
        run_modrinth(args, floor, token or None)
        return 0
    except UnlistError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
