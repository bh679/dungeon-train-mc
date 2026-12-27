#!/usr/bin/env python3
"""Build the Dungeon Train dedicated-server pack.

The server pack is a small zip: an installer (``modpack/server/``) plus ``server-mods.tsv``, the
list of every mod a dedicated server needs, each with its download URL, size and sha512. It holds
no mod jars: Sable's licence forbids redistribution and several bundled mods are All Rights
Reserved, so the installer downloads each jar from where its author published it.

There is no second mod list. The set comes from the Modrinth pack index that ``build-mrpack.py``
renders from ``modpack/modpack.config.json``: every file whose ``env.server`` is ``required``.
Client-only mods (``unsupported``) and the opt-in companions (``optional``) are left out.

Two ways in:

  * ``--index modrinth.index.json``: a release. The index already names the Dungeon Train jar
    that release uploaded to Modrinth.
  * ``--resolve``: no release yet (CI, local). Resolves the config's pins from Modrinth and
    leaves Dungeon Train out; the caller copies its freshly built jar into ``mods/``.

Usage:
  python3 scripts/modpack/build-serverpack.py --index modrinth.index.json \\
      --output dungeontrain-server-pack.zip
  python3 scripts/modpack/build-serverpack.py --resolve --manifest-only --output server-mods.tsv
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import re
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO_ROOT = HERE.parents[1]
DEFAULT_STATIC = REPO_ROOT / "modpack" / "server"
MANIFEST_NAME = "server-mods.tsv"

# The installer refuses anything else, so a bad row fails here, at build time, not on an owner's
# machine. Same hosts Modrinth allows in a pack index.
ALLOWED_URL_PREFIXES = (
    "https://cdn.modrinth.com/",
    "https://github.com/",
    "https://raw.githubusercontent.com/",
    "https://gitlab.com/",
)
MOD_PATH = re.compile(r"^mods/[^/\\\t\r\n]+\.jar$")
SHA512 = re.compile(r"^[0-9a-f]{128}$")
VERSION = re.compile(r"^[0-9A-Za-z.+_-]+$")


def _load_build_mrpack():
    """``build-mrpack.py`` has a hyphen in its name, so it is loaded by path."""
    spec = importlib.util.spec_from_file_location("build_mrpack", HERE / "build-mrpack.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def server_files(index: dict) -> list[dict]:
    """The index's files a dedicated server must have: ``env.server == "required"``."""
    return [f for f in index.get("files", []) if (f.get("env") or {}).get("server") == "required"]


def manifest_rows(files: list[dict]) -> list[tuple[str, int, str, str]]:
    """Validate each index file and reduce it to ``(path, size, sha512, url)``."""
    rows: list[tuple[str, int, str, str]] = []
    seen: set[str] = set()
    for f in files:
        path = f.get("path", "")
        if not MOD_PATH.match(path):
            raise ValueError(f"server pack file path must be mods/<name>.jar, got {path!r}")
        if path.lower() in seen:
            raise ValueError(f"duplicate file in server pack: {path}")
        seen.add(path.lower())
        sha512 = (f.get("hashes") or {}).get("sha512", "")
        if not SHA512.match(sha512):
            raise ValueError(f"{path}: missing or malformed sha512")
        downloads = f.get("downloads") or []
        if not downloads:
            raise ValueError(f"{path}: no download URL")
        url = downloads[0]
        if not url.startswith(ALLOWED_URL_PREFIXES) or any(c in url for c in "\t\r\n "):
            raise ValueError(f"{path}: download URL not allowed: {url!r}")
        size = int(f.get("fileSize", 0))
        if size <= 0:
            raise ValueError(f"{path}: fileSize must be positive")
        rows.append((path, size, sha512, url))
    if not rows:
        raise ValueError("no server-side files: refusing to build an empty server pack")
    return rows


def render_manifest(
    rows: list[tuple[str, int, str, str]], *, minecraft: str, neoforge: str, pack_version: str
) -> str:
    """The ``server-mods.tsv`` text ``Install.java`` reads.

    ``#key<TAB>value`` header lines, then one ``path<TAB>size<TAB>sha512<TAB>url`` row per mod.
    """
    for label, value in (("minecraft", minecraft), ("neoforge", neoforge), ("version", pack_version)):
        if not value or not VERSION.match(value):
            raise ValueError(f"{label} version missing or malformed: {value!r}")
    lines = [f"#minecraft\t{minecraft}", f"#neoforge\t{neoforge}", f"#version\t{pack_version}"]
    lines.extend(f"{path}\t{size}\t{sha512}\t{url}" for path, size, sha512, url in rows)
    return "\n".join(lines) + "\n"


def manifest_from_index(index: dict) -> str:
    """Render the manifest for a release from its rendered Modrinth pack index."""
    deps = index.get("dependencies") or {}
    return render_manifest(
        manifest_rows(server_files(index)),
        minecraft=deps.get("minecraft", ""),
        neoforge=deps.get("neoforge", ""),
        pack_version=str(index.get("versionId", "")),
    )


def resolve_index_without_dt(config: dict, gradle_props: dict[str, str], *, bm=None, fetch=None) -> dict:
    """Render the pack index from the config's pins with no Dungeon Train entry (``--resolve``)."""
    bm = bm or _load_build_mrpack()
    kwargs = {"fetch": fetch} if fetch else {}
    pins = [{"name": "Sable", "version": config["sable"]["modrinth_version"], "required": True}]
    pins.extend(
        {
            "name": opt.get("name", "?"),
            "version": opt.get("modrinth_version"),
            "pending_url": opt.get("modrinth_pending_url"),
            "required": bool(opt.get("required", False)),
        }
        for opt in bm.modrinth_entries(config)
    )
    resolved = []
    for pin in pins:
        if pin.get("version"):
            meta = bm.resolve_version(pin["version"], **kwargs)
        else:
            meta = bm.resolve_pending_url(pin["pending_url"])
        resolved.append({"name": pin["name"], "required": pin["required"], **meta})
    return bm.build_index(
        resolved_files=resolved,
        version=gradle_props.get("mod_version", "dev") + "-dev",
        config=config,
        gradle_props=gradle_props,
    )


def write_pack(manifest: str, static_dir: Path, output: Path) -> list[str]:
    """Zip the installer files and the manifest. Returns the archive's entry names."""
    if not static_dir.is_dir():
        raise FileNotFoundError(f"server pack static folder not found: {static_dir}")
    static_files = sorted(p for p in static_dir.iterdir() if p.is_file() and not p.name.startswith("."))
    if not any(p.name == "Install.java" for p in static_files):
        raise FileNotFoundError(f"{static_dir} has no Install.java")
    names: list[str] = []
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as zf:
        for p in static_files:
            info = zipfile.ZipInfo(p.name, date_time=(2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            # Keep the shell scripts runnable after unzip on macOS and Linux.
            info.external_attr = (0o755 if p.suffix == ".sh" else 0o644) << 16
            zf.writestr(info, p.read_bytes())
            names.append(p.name)
        info = zipfile.ZipInfo(MANIFEST_NAME, date_time=(2020, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o644 << 16
        zf.writestr(info, manifest)
        names.append(MANIFEST_NAME)
    return names


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--index", type=Path, help="Rendered modrinth.index.json of a release.")
    source.add_argument(
        "--resolve", action="store_true",
        help="Resolve the config's pins from Modrinth; Dungeon Train itself is left out.",
    )
    parser.add_argument("--config", type=Path, default=REPO_ROOT / "modpack" / "modpack.config.json")
    parser.add_argument("--gradle-properties", type=Path, default=REPO_ROOT / "gradle.properties")
    parser.add_argument("--static", type=Path, default=DEFAULT_STATIC)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument(
        "--manifest-only", action="store_true",
        help=f"Write just {MANIFEST_NAME} to --output instead of the zip.",
    )
    args = parser.parse_args(argv)

    try:
        if args.index:
            index = json.loads(args.index.read_text(encoding="utf-8"))
        else:
            bm = _load_build_mrpack()
            index = resolve_index_without_dt(
                bm.load_config(args.config), bm.parse_gradle_properties(args.gradle_properties), bm=bm
            )
        manifest = manifest_from_index(index)
        if args.manifest_only:
            args.output.write_text(manifest, encoding="utf-8")
        else:
            write_pack(manifest, args.static, args.output)
    except (OSError, ValueError, RuntimeError) as err:
        print(f"ERROR: {err}", file=sys.stderr)
        return 1
    mods = sum(1 for line in manifest.splitlines() if line and not line.startswith("#"))
    print(f"Wrote {args.output} ({mods} server mods)", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
