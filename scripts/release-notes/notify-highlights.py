#!/usr/bin/env python3
"""Post the major release(s) a tag shipped to the Discord #highlights channel.

Run by release.yml after "Mark changelog entries released", so every entry the
release shipped carries `released_in == <tag>`. Each of those marked `major`
becomes one plain markdown message (no embed card): `# title`, its description
(or summary), a link to the update page, and its video or photo uploaded as an attachment.
A release with no major entry posts nothing.

An entry with a clip posts it as a video with sound: the relay puts the update's song under the
clip (dp-relay POST <admin>/socials/updates/discord-video), as it does for the other platforms.
The first that loads and fits Discord's upload cap goes: `video` with the song, the smaller feed
clip (`videos.feed`) with the song, `video` as it is, the feed clip as it is, then the photo.

Files are read from the checkout when their URL points into this repo, else downloaded. If the
photo can't be loaded (or is over the cap) the message falls back to carrying the photo URL as
its last line, so it still shows.

Env:
  DISCORD_HIGHLIGHTS_WEBHOOK_URL  #highlights channel webhook (secret). Unset → skip, exit 0.
  DUNGEONTRAIN_RELAY_ADMIN_BASE   Relay admin URL (secret). Set → each post's message id goes to the relay, so
                                  the update page's "Also on" footer links it, and clips get their song there.
                                  Unset → a warning only, and clips go without the song.
  DRY_RUN=1                       Print the payloads (and which file would attach) instead of posting.

Usage:
  python3 scripts/release-notes/notify-highlights.py --tag v0.1192.0
  python3 scripts/release-notes/notify-highlights.py --entry release-albums --tag v0.1192.0

  python3 scripts/release-notes/notify-highlights.py --entry release-albums --tag v0.1192.0 --edit 1234567890

`--entry` posts one entry regardless of its released_in — for re-posting or previewing.
`--edit <message id>` rewrites the text of the post already there instead (its video or photo stays), and posts nothing.
Path honours the CHANGELOG_FILE env override.
"""
import argparse
import http.client
import json
import mimetypes
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid

import changelog_io

UPDATE_PAGE_URL = "https://dungeon.training/update/"
LOGO_URL = "https://raw.githubusercontent.com/bh679/dungeon-train-mc/main/src/main/resources/logo.png"
CONTENT_LIMIT = 2000  # Discord message content cap
RELAY_ENVS = ("DUNGEONTRAIN_RELAY_ADMIN_BASE", "DUNGEONTRAIN_RELAY_ADMIN_URL")
SNOWFLAKE = re.compile(r"^\d{5,25}$")
ATTACHMENT_LIMIT = 10 * 1024 * 1024  # Discord's default per-file upload cap for webhooks
SOUND_TIMEOUT_S = 150  # the relay fetches the clip and mixes its sound (60 s at most)
USER_AGENT = "DiscordBot (https://github.com/bh679/dungeon-train-mc, 1)"  # Python-urllib is blocked
REPO_RAW_PREFIX = "https://raw.githubusercontent.com/bh679/dungeon-train-mc/"
REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def majors_for(entries: list[dict], tag: str) -> list[dict]:
    return [e for e in entries if e.get("major") and e.get("released_in") == tag]


def _truncate(text: str, limit: int) -> str:
    return text if len(text) <= limit else text[: limit - 1].rstrip() + "…"


def _image_url(entry: dict) -> str:
    return (entry.get("image") or "").strip()


def build_content(entry: dict, tag: str, with_image_link: bool = False) -> str:
    """The message as plain Discord markdown: `# title`, the description, then a link to the
    update page (angle brackets stop it unfurling). The photo travels as an attachment; only when
    it couldn't be loaded does `with_image_link` put its URL last so Discord unfurls it instead.
    The description is trimmed so the whole message fits Discord's cap."""
    head = f"# {entry['title']}"
    tail = [f"[Read the full update](<{UPDATE_PAGE_URL}#{tag}>)"]
    image = _image_url(entry)
    if with_image_link and image:
        tail.append(image)
    tail_text = "\n".join(tail)
    room = CONTENT_LIMIT - len(head) - len(tail_text) - len("\n\n") * 2
    body = (entry.get("description") or entry.get("summary") or "").strip()
    return "\n\n".join(p for p in (head, _truncate(body, room), tail_text) if p)


def build_payload(entry: dict, tag: str, with_image_link: bool = False) -> dict:
    return {
        "username": "Dungeon Train",
        "avatar_url": LOGO_URL,
        "content": build_content(entry, tag, with_image_link),
        "allowed_mentions": {"parse": []},
    }


def attachment_filename(url: str) -> str:
    """The URL's basename, limited to characters Discord keeps as-is (its extension decides how
    the attachment renders — a .gif stays animated)."""
    name = os.path.basename(urllib.parse.urlparse(url).path)
    name = re.sub(r"[^A-Za-z0-9._-]", "_", name)
    return name or "image"


def _local_repo_path(url: str) -> str | None:
    """`<repo root>/<path>` for a raw.githubusercontent URL into this repo, if that file exists."""
    if not url.startswith(REPO_RAW_PREFIX):
        return None
    rest = urllib.parse.urlparse(url).path.split("/", 4)  # ['', owner, repo, ref, path]
    if len(rest) < 5 or not rest[4]:
        return None
    path = os.path.normpath(os.path.join(REPO_ROOT, urllib.parse.unquote(rest[4])))
    if not path.startswith(REPO_ROOT + os.sep) or not os.path.isfile(path):
        return None
    return path


def _read_capped(stream, limit: int) -> bytes | None:
    data = stream.read(limit + 1)
    return None if len(data) > limit else data


def clip_urls(entry: dict) -> list[str]:
    """The entry's clips to try, in order: the widescreen `video`, then the smaller feed clip."""
    urls = [entry.get("video"), (entry.get("videos") or {}).get("feed")]
    return list(dict.fromkeys(u.strip() for u in urls if isinstance(u, str) and u.strip()))


def load_with_song(entry: dict, url: str, limit: int = ATTACHMENT_LIMIT) -> tuple[str, bytes] | None:
    """(filename, bytes) of the clip with the update's song under it, made by the relay, or None (with a warning).
    Never prints the admin URL."""
    base = relay_admin_base()
    if not base:
        print("::warning::no relay admin URL; the clip goes without its song.")
        return None
    body = json.dumps({"entryId": entry_id_of(entry), "video": url, "tags": entry.get("tags") or []}).encode("utf-8")
    req = urllib.request.Request(
        f"{base}/socials/updates/discord-video", data=body, method="POST",
        headers={"Content-Type": "application/json", "User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=SOUND_TIMEOUT_S) as resp:
            data = _read_capped(resp, limit)
    except urllib.error.HTTPError as err:
        # str(err) carries the URL, and so the admin capability: the status only.
        print(f"::warning::relay gave no song for {attachment_filename(url)}: HTTP {err.code}")
        return None
    except (OSError, http.client.HTTPException) as err:
        print(f"::warning::couldn't get the song for {attachment_filename(url)}: {type(err).__name__}")
        return None
    if data is None:
        print(f"::warning::{attachment_filename(url)} with its song is over {limit} bytes.")
        return None
    if data[4:8] != b"ftyp":
        print(f"::warning::the relay's answer for {attachment_filename(url)} isn't an MP4.")
        return None
    return attachment_filename(url), data


def load_video(entry: dict) -> tuple[str, bytes] | None:
    """The entry's clip to attach: with its song when the relay can, else as it is; None when there is none that fits."""
    urls = clip_urls(entry)
    for url in urls:
        loaded = load_with_song(entry, url)
        if loaded:
            return loaded
    for url in urls:
        loaded = load_image(url, what="clip", instead="trying the next file")
        if loaded:
            return loaded
    return None


def load_image(url: str, limit: int = ATTACHMENT_LIMIT, what: str = "photo",
               instead: str = "posting its link instead") -> tuple[str, bytes] | None:
    """(filename, bytes) for the entry's photo (or clip), or None (with a warning) if it can't be attached."""
    if not url:
        return None
    try:
        local = _local_repo_path(url)
        if local:
            with open(local, "rb") as f:
                data = _read_capped(f, limit)
        else:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=30) as resp:
                data = _read_capped(resp, limit)
    except (OSError, ValueError) as err:  # URLError/HTTPError are OSErrors
        print(f"::warning::couldn't load {what} {url} ({err}) — {instead}.")
        return None
    if data is None:
        print(f"::warning::{what} {url} is over {limit} bytes — {instead}.")
        return None
    return attachment_filename(url), data


def build_multipart(payload: dict, filename: str, data: bytes) -> tuple[bytes, str]:
    """A webhook body carrying `payload` plus one file: Discord's `payload_json` + `files[0]`
    form, with `attachments[0]` naming it. Returns (body, content type)."""
    boundary = f"----dungeontrain{uuid.uuid4().hex}"
    full = {**payload, "attachments": [{"id": 0, "filename": filename}]}
    mime = mimetypes.guess_type(filename)[0] or "application/octet-stream"
    parts = [
        f"--{boundary}\r\n"
        'Content-Disposition: form-data; name="payload_json"\r\n'
        "Content-Type: application/json\r\n\r\n".encode("utf-8")
        + json.dumps(full).encode("utf-8")
        + b"\r\n",
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="files[0]"; filename="{filename}"\r\n'
        f"Content-Type: {mime}\r\n\r\n".encode("utf-8")
        + data
        + b"\r\n",
        f"--{boundary}--\r\n".encode("utf-8"),
    ]
    return b"".join(parts), f"multipart/form-data; boundary={boundary}"


def with_wait(webhook: str) -> str:
    """`?wait=true` on the webhook, so Discord answers with the message it made (its id and channel)."""
    return webhook + ("&" if "?" in webhook else "?") + "wait=true"


def post(webhook: str, payload: dict, attachment: tuple[str, bytes] | None = None) -> dict:
    """Post and return Discord's message object ({} if it sent none)."""
    if attachment:
        body, content_type = build_multipart(payload, *attachment)
    else:
        body, content_type = json.dumps(payload).encode("utf-8"), "application/json"
    req = urllib.request.Request(
        with_wait(webhook),
        data=body,
        headers={"Content-Type": content_type, "User-Agent": USER_AGENT},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        raw = resp.read()
    try:
        message = json.loads(raw.decode("utf-8")) if raw else {}
    except ValueError:
        return {}
    return message if isinstance(message, dict) else {}


def edit_url(webhook: str, message_id: str) -> str:
    """Discord's address for one message this webhook posted."""
    base, _, query = webhook.partition("?")
    return f"{base.rstrip('/')}/messages/{message_id}" + (f"?{query}" if query else "")


def edit(webhook: str, message_id: str, entry: dict, tag: str) -> None:
    """Rewrite the text of a post already in the channel. Its attachment is left out of the body, so it stays."""
    body = {"content": build_content(entry, tag), "allowed_mentions": {"parse": []}}
    req = urllib.request.Request(
        edit_url(webhook, message_id),
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json", "User-Agent": USER_AGENT},
        method="PATCH",
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        resp.read()


def relay_admin_base() -> str:
    """The relay admin URL (the RELAY_ADMIN_BASE secret in CI). Never printed."""
    for env in RELAY_ENVS:
        value = os.environ.get(env, "").strip()
        if value:
            return value.rstrip("/")
    return ""


def entry_id_of(entry: dict) -> str:
    return str(entry.get("id") or entry.get("title") or "")[:120]


def report_to_relay(entry: dict, message: dict) -> None:
    """Tell the relay where this update's #highlights post is, for the update page's "Also on" footer
    (dp-relay POST <admin>/socials/updates/discord-post). Never fails the release: warns and moves on."""
    channel_id, message_id = str(message.get("channel_id") or ""), str(message.get("id") or "")
    if not (SNOWFLAKE.match(channel_id) and SNOWFLAKE.match(message_id)):
        print("::warning::Discord sent no message id; the update page won't link this post.")
        return
    base = relay_admin_base()
    if not base:
        print("::warning::no relay admin URL; the update page won't link this #highlights post.")
        return
    entry_id = entry_id_of(entry)
    body = json.dumps({"entryId": entry_id, "channelId": channel_id, "messageId": message_id}).encode("utf-8")
    req = urllib.request.Request(
        f"{base}/socials/updates/discord-post", data=body, method="POST",
        headers={"Content-Type": "application/json", "Accept": "application/json", "User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            resp.read()
        print(f"  ↳ the update page links '{entry_id}' to it")
    except urllib.error.HTTPError as err:
        # str(err) carries the URL, and so the admin capability: the status only.
        print(f"::warning::relay refused the #highlights link: HTTP {err.code}")
    except (urllib.error.URLError, OSError) as err:
        print(f"::warning::couldn't reach the relay for the #highlights link: {getattr(err, 'reason', err)}")


def dry_run_preview(entry: dict, tag: str) -> dict:
    """What would be posted, without touching the network: the payload and the file it attaches (a clip goes
    with its song, or a later one in load_video's order when it can't)."""
    preview = build_payload(entry, tag)
    clips = clip_urls(entry)
    source = clips[0] if clips else _image_url(entry)
    if source:
        preview["attachment"] = {"filename": attachment_filename(source), "source": source}
    return preview


def post_entry(webhook: str, entry: dict, tag: str) -> dict:
    attachment = load_video(entry) or load_image(_image_url(entry))
    with_link = attachment is None and bool(_image_url(entry))
    return post(webhook, build_payload(entry, tag, with_image_link=with_link), attachment)


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description="Post major releases to Discord #highlights.")
    p.add_argument("--tag", required=True, help="The release tag, e.g. v0.1192.0")
    p.add_argument("--entry", default=None, help="Post this entry id instead of the tag's majors.")
    p.add_argument("--edit", default=None, metavar="MESSAGE_ID",
                   help="Rewrite this #highlights message with --entry's text instead of posting.")
    args = p.parse_args(argv)
    if args.edit is not None and not (args.entry and SNOWFLAKE.match(args.edit)):
        print("::error::--edit needs --entry and a Discord message id", file=sys.stderr)
        return 1

    entries = changelog_io.load_changelog()["entries"]
    if args.entry:
        entry = changelog_io.find_entry(entries, args.entry)
        if entry is None:
            print(f"::error::no changelog entry with id '{args.entry}'", file=sys.stderr)
            return 1
        targets = [entry]
    else:
        targets = majors_for(entries, args.tag)
    if not targets:
        print(f"No major release in {args.tag}; nothing to post to #highlights.")
        return 0

    if os.environ.get("DRY_RUN") == "1":
        print(json.dumps([dry_run_preview(e, args.tag) for e in targets], indent=2, ensure_ascii=False))
        return 0
    webhook = os.environ.get("DISCORD_HIGHLIGHTS_WEBHOOK_URL", "").strip()
    if not webhook:
        print("::warning::DISCORD_HIGHLIGHTS_WEBHOOK_URL not set — skipping #highlights post.")
        return 0
    try:
        if args.edit:
            edit(webhook, args.edit, targets[0], args.tag)
            print(f"✓ Edited the #highlights post of '{targets[0]['id']}'")
            return 0
        for e in targets:
            message = post_entry(webhook, e, args.tag)
            print(f"✓ Posted '{e['id']}' to #highlights")
            report_to_relay(e, message)
    except urllib.error.HTTPError as err:
        print(f"::error::#highlights post failed: HTTP {err.code}", file=sys.stderr)
        return 1
    except urllib.error.URLError as err:
        print(f"::error::#highlights post failed: {err.reason}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
