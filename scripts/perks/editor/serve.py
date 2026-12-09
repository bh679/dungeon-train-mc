#!/usr/bin/env python3
"""Local perks constellation editor: the site's Perks page (edit mode) against this checkout's tree.json.

    python3 scripts/perks/editor/serve.py        # → http://127.0.0.1:8834/dungeontrain/perks/

No login: the page's relay API is stubbed here, the viewer is always the owner. The page's static files
come from a dp-relay checkout (``--site``, default ~/Projects/dp-relay/public/dungeontrain). "Save" in edit
mode (PUT /perks/tree) runs the tree through ``scripts/perks/tree-from-editor.py`` and writes
``src/main/resources/data/dungeontrain/perks/tree.json``; review it with ``git diff``. Binds 127.0.0.1 only, and
answers only requests addressed to 127.0.0.1/localhost on its port (``request_allowed``).

The 3D Engine Star editor is served here too, from this repo (``engine-star/``, no dp-relay needed):
http://127.0.0.1:8834/dungeontrain/perks/3d/ . Its Save (PUT /perks/positions) changes only the stars it
moved (``positions.py``) and regenerates the nap sky (``scripts/nap/regen_sky.py``) when one moved.

tree.json is the one store for perk ids, names, descriptions, tiers, classes, links and positions: merging
it to main pushes it to the live site (``.github/workflows/perks-tree-sync.yml``). The live site's own edit
mode saves only its dev notes / work / reviewed / icon itself; its edits to anything above come back here as
a PR (``perks-tree-from-site.yml``). See ``scripts/perks/relay_sync.py`` and ``site_draft.py``.
"""

from __future__ import annotations

import argparse
import json
import mimetypes
import subprocess
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(REPO / "scripts/nap"))
import positions  # noqa: E402
import regen_sky  # noqa: E402

ENGINE_STAR = Path(__file__).resolve().parent / "engine-star"
ENGINE_STAR_URL = "/dungeontrain/perks/3d/"
WRITE_LOCK = threading.Lock()
TREE = REPO / "src/main/resources/data/dungeontrain/perks/tree.json"
# The Progression tab's per-rank numbers (PerkProgressionExportTest writes it from the perk code).
PROGRESSION = REPO / "docs/perks/progression.json"
CONVERTER = REPO / "scripts/perks/tree-from-editor.py"
API = "/api/dp-relay/perks/"
MAX_BODY = 4 * 1024 * 1024
ME = {"ok": True, "user": {"id": "local", "name": "Local editor", "avatar": ""}, "valueAdder": True, "owner": True}


def request_allowed(method: str, host: str | None, origin: str | None, port: int) -> bool:
    """Only this machine's own pages. Binding 127.0.0.1 isn't enough: a web page whose name is rebound to
    127.0.0.1 (DNS rebinding) reaches us with its own name in Host, and a page on another site can send a
    PUT with its Origin. Either could read the unreleased tree or write it."""
    local = {f"127.0.0.1:{port}", f"localhost:{port}"}
    if (host or "").strip().lower() not in local:
        return False
    if method in ("PUT", "POST") and origin is not None:
        return origin.strip().lower() in {f"http://{h}" for h in local}
    return True


def save_tree(tree: dict) -> None:
    """Write the editor's tree to tree.json through the converter, so editor-only fields stay out."""
    if not isinstance(tree, dict) or not isinstance(tree.get("perks"), list):
        raise ValueError("body is not a perks tree")
    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
        json.dump(tree, f)
        src = f.name
    r = subprocess.run([sys.executable, str(CONVERTER), src, "--out", str(TREE)], capture_output=True, text=True)
    Path(src).unlink(missing_ok=True)
    if r.returncode != 0:
        raise ValueError((r.stderr or r.stdout).strip() or "converter failed")


class Handler(BaseHTTPRequestHandler):
    server_version = "DTPerksEditor/1.0"
    site: Path | None

    def _send(self, status: int, body: bytes, content_type: str) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _json(self, payload: dict, status: int = 200) -> None:
        self._send(status, json.dumps(payload).encode(), "application/json; charset=utf-8")

    def _refused(self) -> bool:
        """Answer 403 (and return True) for a request that isn't from this machine's own pages."""
        if request_allowed(self.command, self.headers.get("Host"), self.headers.get("Origin"), self.server.server_address[1]):
            return False
        print(f"refused {self.command} {self.path.split('?', 1)[0]}: Host {self.headers.get('Host')!r}, "
              f"Origin {self.headers.get('Origin')!r}", file=sys.stderr)
        self._send(403, b"forbidden", "text/plain")
        return True

    def do_GET(self) -> None:  # noqa: N802
        if self._refused():
            return
        path = self.path.split("?", 1)[0]
        if path in ("/", "/dungeontrain", "/dungeontrain/"):
            self.send_response(302)
            self.send_header("Location", "/dungeontrain/perks/")
            self.end_headers()
            return
        if path.startswith(API):
            return self._api_get(path[len(API):])
        if path == ENGINE_STAR_URL.rstrip("/"):
            self.send_response(302)
            self.send_header("Location", ENGINE_STAR_URL)
            self.end_headers()
            return
        if path.startswith(ENGINE_STAR_URL):
            return self._static(path[len(ENGINE_STAR_URL):], ENGINE_STAR)
        if path.startswith("/dungeontrain/"):
            if self.site is None:
                return self._send(404, b"no dp-relay site (pass --site); the 3D editor is at " + ENGINE_STAR_URL.encode(), "text/plain")
            return self._static(path[len("/dungeontrain/"):], self.site)
        self._send(404, b"not found", "text/plain")

    def _api_get(self, sub: str) -> None:
        if sub == "me":
            return self._json(ME)
        if sub == "tree":
            raw = TREE.read_bytes()
            # savedAt is what the page keys its browser draft on (perks-edit.js baseKey): a hash of the file,
            # so any change to tree.json (Save, git pull, a hand edit) starts a fresh draft instead of
            # restoring one made from an older tree. The converter drops it again on Save.
            tree = {**json.loads(raw), "savedAt": positions.tree_hash(raw)}
            return self._json({"ok": True, "tree": tree, "updatedAt": int(TREE.stat().st_mtime * 1000)})
        if sub == "progression":
            if not PROGRESSION.is_file():
                return self._json({"ok": False, "error": "not_published"}, 404)
            return self._send(200, PROGRESSION.read_bytes(), "application/json; charset=utf-8")
        self._json({"ok": False, "error": "not_found"}, 404)

    def _static(self, rel: str, root: Path) -> None:
        if rel.endswith("/") or rel == "":
            rel += "index.html"
        target = (root / rel).resolve()
        if root not in target.parents or not target.is_file():
            return self._send(404, b"not found", "text/plain")
        ctype = mimetypes.guess_type(target.name)[0] or "application/octet-stream"
        self._send(200, target.read_bytes(), ctype)

    def do_PUT(self) -> None:  # noqa: N802
        if self._refused():
            return
        path = self.path.split("?", 1)[0]
        if path not in (API + "tree", API + "positions"):
            return self._json({"ok": False, "error": "not_found"}, 404)
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0 or length > MAX_BODY:
            return self._json({"ok": False, "error": "bad_size"}, 413)
        if path == API + "positions":
            return self._put_positions(length)
        try:
            body = json.loads(self.rfile.read(length))
            with WRITE_LOCK:
                save_tree(body.get("tree", body) if isinstance(body, dict) else body)
        except (ValueError, json.JSONDecodeError) as e:
            print(f"save refused: {e}", file=sys.stderr)
            return self._json({"ok": False, "error": "bad_tree", "detail": str(e)}, 400)
        print(f"saved {TREE.relative_to(REPO)}")
        self._json({"ok": True, "updatedAt": int(time.time() * 1000)})

    def _put_positions(self, length: int) -> None:
        """The 3D editor's Save: only the stars it moved, refused if tree.json changed since the page loaded it."""
        try:
            body = json.loads(self.rfile.read(length))
            if not isinstance(body, dict):
                raise positions.Refused("body is not an object")
            with WRITE_LOCK:
                text, xy_changed = positions.apply(TREE.read_bytes(), body.get("base"), body.get("perks"))
                TREE.write_text(text)
                sky = regen_sky.write() if xy_changed else False
        except (positions.Refused, json.JSONDecodeError) as e:
            print(f"3D save refused: {e}", file=sys.stderr)
            return self._json({"ok": False, "error": "refused", "detail": str(e)}, 409)
        except OSError as e:
            print(f"3D save failed: {e}", file=sys.stderr)
            return self._json({"ok": False, "error": "write_failed", "detail": "couldn't write tree.json"}, 500)
        moved = len(body["perks"])
        print(f"3D save: {moved} star(s) in {TREE.relative_to(REPO)}" + (", nap sky regenerated" if sky else ""))
        self._json({"ok": True, "savedAt": positions.tree_hash(TREE.read_bytes()), "sky": sky})

    def do_POST(self) -> None:  # noqa: N802  (logout and other site calls: nothing to do locally)
        if self._refused():
            return
        self._json({"ok": True})


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--port", type=int, default=8834)
    ap.add_argument("--site", type=Path, default=Path.home() / "Projects/dp-relay/public/dungeontrain")
    a = ap.parse_args()
    site = a.site.expanduser().resolve()
    if (site / "perks/index.html").is_file():
        Handler.site = site
        print(f"perks editor: http://127.0.0.1:{a.port}/dungeontrain/perks/  (tree: {TREE.relative_to(REPO)})")
    else:
        Handler.site = None
        print(f"no 2D perks page under {site} (pass --site <dp-relay>/public/dungeontrain); serving the 3D editor only",
              file=sys.stderr)
    print(f"3D Engine Star editor: http://127.0.0.1:{a.port}{ENGINE_STAR_URL}")
    ThreadingHTTPServer(("127.0.0.1", a.port), Handler).serve_forever()
    return 0


if __name__ == "__main__":
    sys.exit(main())
