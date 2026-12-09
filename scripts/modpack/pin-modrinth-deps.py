#!/usr/bin/env python3
"""Pin a DT Modrinth version's required dependencies to the modpack's tested versions.

Why: mc-publish (Kir-Antipov/mc-publish@v3.3) declares Modrinth dependencies by project only, so a
player who adds the Dungeon Train *mod* to an instance in the Modrinth app gets the NEWEST version
of every dependency. In Nov 2026 that was Sable 2.0.6 (DT exact-pins 2.0.5, refuses to load) and
Vista 5.6.12 (removed an API DT calls, crash). The Modrinth app installs exactly a dependency's
``version_id`` when one is set, so this script sets one on every required third-party dependency,
taken from ``modpack/modpack.config.json`` (``sable`` + ``optional_mods[].modrinth_version``): the
same versions the Modrinth modpack ships.

Left as they are:
  * entries marked ``"modrinth_pin": false``: our own sibling mods (AIN, AIS, PMOB, ECP, TE). DT
    dev-runs against their newest release, usually well past the pack's pin, so pinning them
    would be a step back;
  * optional/incompatible/embedded dependencies, and any project the config has no pin for.

Modrinth's PATCH replaces the whole dependency list, so the script always starts from the
version's current list, changes only ``version_id``, then re-reads it to confirm.

Run:
  MODRINTH_TOKEN=... python3 scripts/modpack/pin-modrinth-deps.py --version-id <id>
  python3 scripts/modpack/pin-modrinth-deps.py --version-id <id> --dry-run   (no token needed)
  MODRINTH_TOKEN=... python3 scripts/modpack/pin-modrinth-deps.py --version-id <id> --unpin   (rollback)
Exit 0 = pinned (or nothing to do), 1 = failed.
"""
import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CONFIG = REPO_ROOT / "modpack" / "modpack.config.json"
API = "https://api.modrinth.com/v2"
USER_AGENT = "bh679/dungeon-train-mc (pin-modrinth-deps)"

RETRY_ATTEMPTS = int(os.environ.get("UPLOAD_RETRY_ATTEMPTS", "3"))
RETRY_DELAYS = [int(d) for d in os.environ.get("UPLOAD_RETRY_DELAYS", "15 45").split()]


class PinError(Exception):
    """A failure that should stop the run with a readable message."""


# ---------------------------------------------------------------------------------------------
# Pure logic (unit-tested without the network)
# ---------------------------------------------------------------------------------------------

def wanted_pins(config: dict) -> dict[str, str]:
    """``{modrinth project slug-or-id: pinned version id}`` for every third-party pin in the config."""
    pins: dict[str, str] = {}
    sable = config.get("sable", {})
    if sable.get("modrinth_project") and sable.get("modrinth_version"):
        pins[sable["modrinth_project"]] = sable["modrinth_version"]
    for opt in config.get("optional_mods", []):
        project, version = opt.get("modrinth_project"), opt.get("modrinth_version")
        if not project or not version or opt.get("curseforge_only"):
            continue
        if opt.get("modrinth_pin") is False:
            continue
        pins[project] = version
    return pins


def optional_projects(config: dict) -> set[str]:
    """Modrinth slugs/ids the config marks ``dependency_type: optional`` (the default).

    A published DT version that lists one of these as *required* is corrected to optional: the
    Modrinth app installs every required dependency and its own required ones, so e.g. a required
    Ragdoll Patch dragged in Ragdoll Corpse (a corpse per mob, two bodies per player death).
    """
    return {
        opt["modrinth_project"] for opt in config.get("optional_mods", [])
        if opt.get("modrinth_project") and not opt.get("curseforge_only")
        and opt.get("dependency_type", "optional") == "optional"
    }


def relax_dependencies(current: list[dict], optional_ids: set[str]) -> tuple[list[dict], list[str]]:
    """Return ``(new list, project ids changed)``: required deps in ``optional_ids`` become optional."""
    relaxed: list[dict] = []
    changed: list[str] = []
    for dep in current:
        if dep.get("dependency_type") == "required" and dep.get("project_id") in optional_ids:
            relaxed.append({**dep, "dependency_type": "optional", "version_id": None})
            changed.append(dep["project_id"])
        else:
            relaxed.append(dict(dep))
    return relaxed, changed


def check_pins(pins: dict[str, str], projects: dict[str, str], versions: dict[str, str]) -> dict[str, str]:
    """Turn slug pins into ``{project_id: version_id}``, checking each version belongs to its project.

    ``projects`` maps a config slug/id to its Modrinth project id; ``versions`` maps a version id to
    the project id Modrinth says owns it. A pin whose project or version Modrinth doesn't know, or
    whose version belongs to another project, is an error: the config is wrong, not Modrinth.
    """
    errors: list[str] = []
    by_project_id: dict[str, str] = {}
    for slug, version_id in sorted(pins.items()):
        project_id = projects.get(slug)
        if project_id is None:
            errors.append(f"{slug}: Modrinth has no such project")
            continue
        owner = versions.get(version_id)
        if owner is None:
            errors.append(f"{slug}: Modrinth has no version {version_id}")
        elif owner != project_id:
            errors.append(f"{slug}: version {version_id} belongs to project {owner}, not {project_id}")
        else:
            by_project_id[project_id] = version_id
    if errors:
        raise PinError("modpack.config.json has bad Modrinth pins:\n  " + "\n  ".join(errors))
    return by_project_id


def merge_dependencies(current: list[dict], pins: dict[str, str],
                       unpin: bool = False) -> tuple[list[dict], list[str]]:
    """Return ``(new dependency list, project ids changed)``.

    Only ``required`` dependencies whose project has a pin get a ``version_id`` (or, with ``unpin``,
    lose it: the rollback to project-only, which is what mc-publish uploads). Everything else,
    including field order and unknown fields, is copied unchanged. Re-running changes nothing.
    """
    merged: list[dict] = []
    changed: list[str] = []
    for dep in current:
        new = dict(dep)
        project_id = dep.get("project_id")
        if dep.get("dependency_type") == "required" and project_id in pins:
            target = None if unpin else pins[project_id]
            if dep.get("version_id") != target:
                new["version_id"] = target
                changed.append(project_id)
        merged.append(new)
    return merged, changed


def unpinned_required(deps: list[dict], pins: dict[str, str]) -> list[str]:
    """Project ids of pinned-in-config required dependencies that still lack the pin."""
    return [
        d["project_id"] for d in deps
        if d.get("dependency_type") == "required"
        and d.get("project_id") in pins
        and d.get("version_id") != pins[d["project_id"]]
    ]


# ---------------------------------------------------------------------------------------------
# Modrinth API
# ---------------------------------------------------------------------------------------------

def request(method: str, path: str, token: str | None = None, body: object | None = None):
    """Call the Modrinth API; retry 5xx and transport failures, never 4xx (bad payload stays bad)."""
    data = json.dumps(body).encode() if body is not None else None
    headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = token
    last = ""
    for attempt in range(1, RETRY_ATTEMPTS + 1):
        req = urllib.request.Request(API + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                raw = resp.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")[:500]
            if e.code < 500:
                raise PinError(f"{method} {path}: HTTP {e.code} {detail}") from e
            last = f"HTTP {e.code} {detail}"
        except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
            last = f"transport error: {e}"
        if attempt < RETRY_ATTEMPTS:
            delay = RETRY_DELAYS[min(attempt - 1, len(RETRY_DELAYS) - 1)] if RETRY_DELAYS else 0
            print(f"  {method} {path} failed ({last}); retry {attempt + 1}/{RETRY_ATTEMPTS} in {delay}s",
                  file=sys.stderr)
            time.sleep(delay)
    raise PinError(f"{method} {path}: gave up after {RETRY_ATTEMPTS} attempts ({last})")


def ids_param(values) -> str:
    return urllib.parse.quote(json.dumps(sorted(values)))


def project_ids(keys) -> tuple[dict[str, str], dict[str, str]]:
    """Bulk-resolve slugs/ids to project ids. Returns (key→project id, project id→display title)."""
    keys = set(keys)
    if not keys:
        return {}, {}
    key_to_id: dict[str, str] = {}
    titles: dict[str, str] = {}
    for p in request("GET", f"/projects?ids={ids_param(keys)}") or []:
        titles[p["id"]] = p.get("title", p["id"])
        for key in (p["id"], p.get("slug")):
            if key in keys:
                key_to_id[key] = p["id"]
    return key_to_id, titles


def version_owners(version_ids) -> dict[str, str]:
    """Bulk-look-up versions: version id→owning project id."""
    version_ids = set(version_ids)
    if not version_ids:
        return {}
    return {v["id"]: v["project_id"] for v in request("GET", f"/versions?ids={ids_param(version_ids)}") or []}


# ---------------------------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------------------------

def summarize(deps: list[dict], pins: dict[str, str], titles: dict[str, str], changed: list[str]) -> str:
    lines = ["| Dependency | Pinned version | Change |", "|---|---|---|"]
    for d in deps:
        if d.get("dependency_type") != "required":
            continue
        pid = d.get("project_id")
        name = titles.get(pid, pid)
        if pid in changed and not d.get("version_id"):
            lines.append(f"| {name} | newest | unpinned now |")
        elif pid in pins:
            lines.append(f"| {name} | `{pins[pid]}` | {'pinned now' if pid in changed else 'already pinned'} |")
        else:
            lines.append(f"| {name} | newest | not pinned (modrinth_pin false, or no config pin) |")
    return "\n".join(lines)


def write_summary(text: str) -> None:
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(text + "\n")


def run(version_id: str, config_path: Path, dry_run: bool, unpin: bool = False) -> int:
    token = os.environ.get("MODRINTH_TOKEN", "").strip()
    if not dry_run and not token:
        raise PinError("MODRINTH_TOKEN is not set (use --dry-run to preview without it)")

    config = json.loads(config_path.read_text(encoding="utf-8"))
    path = f"/version/{urllib.parse.quote(version_id, safe="")}"
    version = request("GET", path, token or None)
    dt_project = config.get("dt_modrinth_project")
    if dt_project:
        dt = request("GET", f"/project/{urllib.parse.quote(dt_project, safe="")}")
        if version.get("project_id") != dt["id"]:
            raise PinError(f"version {version_id} belongs to project {version.get('project_id')}, "
                           f"not Dungeon Train ({dt_project} = {dt['id']}); refusing to touch it")
    original = version.get("dependencies", [])
    opt_slugs = optional_projects(config)
    opt_to_id, opt_titles = project_ids(opt_slugs)
    current, relaxed = relax_dependencies(original, set(opt_to_id.values()))
    for pid in relaxed:
        print(f"Required -> optional (modpack.config.json says optional): {opt_titles.get(pid, pid)}")
    required = {d["project_id"] for d in current
                if d.get("dependency_type") == "required" and d.get("project_id")}

    # Only the pins this version actually needs are checked, so a stale companion pin elsewhere in
    # the config can't block pinning the required ones.
    slug_pins = wanted_pins(config)
    slug_to_id, titles = project_ids(slug_pins.keys())
    for slug in sorted(set(slug_pins) - set(slug_to_id)):
        print(f"::warning::modpack.config.json pins Modrinth project '{slug}', which Modrinth doesn't know")
    relevant = {slug: v for slug, v in slug_pins.items() if slug_to_id.get(slug) in required}
    pins = check_pins(relevant, slug_to_id, version_owners(relevant.values()))

    _, more = project_ids(required - set(titles))
    titles.update(more)
    merged, pinned = merge_dependencies(current, pins, unpin=unpin)
    changed = pinned + relaxed
    table = summarize(merged, {} if unpin else pins, titles, changed)
    action = "unpin" if unpin else "pin"
    heading = f"### Modrinth dependency {action}s for {version.get('version_number', version_id)}"
    print(heading)
    print(table)

    if not changed:
        print(f"Nothing to change: no dependency needs to {action}.")
        write_summary(f"{heading}\n\n{table}\n\nNothing to change.")
        return 0
    if dry_run:
        print(f"DRY RUN: would {action} {len(changed)} dependencies; nothing sent.")
        write_summary(f"{heading} (dry run)\n\n{table}")
        return 0

    # The list before the change, so any run can be undone by hand from the log.
    print("Dependencies before this change:")
    print(json.dumps(original, separators=(",", ":")))
    request("PATCH", path, token, {"dependencies": merged})
    after = request("GET", path, token).get("dependencies", [])
    still = [d["project_id"] for d in after
             if d.get("project_id") in relaxed and d.get("dependency_type") == "required"]
    if still:
        raise PinError("PATCH accepted but these are still required: "
                       + ", ".join(opt_titles.get(m, m) for m in still))
    if unpin:
        left = [d["project_id"] for d in after if d.get("project_id") in pins and d.get("version_id")]
        if left:
            raise PinError("PATCH accepted but these still carry a version: "
                           + ", ".join(titles.get(m, m) for m in left))
    else:
        missing = unpinned_required(after, pins)
        if missing:
            raise PinError("PATCH accepted but these are still unpinned: "
                           + ", ".join(titles.get(m, m) for m in missing))
    print(f"{action.capitalize()}ned {len(changed)} dependencies.")
    write_summary(f"{heading}\n\n{table}\n\n{action.capitalize()}ned {len(changed)} dependencies.")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--version-id", required=True, help="DT's Modrinth version id (not the version number)")
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--dry-run", action="store_true", help="read only: print the plan, send nothing")
    parser.add_argument("--unpin", action="store_true",
                        help="rollback: remove the pinned versions again (back to project-only)")
    args = parser.parse_args(argv)
    try:
        return run(args.version_id.strip(), args.config, args.dry_run, args.unpin)
    except PinError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
