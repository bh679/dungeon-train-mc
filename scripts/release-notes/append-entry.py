#!/usr/bin/env python3
"""Append one curated entry to the changelog ledger (Gate-3 merge step).

Run by the agent on the feature branch during Gate 3, before merging, so the
entry lands in the PR diff and squash-merges atomically. It writes one new file,
`.github/release-notes/unreleased/<id>.json`, and nothing else, so two PRs (or a
PR and a release) never conflict over the ledger. The shipped version is
computed from gradle.properties using the same rule as version-bump.yml, but the
logged `version` is a provisional guess; version-bump.yml restamps it with the
bump the merge really gets (restamp-merged.py), since other PRs may merge first.

Usage:
  python3 scripts/release-notes/append-entry.py \
    --id toolsmith-shop-carriage \
    --type feat \
    --title "Toolsmith shop carriage + armorer loot rebalance" \
    --summary "A toolsmith shop carriage now rides the train, trading tools…" \
    --highlight "New toolsmith shop carriage" \
    --highlight "Rebalanced armorer chest loot" \
    --tag train --tag loot --tag balance \
    --pr 360

Tags: the type-derived tag (feat→feature, fix→fix, content→content,
perf→performance, chore/ci/refactor/docs/test→internal) is added automatically. Topical tags are the agent's call,
made from the diff and intent it holds at Gate 3 — there is no keyword fallback.
A tag decision is mandatory: pass --tag for each topical tag that applies
(editor, multiplayer, community, translations, compatibility, train, world, mobs,
loot, books, advancements, ui, balance, internal), or --no-topical-tags to state that only
the type-derived tag applies. `--tag-guide` prints the question to answer for
each tag. The Versions page filters release notes by these.

Addresses: if the change fixes or improves a player-reported issue the in-game
bug report offers (lag, train_vanished), pass --addresses for each. A player who
reports that issue on an older version is then told this release addresses it.
Leave it off when the change does not target one of those issues.

Optional:
  --addresses ISSUE Player-reported issue this fixes (repeatable): lag, train_vanished.
  --version X.Y.Z   Override the computed version (rarely needed).
  --major           Major release: leads the release notes and gets the headline
                    card on the web update page. With it:
  --description-file PATH  Markdown description (replaces summary + highlights).
  --image URL       https:// URL of the release photo.
  --video URL       https:// URL of an .mp4 clip with sound: the social posts' videos
                    are built from it (its sound kept) instead of the photo.
  --video-cover S   The second of the clip whose frame is the posts' cover (default 0.5).
  --video-feed / --video-story / --video-tiktok URL  A clip recorded for that post's
                    visible area (Facebook and Instagram's feed, a story, TikTok);
                    a format without one uses --video.
  --mention TEXT PLATFORM HANDLE  A description link whose text is TEXT shows as
                    HANDLE (@name) in that platform's caption (instagram, tiktok).
  --notable         The middle tier: a major that the web update page shows as a
                    smaller "Notable update" card (milestone-sized). Implies --major.
  Attach or change these later with set-major.py.

Paths honour CHANGELOG_FILE / GRADLE_PROPERTIES_FILE env overrides.
"""
import argparse
import os
import sys

import changelog_io


def positive_int(value: str) -> int:
    """argparse type for --pr: the schema requires pr >= 1, so 0 / negatives never reach the ledger."""
    try:
        n = int(value)
    except ValueError:
        raise argparse.ArgumentTypeError(f"'{value}' is not an integer")
    if n < 1:
        raise argparse.ArgumentTypeError(
            f"must be a real PR number (>= 1), got {n}; omit --pr if the PR number isn't known yet"
        )
    return n


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    p = argparse.ArgumentParser(description="Append a changelog ledger entry.")
    p.add_argument(
        "--tag-guide",
        action="store_true",
        help="Print the per-tag question to answer when choosing --tag, then exit.",
    )
    p.add_argument("--id", help="Unique slug, e.g. toolsmith-shop-carriage")
    p.add_argument("--type", choices=changelog_io.VALID_TYPES)
    p.add_argument("--title", help="Short headline.")
    p.add_argument("--summary", help="Player-facing prose.")
    p.add_argument(
        "--highlight",
        action="append",
        default=[],
        dest="highlights",
        help="A bullet point (repeatable).",
    )
    p.add_argument(
        "--tag",
        action="append",
        default=[],
        dest="tags",
        choices=changelog_io.VALID_TAGS,
        metavar="TAG",
        help="A topical tag (repeatable). One of: " + ", ".join(changelog_io.VALID_TAGS)
        + ". The type-derived tag is always added.",
    )
    p.add_argument(
        "--no-topical-tags",
        action="store_true",
        help="Explicitly state that no topical tag applies (only the type-derived tag).",
    )
    p.add_argument(
        "--addresses",
        action="append",
        default=[],
        dest="addresses",
        choices=changelog_io.VALID_ISSUES,
        metavar="ISSUE",
        help="A player-reported issue this change fixes (repeatable). One of: "
        + ", ".join(changelog_io.VALID_ISSUES) + ".",
    )
    p.add_argument("--pr", type=positive_int, default=None, help="PR number (optional).")
    p.add_argument(
        "--major",
        action="store_true",
        help="Major release: renders first in the release notes and the Discord post, "
        "and as the headline card on the web update page.",
    )
    p.add_argument(
        "--notable",
        action="store_true",
        help="Notable update (between major and minor): implies --major, but the web update "
        "page shows it as a smaller 'Notable update' card.",
    )
    p.add_argument(
        "--description-file",
        default=None,
        help="Major release only: markdown file whose text becomes the release description.",
    )
    p.add_argument(
        "--image",
        default=None,
        help="Major release only: https:// URL of the release photo.",
    )
    p.add_argument(
        "--video",
        default=None,
        help="Major release only: https:// URL of an .mp4 clip with sound for the social posts.",
    )
    p.add_argument(
        "--mention",
        nargs=3,
        action="append",
        default=None,
        metavar=("TEXT", "PLATFORM", "HANDLE"),
        help="Major release only: a description link whose text is TEXT shows as HANDLE (@name) in that "
        "PLATFORM's caption (instagram or tiktok). Repeat for each.",
    )
    for fmt in changelog_io.VIDEO_FORMATS:
        p.add_argument(
            f"--video-{fmt}",
            default=None,
            help=f"Major release only: https:// URL of an .mp4 clip recorded for the {fmt} post's visible area.",
        )
    p.add_argument(
        "--video-cover",
        type=float,
        default=None,
        help="Major release only, with --video: the second of the clip whose frame is the cover.",
    )
    p.add_argument(
        "--version",
        default=None,
        help="Override the computed ship version (X.Y.Z).",
    )
    return p.parse_args(argv)


def read_text(path: str) -> str:
    with open(path, encoding="utf-8") as f:
        return f.read()


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)

    if args.tag_guide:
        print(changelog_io.render_tag_guide())
        return 0

    missing = [f for f in ("id", "type", "title", "summary") if getattr(args, f) is None]
    if missing:
        print(
            "::error::missing required argument(s): " + ", ".join(f"--{f}" for f in missing),
            file=sys.stderr,
        )
        return 1

    if args.tags and args.no_topical_tags:
        print("::error::--no-topical-tags contradicts --tag", file=sys.stderr)
        return 1
    if not args.tags and not args.no_topical_tags:
        print(
            "::error::no tag decision: pass --tag for each topical tag that applies, "
            "or --no-topical-tags if none do.\n" + changelog_io.render_tag_guide(),
            file=sys.stderr,
        )
        return 1

    if args.version is not None:
        if changelog_io.parse_semver(args.version) is None:
            print(
                f"::error::--version '{args.version}' is not a strict X.Y.Z version",
                file=sys.stderr,
            )
            return 1
        version = args.version
    else:
        current = changelog_io.read_mod_version()
        if current is None:
            print(
                "::error::could not read mod_version from gradle.properties "
                "(pass --version to override)",
                file=sys.stderr,
            )
            return 1
        try:
            version = changelog_io.compute_release_version(current)
        except ValueError as e:
            print(f"::error::{e}", file=sys.stderr)
            return 1

    data = changelog_io.load_changelog()
    entry = changelog_io.make_entry(
        entry_id=args.id,
        version=version,
        entry_type=args.type,
        title=args.title,
        summary=args.summary,
        date=changelog_io.utc_today(),
        highlights=args.highlights,
        pr=args.pr,
        addresses=args.addresses,
        tags=args.tags,
    )
    if args.notable:
        args.major = True
    videos = {f: getattr(args, f"video_{f}") for f in changelog_io.VIDEO_FORMATS if getattr(args, f"video_{f}")}
    if (args.description_file or args.image or args.video or videos or args.video_cover is not None or args.mention) and not args.major:
        print("::error::--description-file / --image / --video / --video-<format> / --mention need --major", file=sys.stderr)
        return 1
    if args.major:
        try:
            description = read_text(args.description_file) if args.description_file else None
            entry = changelog_io.with_major(
                entry, description=description, image=args.image, notable=args.notable or None,
                video=args.video, video_cover=args.video_cover, videos=videos or None,
                mentions=changelog_io.mentions_from_args(args.mention),
            )
        except (OSError, ValueError) as e:
            print(f"::error::{e}", file=sys.stderr)
            return 1
    try:
        new_entries = changelog_io.append_entry(data["entries"], entry)
    except ValueError as e:
        print(f"::error::{e}", file=sys.stderr)
        return 1

    try:
        written = changelog_io.write_unreleased_entry(entry)
    except ValueError as e:
        print(f"::error::{e}", file=sys.stderr)
        return 1
    print(
        f"Logged changelog entry '{args.id}' for v{version} in {os.path.relpath(written)} "
        f"({len(new_entries)} entr{'y' if len(new_entries) == 1 else 'ies'} total)."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
