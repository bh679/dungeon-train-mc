#!/usr/bin/env python3
"""Unit tests for notify-highlights.py (major releases → Discord #highlights).

Runnable directly or by pytest; CI's modpack-checks job runs it.
"""
import importlib.util
import json
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "notify-highlights.py")
sys.path.insert(0, HERE)
_spec = importlib.util.spec_from_file_location("notify_highlights", SCRIPT)
nh = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(nh)

MAJOR = {"id": "release-x", "title": "X", "summary": "s", "description": "d", "major": True,
         "image": "https://example.com/x.jpg", "released_in": "v1.2.0"}
MINOR = {"id": "feat-y", "title": "Y", "summary": "s", "released_in": "v1.2.0"}
OLD_MAJOR = {**MAJOR, "id": "release-old", "released_in": "v1.1.0"}


def _run(entries, *args, env_extra=None):
    with tempfile.TemporaryDirectory() as d:
        path = os.path.join(d, "changelog.json")
        with open(path, "w") as f:
            json.dump({"entries": entries}, f)
        env = {**os.environ, "CHANGELOG_FILE": path, **(env_extra or {})}
        env.pop("DISCORD_HIGHLIGHTS_WEBHOOK_URL", None) if not env_extra else None
        return subprocess.run([sys.executable, SCRIPT, *args], capture_output=True, text=True, env=env)


def test_majors_for_picks_only_this_tags_majors():
    assert [e["id"] for e in nh.majors_for([MAJOR, MINOR, OLD_MAJOR], "v1.2.0")] == ["release-x"]


def test_notable_update_posts_like_a_major():
    notable = {**MAJOR, "id": "release-mid", "notable": True}
    assert [e["id"] for e in nh.majors_for([notable, MINOR], "v1.2.0")] == ["release-mid"]


REPO_IMAGE = ("https://raw.githubusercontent.com/bh679/dungeon-train-mc/main/"
              ".github/release-notes/images/albums.jpg")


def test_message_is_markdown_heading_description_then_link_without_photo_url():
    payload = nh.build_payload(MAJOR, "v1.2.0")
    assert "embeds" not in payload
    assert payload["content"] == (
        "# X\n\nd\n\n"
        "[Read the full update](<https://dungeon.training/update/#v1.2.0>)"
    )
    assert payload["allowed_mentions"] == {"parse": []}


def test_fallback_message_carries_photo_url_last():
    content = nh.build_content(MAJOR, "v1.2.0", with_image_link=True)
    assert content.endswith("(<https://dungeon.training/update/#v1.2.0>)\nhttps://example.com/x.jpg")


def test_message_falls_back_to_summary_and_omits_missing_image():
    content = nh.build_content({"title": "Z", "summary": "only summary"}, "v1", with_image_link=True)
    assert content.startswith("# Z\n\nonly summary\n\n[Read the full update]")
    assert "example.com" not in content


def test_long_description_fits_discord_cap_and_keeps_link():
    content = nh.build_content({**MAJOR, "description": "a" * 5000}, "v1", with_image_link=True)
    assert len(content) <= nh.CONTENT_LIMIT
    assert content.endswith("https://example.com/x.jpg")
    assert "…" in content
    assert nh.build_content({**MAJOR, "description": "a" * 5000}, "v1").endswith("#v1>)")


def test_repo_image_is_read_from_the_checkout():
    loaded = nh.load_image(REPO_IMAGE)
    assert loaded is not None
    name, data = loaded
    with open(os.path.join(nh.REPO_ROOT, ".github/release-notes/images/albums.jpg"), "rb") as f:
        assert name == "albums.jpg" and data == f.read()


def test_oversized_or_missing_image_is_not_attached():
    assert nh.load_image(REPO_IMAGE, limit=10) is None
    assert nh.load_image("file:///definitely/not/here.jpg") is None
    assert nh.load_image("") is None


def test_repo_url_outside_the_checkout_is_not_read_locally():
    assert nh._local_repo_path(nh.REPO_RAW_PREFIX + "main/../../../etc/passwd") is None


def test_attachment_filename_keeps_extension_and_drops_odd_characters():
    assert nh.attachment_filename("https://x.test/a/web site.gif?v=1") == "web_site.gif"
    assert nh.attachment_filename("https://x.test/") == "image"


def test_multipart_body_names_the_attachment():
    body, ctype = nh.build_multipart({"content": "hi"}, "x.jpg", b"\xff\xd8JPEG")
    boundary = ctype.split("boundary=", 1)[1]
    assert ctype.startswith("multipart/form-data; ")
    parts = body.split(f"--{boundary}".encode())
    payload_part = next(p for p in parts if b'name="payload_json"' in p)
    payload = json.loads(payload_part.split(b"\r\n\r\n", 1)[1].rstrip(b"\r\n"))
    assert payload == {"content": "hi", "attachments": [{"id": 0, "filename": "x.jpg"}]}
    file_part = next(p for p in parts if b'name="files[0]"' in p)
    assert b'filename="x.jpg"' in file_part and b"Content-Type: image/jpeg" in file_part
    assert file_part.split(b"\r\n\r\n", 1)[1] == b"\xff\xd8JPEG\r\n"
    assert body.endswith(f"--{boundary}--\r\n".encode())


def test_no_major_posts_nothing():
    r = _run([MINOR], "--tag", "v1.2.0", env_extra={"DRY_RUN": "1"})
    assert r.returncode == 0 and "nothing to post" in r.stdout


def test_dry_run_prints_payload():
    r = _run([MAJOR, MINOR], "--tag", "v1.2.0", env_extra={"DRY_RUN": "1"})
    assert r.returncode == 0
    previews = json.loads(r.stdout)
    assert [p["content"].splitlines()[0] for p in previews] == ["# X"]
    assert previews[0]["attachment"] == {"filename": "x.jpg", "source": "https://example.com/x.jpg"}
    assert "example.com" not in previews[0]["content"]


def test_missing_webhook_skips_green():
    r = _run([MAJOR], "--tag", "v1.2.0")
    assert r.returncode == 0 and "not set" in r.stdout


def test_entry_flag_posts_a_released_major_by_id():
    r = _run([OLD_MAJOR], "--tag", "v1.2.0", "--entry", "release-old", env_extra={"DRY_RUN": "1"})
    assert r.returncode == 0 and json.loads(r.stdout)[0]["content"].startswith("# X")


def test_unknown_entry_errors():
    r = _run([MAJOR], "--tag", "v1.2.0", "--entry", "nope", env_extra={"DRY_RUN": "1"})
    assert r.returncode == 1


# ---- the update page's "Also on" link: the post's message id goes to the relay ----

import contextlib
import io
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

CAP = "secret-cap"
MESSAGE = {"id": "1570653042519310462", "channel_id": "1234567890123456789"}


class _Stub:
    """A local HTTP endpoint recording POSTs and answering `reply` with `status`."""

    def __init__(self, status=200, reply=None):
        self.calls = []
        stub = self

        class H(BaseHTTPRequestHandler):
            def do_POST(self):
                body = self.rfile.read(int(self.headers["Content-Length"]))
                stub.calls.append((self.path, body))
                out = json.dumps(reply if reply is not None else {"ok": True}).encode()
                self.send_response(status)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(out)

            def log_message(self, *a):
                pass

        self.server = HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.base = f"http://127.0.0.1:{self.server.server_port}"

    def close(self):
        self.server.shutdown()


@contextlib.contextmanager
def _admin(base):
    saved = {k: os.environ.get(k) for k in nh.RELAY_ENVS}
    for k in nh.RELAY_ENVS:
        os.environ.pop(k, None)
    if base:
        os.environ["DUNGEONTRAIN_RELAY_ADMIN_BASE"] = base
    try:
        yield
    finally:
        for k, v in saved.items():
            os.environ.pop(k, None)
            if v is not None:
                os.environ[k] = v


def _quiet(fn, *a):
    out = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
        fn(*a)
    return out.getvalue()


def test_post_waits_for_and_returns_the_message():
    hook = _Stub(reply=MESSAGE)
    try:
        assert nh.post(hook.base + "/api/webhooks/1/t", {"content": "x"}) == MESSAGE
        assert hook.calls[0][0] == "/api/webhooks/1/t?wait=true"
    finally:
        hook.close()
    assert nh.with_wait("https://d/api/webhooks/1/t?thread_id=9") == "https://d/api/webhooks/1/t?thread_id=9&wait=true"


def test_report_sends_entry_channel_and_message_and_never_prints_the_admin_url():
    relay = _Stub()
    try:
        with _admin(f"{relay.base}/{CAP}"):
            text = _quiet(nh.report_to_relay, MAJOR, MESSAGE)
        path, body = relay.calls[0]
        assert path == f"/{CAP}/socials/updates/discord-post"
        assert json.loads(body) == {"entryId": "release-x", "channelId": MESSAGE["channel_id"], "messageId": MESSAGE["id"]}
        assert CAP not in text
    finally:
        relay.close()


def test_report_without_admin_url_or_message_id_only_warns():
    with _admin(None):
        assert "::warning::" in _quiet(nh.report_to_relay, MAJOR, MESSAGE)
    relay = _Stub()
    try:
        with _admin(relay.base):
            assert "::warning::" in _quiet(nh.report_to_relay, MAJOR, {})
            assert "::warning::" in _quiet(nh.report_to_relay, MAJOR, {"id": "1/2", "channel_id": "x"})
        assert relay.calls == []
    finally:
        relay.close()


def test_relay_refusal_is_a_warning_without_the_url():
    relay = _Stub(status=400, reply={"error": "bad_id"})
    try:
        with _admin(f"{relay.base}/{CAP}"):
            text = _quiet(nh.report_to_relay, MAJOR, MESSAGE)
        assert "::warning::" in text and "HTTP 400" in text and CAP not in text
    finally:
        relay.close()


def test_edit_patches_the_message_text_and_leaves_the_photo():
    seen = []

    class _Resp:
        def __enter__(self): return self
        def __exit__(self, *a): return False
        def read(self): return b"{}"

    real = nh.urllib.request.urlopen
    nh.urllib.request.urlopen = lambda req, timeout=0: (seen.append(req), _Resp())[1]
    try:
        nh.edit("https://discord.com/api/webhooks/1/tok", MESSAGE["id"], MAJOR, "v1.2.0")
    finally:
        nh.urllib.request.urlopen = real
    body = json.loads(seen[0].data)
    assert seen[0].get_method() == "PATCH"
    assert seen[0].full_url == f"https://discord.com/api/webhooks/1/tok/messages/{MESSAGE['id']}"
    assert body == {"content": nh.build_content(MAJOR, "v1.2.0"), "allowed_mentions": {"parse": []}}


def test_edit_needs_an_entry_and_a_real_message_id():
    assert _run([MAJOR], "--tag", "v1.2.0", "--edit", "123456").returncode == 1
    assert _run([MAJOR], "--tag", "v1.2.0", "--entry", "release-x", "--edit", "../1").returncode == 1


# ---- an update's clip: posted as a video, with its song from the relay when it can ----

CLIP = {**MAJOR, "tags": ["mobs"], "video": "https://x.test/wide.mp4",
        "videos": {"feed": "https://x.test/feed.mp4", "story": "https://x.test/story.mp4"}}
MP4 = b"\x00\x00\x00\x18ftypisom"


def _attached(entry, song=None, files=None):
    """What load_video attaches when the relay answers `song` per clip URL and the files load as `files` says."""
    real = nh.load_with_song, nh.load_image
    nh.load_with_song = lambda e, url: (song or {}).get(url)
    nh.load_image = lambda url, **k: (files or {}).get(url)
    try:
        return nh.load_video(entry)
    finally:
        nh.load_with_song, nh.load_image = real


def test_video_order_song_first_then_the_bare_clip():
    wide, feed = CLIP["video"], CLIP["videos"]["feed"]
    assert nh.clip_urls(CLIP) == [wide, feed]
    both = {wide: "wide", feed: "feed"}
    assert _attached(CLIP, song=both, files=both) == "wide"
    assert _attached(CLIP, song={feed: "feed+song"}, files=both) == "feed+song"
    assert _attached(CLIP, files=both) == "wide"
    assert _attached(CLIP, files={feed: "feed"}) == "feed"
    assert _attached(CLIP) is None


def test_update_without_a_clip_posts_its_photo():
    assert nh.clip_urls(MAJOR) == [] and nh.clip_urls({"video": None, "videos": None}) == []
    assert _attached(MAJOR) is None
    seen = []
    real = nh.post, nh.load_image
    nh.post = lambda hook, payload, attachment=None: seen.append((payload, attachment)) or {}
    nh.load_image = lambda url, **k: ("x.jpg", b"jpg")
    try:
        nh.post_entry("https://hook.test", MAJOR, "v1.2.0")
    finally:
        nh.post, nh.load_image = real
    assert seen[0][1] == ("x.jpg", b"jpg")


class _Answer(io.BytesIO):
    """A urlopen answer."""


def _with_song(answer, base="https://relay.test/secret-cap", limit=100):
    """(result, request, output) of load_with_song when urlopen returns or raises `answer`."""
    asked = []

    def fake(req, timeout=0):
        asked.append(req)
        if isinstance(answer, Exception):
            raise answer
        return _Answer(answer)

    out, result = io.StringIO(), []
    real = nh.urllib.request.urlopen
    nh.urllib.request.urlopen = fake
    try:
        with _admin(base), contextlib.redirect_stdout(out):
            result.append(nh.load_with_song(CLIP, CLIP["video"], limit))
    finally:
        nh.urllib.request.urlopen = real
    return result[0], (asked or [None])[0], out.getvalue()


def test_song_request_and_answer():
    got, req, text = _with_song(MP4)
    assert got == ("wide.mp4", MP4) and text == ""
    assert req.full_url == f"https://relay.test/{CAP}/socials/updates/discord-video" and req.get_method() == "POST"
    assert json.loads(req.data) == {"entryId": "release-x", "video": CLIP["video"], "tags": ["mobs"]}


def test_song_failures_only_warn_and_never_print_the_admin_url():
    url = f"https://relay.test/{CAP}/socials"
    for answer in (nh.urllib.error.HTTPError(url, 404, "no", {}, None), nh.urllib.error.URLError(url),
                   TimeoutError(url), nh.http.client.IncompleteRead(b""), MP4 + b"x" * 200, b'{"error": "no_sound"}'):
        got, _, text = _with_song(answer)
        assert got is None and "::warning::" in text and CAP not in text, answer
    got, req, text = _with_song(MP4, base=None)
    assert got is None and req is None and "::warning::" in text


def test_dry_run_names_the_clip():
    r = _run([CLIP], "--tag", "v1.2.0", env_extra={"DRY_RUN": "1"})
    assert json.loads(r.stdout)[0]["attachment"] == {"filename": "wide.mp4", "source": CLIP["video"]}


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
