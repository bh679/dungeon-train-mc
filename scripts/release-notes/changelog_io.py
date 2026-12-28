#!/usr/bin/env python3
"""Shared helpers for the per-version changelog ledger.

The ledger records one curated entry per Gate-3 merge, in two places:
released entries in `.github/release-notes/changelog.json`, and each
unreleased entry in its own file under `.github/release-notes/unreleased/`.
A PR adds a new file rather than editing the shared one, so open PRs never
conflict with each other or with a release marking entries released (a
conflicting PR gets no CI run on GitHub). load_changelog / save_changelog
present and accept the merged view, so callers see one `entries` list. The agent appends entries during Gate 3 (append-entry.py),
renders the unreleased set for confirmation before a release (render-unreleased.py),
and `release.yml` marks shipped entries released on a successful real release
(mark-released.py). This module is the single source of truth for reading,
writing, and transforming that ledger so the three entrypoints stay thin.

Inclusion in a release is governed by the per-entry `released` flag, never by
comparing version numbers — an entry's version is computed when it is logged
and main can move before it merges, so a version boundary would misplace
entries merged around a release. The `version` field is kept as
descriptive metadata and for grouping in the rendered notes.

Public surface:
  read_json / write_json — JSON I/O matching the auto-release convention
      (indent=2, explicit trailing newline, no sort_keys).
  parse_semver(s) — strict X.Y.Z parse, returns (int,int,int) or None.
  read_mod_version() — read mod_version from gradle.properties or None.
  compute_release_version(current) — the version this merge ships as, applying
      the SAME rule as version-bump.yml (MINOR+1).
  load_changelog / save_changelog — read/write the merged ledger view
      (changelog.json + unreleased/<id>.json); save splits it back.
  find_entry / make_entry / append_entry — entry construction (immutable).
  normalise_tags(type, tags) — type-derived tag + topical tags, canonical order.
  TAG_GUIDE / render_tag_guide() — the per-tag question the agent answers when tagging.
  unreleased_entries / mark_all_released / mark_released — the released-flag boundary.
  render_markdown(entries) — player-facing Markdown: major releases first,
      then a tag-count line, then entries grouped by version desc.
  validate_major_fields / with_major — a major release's description + photo
    (and its milestone / notable sub-flags).
  write_github_output(**kv) — append step outputs to $GITHUB_OUTPUT.

Env overrides (mirror scripts/auto-release for testability):
  CHANGELOG_FILE          default: .github/release-notes/changelog.json
  CHANGELOG_ENTRIES_DIR   default: unreleased/ beside the changelog file
  GRADLE_PROPERTIES_FILE  default: gradle.properties
"""
import json
import os
import re
import sys
from datetime import datetime, timezone
from typing import Any

CHANGELOG_FILE = os.environ.get(
    "CHANGELOG_FILE", ".github/release-notes/changelog.json"
)
GRADLE_PROPERTIES_FILE = os.environ.get("GRADLE_PROPERTIES_FILE", "gradle.properties")

# Entry ids double as unreleased/<id>.json file names; mirrors the schema pattern.
ENTRY_ID_RE = re.compile(r"^[a-z0-9][a-z0-9_-]*$")

# Conventional-commit types accepted on an entry. feat/fix/content are the ones
# that usually matter to players; the rest are allowed so the ledger can record
# any merge without rejecting it.
VALID_TYPES = (
    "feat",
    "fix",
    "content",
    "perf",
    "refactor",
    "chore",
    "docs",
    "ci",
    "test",
)

# Player-facing tags the Versions page filters by. Order here is display order
# and the canonical order tags are stored in. Keep in sync with the schema enum
# and the client's ChangelogTag enum.
VALID_TAGS = (
    "feature",
    "content",
    "fix",
    "performance",
    "editor",
    "multiplayer",
    "community",
    "translations",
    "compatibility",
    "train",
    "world",
    "mobs",
    "loot",
    "books",
    "advancements",
    "ui",
    "balance",
    "internal",
)

# Player-reported issues an entry can say it addresses (the optional "addresses" field).
# The in-game bug-report response reads these to tell a player who reports one of these
# issues that a newer release already fixes it. Keep in sync with the schema enum and the
# client's BugIssue enum.
VALID_ISSUES = (
    "lag",
    "train_vanished",
)

# The tag an entry always carries by virtue of its conventional-commit type.
# Non-player-facing types (chore/ci/refactor/docs/test) derive "internal" —
# Behind the Scenes — so no entry is ever untagged.
TYPE_TAGS = {
    "feat": "feature",
    "fix": "fix",
    "content": "content",
    "perf": "performance",
    "chore": "internal",
    "ci": "internal",
    "refactor": "internal",
    "docs": "internal",
    "test": "internal",
}


# Topical tags are chosen by the agent writing the entry, from the diff and
# intent it has in hand at Gate 3 — not by a keyword filter over the prose.
# One question per tag; the answer is about what the change *is*, not what its
# summary happens to mention ("rides the train", "other players' books" and
# "server owners can…" are narration, not subjects). Rendered by
# `append-entry.py --tag-guide` and quoted in the release-notes README.
TAG_GUIDE: dict[str, str] = {
    "performance": "Does it make the game faster, smoother, or lighter on memory (lag, stutter, freezes, leaks)? Automatic for type perf.",
    "editor": "Is it about the builder / editor — templates, stages, parts, the X menu, the workshop, or how builds are authored?",
    "multiplayer": "Does it change behaviour that only exists with other players on a server (sync, joining, per-player state, server-side rules)?",
    "community": "Is it about relay-backed shared content — shared carriages and books, leaderboards, credits, videos, menu chat, Discord?",
    "translations": "Is it a locale addition or an i18n/text-localisation fix?",
    "compatibility": "Is it about coexisting with something external — shaders, Distant Horizons, Sable, companion mods, the modpack, NeoForge/MC versions?",
    "train": "Is it about the train itself — carriages, flatbeds, tracks, the engine, dimensional carriages, how the train moves or is assembled?",
    "world": "Is it about the world around the train — worldgen, biomes, bands (Nether/End/upside-down), terrain, tunnels and bridges?",
    "mobs": "Is it about creatures — echoes, villagers, hostiles, animals, spawning, AI, drops?",
    "loot": "Is it about what players find or trade — chests, potions, gear, enchantments, shops, brushable loot?",
    "books": "Is it about written content — playerbooks, letters, lecterns, narrative books, the Death Note?",
    "advancements": "Is it about advancements / achievements — new ones, criteria, hints, the advancements screen?",
    "ui": "Is it about a menu, screen, HUD element, popup, tooltip, or keybind the player interacts with?",
    "balance": "Does it change difficulty, weights, rates, or numbers that make the game harder or easier?",
    "internal": "Is it about how the mod is built, released, or maintained — tooling, pipeline, telemetry, sibling-mod plumbing — with little or nothing to see in-game? Automatic for chore/ci/refactor/docs/test.",
}


def render_tag_guide() -> str:
    """The tag guide as text: type-derived tags first, then one line per topical tag."""
    lines = ["Type-derived (automatic): " + ", ".join(f"{t}→{tag}" for t, tag in TYPE_TAGS.items())]
    lines.append("Topical (pass --tag for each that applies; tag what the change is ABOUT, not what its prose mentions):")
    lines.extend(f"  {tag:14} {question}" for tag, question in TAG_GUIDE.items())
    lines.append("None apply? Pass --no-topical-tags to say so explicitly.")
    return "\n".join(lines)


def normalise_tags(entry_type: str, tags: list[str] | None) -> list[str]:
    """The tag list an entry of `entry_type` stores: type-derived tag plus `tags`.

    Deduplicated and ordered by VALID_TAGS so two entries tagged the same way
    serialise identically. Raises ValueError on an unknown tag. Returns a new
    list; the input is never mutated.
    """
    wanted = set(tags or [])
    unknown = sorted(wanted - set(VALID_TAGS))
    if unknown:
        raise ValueError(f"unknown changelog tag(s): {', '.join(unknown)}")
    derived = TYPE_TAGS.get(entry_type)
    if derived is not None:
        wanted = wanted | {derived}
    return [t for t in VALID_TAGS if t in wanted]


def normalise_addresses(addresses: list[str] | None) -> list[str]:
    """Dedupe and order `addresses` by VALID_ISSUES. Raises ValueError on an unknown issue."""
    wanted = set(addresses or [])
    unknown = sorted(wanted - set(VALID_ISSUES))
    if unknown:
        raise ValueError(f"unknown addressed issue(s): {', '.join(unknown)}")
    return [i for i in VALID_ISSUES if i in wanted]


def read_json(path: str) -> Any:
    with open(path) as f:
        return json.load(f)


def write_json(path: str, obj: Any) -> None:
    with open(path, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def parse_semver(s: str) -> tuple[int, int, int] | None:
    if not isinstance(s, str):
        return None
    parts = s.split(".")
    if len(parts) != 3:
        return None
    try:
        return tuple(int(p) for p in parts)  # type: ignore[return-value]
    except ValueError:
        return None


def read_mod_version(path: str | None = None) -> str | None:
    """Return the X.Y.Z value of mod_version in gradle.properties, or None."""
    target = path or GRADLE_PROPERTIES_FILE
    try:
        with open(target) as f:
            for line in f:
                if line.startswith("mod_version="):
                    return line[len("mod_version=") :].strip()
    except FileNotFoundError:
        return None
    return None


def compute_release_version(current: str) -> str:
    """The version a merge of the current branch will ship as.

    Replicates version-bump.yml: a merge bumps main to M.(m+1).0. Feature branches
    leave mod_version alone, so `current` is main's version when the branch was cut
    or last synced; a release version that moves on because main merged something
    else first is fine (`version` is descriptive; release.yml stamps released_in).
    A branch that deliberately bumps mod_version to a MAJOR/MINOR passes --version.
    """
    parsed = parse_semver(current)
    if parsed is None:
        raise ValueError(f"mod_version '{current}' is not a strict X.Y.Z version")
    major, minor, _patch = parsed
    return f"{major}.{minor + 1}.0"


UNRELEASED_DIRNAME = "unreleased"


def entries_dir_for(path: str | None = None) -> str:
    """The unreleased-entry directory paired with the ledger at `path`.

    $CHANGELOG_ENTRIES_DIR wins when `path` is the default ledger; otherwise it is
    `unreleased/` beside the ledger file, so a snapshot or test ledger brings its own.
    """
    env_dir = os.environ.get("CHANGELOG_ENTRIES_DIR")
    if path is None and env_dir:
        return env_dir
    return os.path.join(os.path.dirname(os.path.abspath(path or CHANGELOG_FILE)), UNRELEASED_DIRNAME)


def _entry_file(entries_dir: str, entry_id: str) -> str:
    if not isinstance(entry_id, str) or not ENTRY_ID_RE.match(entry_id):
        raise ValueError(f"changelog entry id {entry_id!r} is not a valid slug")
    return os.path.join(entries_dir, f"{entry_id}.json")


def load_unreleased_files(entries_dir: str) -> list[dict]:
    """Every unreleased/<id>.json entry, ordered by (date, id). [] when the dir is absent."""
    try:
        names = sorted(n for n in os.listdir(entries_dir) if n.endswith(".json"))
    except FileNotFoundError:
        return []
    entries: list[dict] = []
    for name in names:
        path = os.path.join(entries_dir, name)
        entry = read_json(path)
        if not isinstance(entry, dict) or entry.get("id") != name[: -len(".json")]:
            raise ValueError(f"{path}: expected one entry object whose id matches the file name")
        if entry.get("released", False):
            raise ValueError(f"{path}: a released entry belongs in the ledger, not {UNRELEASED_DIRNAME}/")
        entries.append(entry)
    return sorted(entries, key=lambda e: (str(e.get("date", "")), e["id"]))


def load_changelog(path: str | None = None) -> dict:
    """Load the merged ledger: changelog.json's entries, then the unreleased files.

    Returns {'entries': []} when both are absent. Raises ValueError on a malformed
    file or an id present twice.
    """
    target = path or CHANGELOG_FILE
    try:
        data = read_json(target)
    except FileNotFoundError:
        data = {"entries": []}
    if not isinstance(data, dict) or not isinstance(data.get("entries"), list):
        raise ValueError(f"{target}: expected an object with an 'entries' array")
    files = load_unreleased_files(entries_dir_for(path))
    seen = {e.get("id") for e in data["entries"]}
    dupes = sorted(e["id"] for e in files if e["id"] in seen)
    if dupes:
        raise ValueError(f"changelog entry id(s) in both the ledger and {UNRELEASED_DIRNAME}/: {', '.join(dupes)}")
    return {**data, "entries": [*data["entries"], *files]}


def _write_if_changed(path: str, obj: Any) -> None:
    try:
        if read_json(path) == obj:
            return
    except (FileNotFoundError, ValueError):
        pass
    write_json(path, obj)


def save_changelog(data: dict, path: str | None = None) -> None:
    """Write the merged view back: released entries to the ledger file, each
    unreleased entry to unreleased/<id>.json. Unreleased files for ids no longer
    unreleased are removed. Files whose content is unchanged are left untouched.
    """
    target = path or CHANGELOG_FILE
    entries_dir = entries_dir_for(path)
    released = [e for e in data["entries"] if e.get("released", False)]
    unreleased = [e for e in data["entries"] if not e.get("released", False)]
    _write_if_changed(target, {**data, "entries": released})
    wanted = {_entry_file(entries_dir, e["id"]): e for e in unreleased}
    if wanted:
        os.makedirs(entries_dir, exist_ok=True)
    for file_path, entry in wanted.items():
        _write_if_changed(file_path, entry)
    for stale in {os.path.join(entries_dir, e["id"] + ".json") for e in load_unreleased_files(entries_dir)} - set(wanted):
        os.remove(stale)


def write_unreleased_entry(entry: dict, path: str | None = None) -> str:
    """Write one unreleased entry to its own unreleased/<id>.json, touching nothing else.

    What append-entry.py uses, so a PR's diff is one new file. Returns the path.
    """
    file_path = _entry_file(entries_dir_for(path), entry["id"])
    os.makedirs(os.path.dirname(file_path), exist_ok=True)
    write_json(file_path, entry)
    return file_path


def find_entry(entries: list[dict], entry_id: str) -> dict | None:
    for e in entries:
        if e.get("id") == entry_id:
            return e
    return None


def make_entry(
    entry_id: str,
    version: str,
    entry_type: str,
    title: str,
    summary: str,
    date: str,
    highlights: list[str] | None = None,
    pr: int | None = None,
    tags: list[str] | None = None,
    addresses: list[str] | None = None,
) -> dict:
    """Build a normalized, unreleased entry. Keys are inserted in display order."""
    if pr is not None and pr < 1:
        raise ValueError(f"pr must be a real PR number (>= 1), got {pr}")
    entry: dict = {
        "id": entry_id,
        "version": version,
        "type": entry_type,
        "tags": normalise_tags(entry_type, tags),
        "title": title,
        "summary": summary,
        "highlights": list(highlights or []),
    }
    issues = normalise_addresses(addresses)
    if issues:
        entry["addresses"] = issues
    if pr is not None:
        entry["pr"] = pr
    entry["date"] = date
    entry["released"] = False
    entry["released_in"] = None
    entry["released_at"] = None
    return entry


def append_entry(entries: list[dict], entry: dict) -> list[dict]:
    """Return a new entries list with `entry` appended. Raises on duplicate id."""
    if find_entry(entries, entry["id"]) is not None:
        raise ValueError(f"changelog entry id '{entry['id']}' already exists")
    return [*entries, entry]


def unreleased_entries(entries: list[dict]) -> list[dict]:
    return [e for e in entries if not e.get("released", False)]


def mark_all_released(
    entries: list[dict], released_in: str, released_at: str
) -> tuple[list[dict], int]:
    """Return (new entries, count) with every unreleased entry flipped released.

    Immutable: changed entries are fresh dicts; untouched entries are reused.
    """
    return mark_released(entries, None, released_in, released_at)


def mark_released(
    entries: list[dict], ids: set[str] | None, released_in: str, released_at: str
) -> tuple[list[dict], int]:
    """Return (new entries, count) with the unreleased entries in `ids` flipped released.

    `ids` None means every unreleased entry. Entries already released keep their
    stamps, so re-running for the same release is a no-op. Immutable: changed
    entries are fresh dicts; untouched entries are reused.
    """
    new_entries: list[dict] = []
    count = 0
    for e in entries:
        if not e.get("released", False) and (ids is None or e.get("id") in ids):
            new_entries.append(
                {
                    **e,
                    "released": True,
                    "released_in": released_in,
                    "released_at": released_at,
                }
            )
            count += 1
        else:
            new_entries.append(e)
    return new_entries, count


def _render_entry(entry: dict) -> str:
    block: list[str] = []
    title = (entry.get("title") or "").strip()
    if title:
        block.append(f"**{title}**")
    summary = (entry.get("summary") or "").strip()
    if summary:
        block.append(summary)
    highlights = entry.get("highlights") or []
    if highlights:
        block.append("\n".join(f"- {h}" for h in highlights))
    return "\n\n".join(block)


def _render_major(entry: dict) -> str:
    """A major release: heading, photo, then its markdown description.

    Without a description it falls back to the summary plus the highlights
    under "Other significant updates".
    """
    title = (entry.get("title") or "").strip()
    block = [f"# {title}"]
    image = (entry.get("image") or "").strip()
    if image:
        block.append(f"![{title}]({image})")
    description = (entry.get("description") or "").strip()
    if description:
        block.append(description)
        return "\n\n".join(block)
    summary = (entry.get("summary") or "").strip()
    if summary:
        block.append(summary)
    highlights = entry.get("highlights") or []
    if highlights:
        block.append("## Other significant updates")
        block.append("\n".join(f"- {h}" for h in highlights))
    return "\n\n".join(block)


def _plain_https(url: str) -> bool:
    return url.startswith("https://") and not any(c.isspace() for c in url) and len(url) > len("https://")


# The platforms whose captions can't hold links, so a mentioned link shows as the handle there (dp-relay
# socials-update-text.js reads the same field).
MENTION_PLATFORMS = ("instagram", "tiktok")
_HANDLE = re.compile(r"^@[A-Za-z0-9._]{1,30}$")


def validate_mentions(mentions: dict) -> None:
    """Raise ValueError unless `mentions` is {link text: {platform: "@handle"}} with known platforms."""
    if not isinstance(mentions, dict):
        raise ValueError(f"mentions must be an object, got {mentions!r}")
    for text, handles in mentions.items():
        if not str(text).strip():
            raise ValueError("a mention needs the link text it replaces")
        if not isinstance(handles, dict) or not handles:
            raise ValueError(f"mention {text!r} needs at least one platform handle")
        for platform, handle in handles.items():
            if platform not in MENTION_PLATFORMS:
                raise ValueError(f"mention {text!r}: platform must be one of {', '.join(MENTION_PLATFORMS)}, got {platform!r}")
            if not isinstance(handle, str) or not _HANDLE.match(handle):
                raise ValueError(f"mention {text!r}: {platform} handle must look like @name, got {handle!r}")


def mentions_from_args(triples: list[list[str]] | None) -> dict | None:
    """`--mention TEXT PLATFORM HANDLE` triples as {text: {platform: handle}}, or None for none."""
    if not triples:
        return None
    out: dict[str, dict[str, str]] = {}
    for text, platform, handle in triples:
        out[text] = {**out.get(text, {}), platform: handle}
    return out


# A major entry's Bilibili video upload (`bilibili`), pasted by hand from the dp-relay Socials page
# (socials-bilibili.js reads the same field). Limits are Bilibili's upload form's.
BILIBILI_LANGS = ("zh", "en")
BILIBILI_TITLE_MAX = 80
BILIBILI_DESCRIPTION_MAX = 2000
BILIBILI_TAGS_MAX = 10
BILIBILI_TAG_MAX = 20
_LONG_DASH = re.compile(r"[—–]")


def _bilibili_text(field: str, lang: str, value: Any, limit: int) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f"bilibili {field}.{lang} must be non-empty text")
    text = value.strip()
    if len(text) > limit:
        raise ValueError(f"bilibili {field}.{lang} is {len(text)} characters; Bilibili allows {limit}")
    if _LONG_DASH.search(text):
        raise ValueError(f"bilibili {field}.{lang} has a long dash; player-visible text uses none")
    return text


def validate_bilibili(block: Any) -> dict:
    """The cleaned {title, description, tags} block (each {zh, en}); raise ValueError on anything Bilibili refuses."""
    if not isinstance(block, dict) or set(block) != {"title", "description", "tags"}:
        raise ValueError("bilibili must be an object with exactly title, description and tags")
    out: dict[str, dict] = {"title": {}, "description": {}, "tags": {}}
    for field in ("title", "description", "tags"):
        langs = block[field]
        if not isinstance(langs, dict) or set(langs) != set(BILIBILI_LANGS):
            raise ValueError(f"bilibili {field} needs exactly {' and '.join(BILIBILI_LANGS)}")
    for lang in BILIBILI_LANGS:
        out["title"][lang] = _bilibili_text("title", lang, block["title"][lang], BILIBILI_TITLE_MAX)
        out["description"][lang] = _bilibili_text(
            "description", lang, block["description"][lang], BILIBILI_DESCRIPTION_MAX)
        tags = block["tags"][lang]
        if not isinstance(tags, list) or not 1 <= len(tags) <= BILIBILI_TAGS_MAX:
            raise ValueError(f"bilibili tags.{lang} must list 1 to {BILIBILI_TAGS_MAX} tags")
        cleaned = [_bilibili_text("tag", lang, t, BILIBILI_TAG_MAX) for t in tags]
        if len(set(cleaned)) != len(cleaned):
            raise ValueError(f"bilibili tags.{lang} repeats a tag")
        out["tags"][lang] = cleaned
    return out


# The clips a major entry may carry one of each (`videos`): Facebook and Instagram's feed post, a story, TikTok. Each is
# recorded for that post's visible area; a format without one uses the entry's `video`.
VIDEO_FORMATS = ("feed", "story", "tiktok")

# How a major entry's picture sits in the relay's Instagram feed card (`feed`): "crop" fills the 4:5 card and crops the
# picture (the default, also when the field is absent); "fit" shows the whole picture over a blurred copy of itself, as
# the story does. An entry on crop carries no field.
FEED_FITS = ("crop", "fit")


def validate_major_fields(
    description: str | None,
    image: str | None,
    video: str | None = None,
    video_cover: float | None = None,
    mentions: dict | None = None,
    videos: dict | None = None,
    loop: str | None = None,
    feed: str | None = None,
) -> None:
    """Raise ValueError for a blank description, an image, video or loop that is not a plain https URL (the video
    and loop an .mp4), a `videos` format other than feed / story / tiktok or a clip there that is not one, a negative video
    cover time, a `feed` other than crop / fit, or malformed mentions."""
    if description is not None and not description.strip():
        raise ValueError("major description must not be blank")
    if image is not None and not _plain_https(image):
        raise ValueError(f"major image must be an https:// URL with no spaces, got {image!r}")
    if video is not None and not (_plain_https(video) and video.lower().endswith(".mp4")):
        raise ValueError(f"major video must be an https:// URL of an .mp4 with no spaces, got {video!r}")
    if loop is not None and not (_plain_https(loop) and loop.lower().endswith(".mp4")):
        raise ValueError(f"major loop must be an https:// URL of an .mp4 with no spaces, got {loop!r}")
    for fmt, url in (videos or {}).items():
        if fmt not in VIDEO_FORMATS:
            raise ValueError(f"videos format must be one of {', '.join(VIDEO_FORMATS)}, got {fmt!r}")
        if not (isinstance(url, str) and _plain_https(url) and url.lower().endswith(".mp4")):
            raise ValueError(f"{fmt} video must be an https:// URL of an .mp4 with no spaces, got {url!r}")
    if video_cover is not None and not (isinstance(video_cover, (int, float)) and video_cover >= 0):
        raise ValueError(f"video cover must be a time in seconds, 0 or more, got {video_cover!r}")
    if feed is not None and feed not in FEED_FITS:
        raise ValueError(f"feed must be one of {', '.join(FEED_FITS)}, got {feed!r}")
    if mentions is not None:
        validate_mentions(mentions)


# A clip's captions (`video_captions`): words shown in the title's place in the social videos, each until its second;
# the title follows the last. The same limits as dp-relay's socials-updates.js clipCaptions, which ignores a bad list.
MAX_CAPTIONS, MAX_CAPTION_LENGTH = 12, 60


def validate_captions(captions: list) -> None:
    """Raise ValueError unless `captions` is [{"until": seconds, "text": words}] with rising times and no long dashes."""
    if not isinstance(captions, list) or not 1 <= len(captions) <= MAX_CAPTIONS:
        raise ValueError(f"video captions must be a list of 1 to {MAX_CAPTIONS}")
    last = 0
    for c in captions:
        until, text = c.get("until"), c.get("text")
        if isinstance(until, bool) or not isinstance(until, (int, float)) or until <= last:
            raise ValueError(f"each video caption must end later than the one before it, got {until!r}")
        if not isinstance(text, str) or not text.strip() or len(text) > MAX_CAPTION_LENGTH or "—" in text or "–" in text:
            raise ValueError(f"a video caption must be 1 to {MAX_CAPTION_LENGTH} letters with no long dash, got {text!r}")
        last = until


def with_major(
    entry: dict,
    description: str | None = None,
    image: str | None = None,
    clear_image: bool = False,
    milestone: bool | None = None,
    notable: bool | None = None,
    video: str | None = None,
    clear_video: bool = False,
    video_cover: float | None = None,
    mentions: dict | None = None,
    clear_mentions: bool = False,
    videos: dict | None = None,
    loop: str | None = None,
    clear_loop: bool = False,
    feed: str | None = None,
    video_captions: list | None = None,
) -> dict:
    """Return a copy of `entry` marked as a major release.

    `description` / `image` replace the current values when given; `clear_image`
    drops the photo; `milestone` True/False sets or drops the milestone flag (a
    moment, not an update — the update page labels it "Milestone"); `notable`
    True/False sets or drops the notable flag (the middle tier: a smaller
    "Notable update" card on the update page). An entry is never both a
    milestone and notable. `video` (an .mp4 with sound) replaces the clip the
    social posts are built from and `video_cover` the second of its cover frame;
    `videos` ({feed|story|tiktok: .mp4}) sets a clip per format, merged over the
    entry's own (a format without one uses `video`); `video_captions` replaces the words shown over them before the
    title (see validate_captions); `clear_video` drops them all. `loop` (a silent .mp4 of an
    animated `image`, made by gif-to-loop.sh) is what the website shows in place of that GIF, many times lighter;
    `clear_loop` drops it. `feed` "fit" makes the Instagram feed card show the whole picture over a blurred copy;
    "crop" (the default) drops the field. `mentions` ({link text: {platform: "@handle"}}) is
    merged over the entry's own, per link text; `clear_mentions` drops them first.
    Raises ValueError (see validate_major_fields), and for a cover time with no video.
    """
    validate_major_fields(description, image, video, video_cover, mentions, videos, loop, feed)
    if video_captions is not None:
        validate_captions(video_captions)
    out = {
        k: v for k, v in entry.items()
        if not (clear_image and k == "image")
        and not (clear_video and k in ("video", "videos", "video_cover", "video_captions"))
        and not (clear_mentions and k == "mentions")
        and not (clear_loop and k == "loop")
        and not (feed == "crop" and k == "feed")
        and not (milestone is False and k == "milestone")
        and not (notable is False and k == "notable")
    }
    out["major"] = True
    if milestone:
        out["milestone"] = True
    if notable:
        out["notable"] = True
    if out.get("milestone") and out.get("notable"):
        raise ValueError("an entry can't be both a milestone and a notable update")
    if description is not None:
        out["description"] = description.strip()
    if image is not None:
        out["image"] = image
    if video is not None:
        out["video"] = video
    if loop is not None:
        out["loop"] = loop
    if feed == "fit":
        out["feed"] = "fit"
    if video_cover is not None:
        out["video_cover"] = video_cover
    if video_captions is not None:
        out["video_captions"] = [dict(c) for c in video_captions]
    if videos:
        out["videos"] = {**out.get("videos", {}), **videos}
    if mentions:
        merged = {k: dict(v) for k, v in out.get("mentions", {}).items()}
        for text, handles in mentions.items():
            merged[text] = {**merged.get(text, {}), **handles}
        out["mentions"] = merged
    if "video_cover" in out and "video" not in out and "videos" not in out:
        raise ValueError("a video cover time needs a video")
    if "video_captions" in out and "video" not in out and "videos" not in out:
        raise ValueError("video captions need a video")
    return out


# Display labels for the tag-count line that opens the rendered notes. Mirrors
# the client's en_us lang strings for the same tags.
TAG_LABELS = {
    "feature": "New Feature",
    "content": "New Content",
    "fix": "Bug Fix",
    "performance": "Performance",
    "editor": "Editor",
    "multiplayer": "Multiplayer",
    "community": "Community",
    "translations": "Translations",
    "compatibility": "Compatibility",
    "train": "Train",
    "world": "World",
    "mobs": "Mobs",
    "loot": "Loot",
    "books": "Books",
    "advancements": "Advancements",
    "ui": "Menus & UI",
    "balance": "Balance",
    "internal": "Behind the Scenes",
}


def tag_counts(entries: list[dict]) -> list[tuple[str, int]]:
    """(tag, count) over `entries`, most to least (ties in VALID_TAGS order);
    tags with none omitted."""
    counts: dict[str, int] = {}
    for e in entries:
        for t in e.get("tags") or []:
            counts[t] = counts.get(t, 0) + 1
    ordered = [t for t in VALID_TAGS if t in counts]
    return sorted(((t, counts[t]) for t in ordered), key=lambda tc: -tc[1])


def render_tag_line(entries: list[dict]) -> str:
    """"**New Feature ×3 · Bug Fix ×2**" — what a release is made of, at a glance.

    Leads the rendered notes so Discord's embed (the first ~500 characters of
    the release body) opens with it. Empty when nothing is tagged.
    """
    counts = tag_counts(entries)
    if not counts:
        return ""
    return "**" + " · ".join(f"{TAG_LABELS.get(t, t)} ×{n}" for t, n in counts) + "**"


def render_markdown(entries: list[dict]) -> str:
    """Render entries as player-facing Markdown: a tag-count line, then the
    entries grouped by version (desc).

    Returns "" when there are no entries (so a release with nothing logged
    simply falls back to the workflow's generate-notes path).
    """
    if not entries:
        return ""
    # Full majors headline; notable updates (the middle tier) follow them.
    majors = sorted((e for e in entries if e.get("major")), key=lambda e: bool(e.get("notable")))
    entries = [e for e in entries if not e.get("major")]
    sections: list[str] = [_render_major(e) for e in majors]
    groups: dict[str, list[dict]] = {}
    for e in entries:
        groups.setdefault(e.get("version", ""), []).append(e)
    ordered_versions = sorted(
        groups, key=lambda v: parse_semver(v) or (-1, -1, -1), reverse=True
    )
    tag_line = render_tag_line(entries)
    if tag_line:
        sections.append(tag_line)
    for version in ordered_versions:
        body = "\n\n".join(_render_entry(e) for e in groups[version])
        sections.append(f"### {version}\n\n{body}")
    return "\n\n".join(sections) + "\n"


def utc_today() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%d")


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def write_github_output(**kv: Any) -> None:
    """Append key=value pairs to $GITHUB_OUTPUT (and echo them) for the workflow."""
    gh_out = os.environ.get("GITHUB_OUTPUT")
    fh = open(gh_out, "a") if gh_out else None
    try:
        for k, v in kv.items():
            line = f"{k}={v}"
            print(line)
            if fh:
                fh.write(line + "\n")
    finally:
        if fh:
            fh.close()
