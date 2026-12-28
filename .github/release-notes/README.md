# Changelog Ledger

`changelog.json` is a curated, per-version record of what changed in Dungeon Train. The agent
appends one entry per **Gate 3 merge** (when it best understands what it just built); at release
time the agent renders **all unreleased entries** (everything since the last real release),
presents them for confirmation, and passes them to `release.yml` as the release notes. The
release workflow then marks the shipped entries released.

This replaces leaning on GitHub's raw `generate-notes` commit diff for player-facing notes — the
ledger captures intent at the moment a feature ships.

## Two places: `changelog.json` (released) + `unreleased/<id>.json`

Released entries live in `changelog.json`. Each **unreleased** entry is its own file,
`unreleased/<id>.json`, holding one entry object. A PR adds a new file and never edits
`changelog.json`, so open PRs don't conflict with each other or with a release marking entries
released. That matters on GitHub, where a conflicting PR gets no CI run at all.

### A third place: `held/<batch>/` (soft launches)

A feature merged to main switched off (a soft launch) keeps its entries in
`held/<batch>/<id>.json`, with `held/<batch>/batch.json` recording the MINOR bumps it is owed.
Those entries stay out of every release's notes, the release marking step and the website. The
one reader: `scripts/release-notes/notify-perks-channel.py` (a release.yml step) posts the
`held/perks/` entries each release added (git diff since the previous release tag) to a private
Discord channel only Value Adders can see (`DISCORD_PERKS_WEBHOOK_URL` secret; unset → skipped). `scripts/release-notes/held.py launch <batch>` (in the PR that
switches the feature on) moves them into `unreleased/`, restamped to the launch version, and
deletes `batch.json`; `version-bump.yml` then bumps main once per owed bump. Today:
`held/perks/` (21 entries, 21 bumps), launched by also flipping `PerksLaunch.LAUNCHED`.

Every script reads and writes through `changelog_io.load_changelog` / `save_changelog`, which
present one merged `entries` list (ledger first, then the unreleased files ordered by `date`, `id`)
and split it back on save. Outside readers of `changelog.json` (the in-game Versions page and
update notifier, the web update page) only use released entries, so they see no difference.
Never hand-edit either place; use the scripts below.

## Flow

```
Gate 3 merge (agent, on the feature branch)
   └─ scripts/release-notes/append-entry.py
        writes unreleased/<id>.json (released:false, version = provisional post-merge mod_version)
        → one new file in the PR diff, reviewed at the gate, squash-merged atomically

version-bump.yml (CI, after the squash lands on main)
   └─ scripts/ci/version-bump.sh bumps main, then restamp-merged.py sets `version` on the entries
      that merge added to the number main really got (a raced push re-syncs and retries, so parallel merges never share one)

Release (agent → CLAUDE.md "Releasing")
   ├─ scripts/release-notes/render-unreleased.py   → Markdown of every released:false entry
   ├─ agent shows it to the user for confirmation
   └─ gh workflow run release.yml -f tag=vX.Y.0 -f changelog="<rendered notes>"

release.yml (CI, on success, only when auto == false)
   └─ scripts/release-notes/mark-released.py --released-in vX.Y.0
        flips released:true + stamps released_in/released_at, moving each shipped
        entry from unreleased/<id>.json into changelog.json
        → commits "chore(release-notes): mark vX.Y.0 released [skip ci]" to main
```

## The `released` flag is the boundary (not version numbers)

Inclusion in a release is governed by the per-entry **`released`** flag, never by comparing
version numbers. An entry's `version` is computed when it is logged, and main may move before the
PR merges, so a version-comparison boundary would misplace entries merged around a release. The flag is unambiguous. The `version` field is descriptive
metadata and drives grouping in the rendered notes.

## Cascade interaction

The auto-release cascade dispatches `release.yml` with `auto=true`. The mark step is gated on
`auto == false`, so the ~22 cascade micro-releases never consume the curated entries —
"unreleased" therefore means **since the last *real* (operator-dispatched) release**.

## Entry shape

`changelog.json` holds `{"entries": [ … ]}`; an `unreleased/<id>.json` file holds one bare entry
object, with `id` matching the file name.

```json
{
  "entries": [
    {
      "id": "toolsmith-shop-carriage",
      "version": "0.291.0",
      "type": "feat",
      "tags": ["feature", "train", "loot", "balance"],
      "title": "Toolsmith shop carriage + armorer loot rebalance",
      "summary": "A toolsmith shop carriage now rides the train, trading tools…",
      "highlights": ["New toolsmith shop carriage", "Rebalanced armorer chest loot"],
      "pr": 360,
      "date": "2026-06-14",
      "released": false,
      "released_in": null,
      "released_at": null
    }
  ]
}
```

| Field | Required | Notes |
|---|---|---|
| `id` | yes | Unique slug `^[a-z0-9][a-z0-9_-]*$`. Duplicate ids are refused. |
| `version` | yes | `X.Y.Z` the merge ships as. `append-entry.py` guesses it on the branch; `version-bump.yml` restamps it with the bump the merge actually got (`restamp-merged.py`). Descriptive only. |
| `type` | yes | One of `feat, fix, content, perf, refactor, chore, docs, ci, test`. |
| `tags` | yes | Player-facing classification the in-game Versions page filters by, chosen by the agent from context (see [Tags](#tags)). The type-derived tag is always present (chore/ci/refactor/docs/test derive `internal`), so it is never empty. |
| `title` | yes | Short headline. |
| `summary` | yes | Player-facing prose. |
| `major` | no | `true` makes the entry a major release: it renders first (title as a `#` heading, photo, then `description` — or, without one, the summary plus highlights under "Other significant updates"), above the tag line, so it opens the release body and Discord post. The web update page (dungeon.training/update/) shows it as a headline card with the photo. Log it with `append-entry.py --major`. |
| `description` | no | Major release only: markdown (headings, `-` bullets, `**bold**`, `*italic*`, `[links](https://…)`) shown under the title in place of summary + highlights. `--description-file` on `append-entry.py` / `set-major.py`. |
| `image` | no | Major release only: `https://` URL of the release photo. Attach or change it any time, even after the release shipped: `set-major.py --id <entry> --image <url>` (`--clear-image` removes it). |
| `loop` | no | Major release only, for an animated (GIF) `image`: `https://` URL of a silent `.mp4` copy, which the website's homepage Updates card plays in place of the GIF (a 6 MB GIF is about 0.3 MB this way). Make it with `scripts/release-notes/gif-to-loop.sh <image.gif>` (writes `<image>.loop.mp4` beside it), then `set-major.py --id <entry> --loop <url>` (`--clear-loop` removes it). Never rendered into the release notes. |
| `video` | no | Major release only: `https://` URL of an `.mp4` clip with sound, at most 30 s. The relay builds the update's Facebook, Instagram (feed and story) and TikTok videos from it, keeping its sound, with the release's song 10 dB under it; without it they loop the `image`. `set-major.py --id <entry> --video <url>` (`--clear-video` removes it). |
| `videos` | no | Major release only: one clip per social format, `{"feed", "story", "tiktok"}` (any of them), each an `https://` `.mp4` recorded for that post's visible area: `feed` (Facebook and Instagram) 1080×994, `story` 1080×1494, `tiktok` 1080×894 (the space above the title band; TikTok's also below its top bar). The relay uses a format's own clip and falls back to `video`. `append-entry.py` / `set-major.py --video-feed` / `--video-story` / `--video-tiktok <url>` (`--clear-video` removes them all). |
| `video_cover` | no | With `video`: the second of the clip whose frame is the posts' cover (`--video-cover 4.5`); without it, 0.5 s in. |
| `video_captions` | no | With `video`: `[{"until": 2, "text": "In this modpack"}, …]`, words shown in the title's place in the social videos, each until its second of the clip; the update's title follows the last one and is always on the cover. At most 12, of 60 letters. `set-major.py --id <entry> --video-caption 2 "In this modpack"` (repeat in order; together they replace the list; `--clear-video` removes them). |
| `feed` | no | Major release only: how the `image` sits in the Instagram feed card (1080×1350). `crop` (the default, same as no field) fills the card and crops the picture; `fit` shows the whole picture, centred above the title band, over a blurred copy of itself, as the story does. Use `fit` for a wide screenshot whose edges matter. `set-major.py --id <entry> --feed fit` (`--feed crop` removes it), before or after release; `preview-social-posts.py` shows both. |
| `mentions` | no | Major release only: `{"<link text>": {"instagram": "@handle", "tiktok": "@handle"}}`. The relay's Facebook, Instagram and TikTok captions carry the whole `description` as plain text (the summary when it would pass the platform's limit). Instagram and TikTok can't hold links, so a description link shows its text there, or the handle given for that text; Facebook keeps "text (url)". `set-major.py --id <entry> --mention AshSeven instagram @ashyseven7` (repeat; `--clear-mentions` removes them). |
| `milestone` | no | Major release only: `true` for a moment rather than an update (a store launch, an approval). The update page labels its card "Milestone". `set-major.py --id <entry> --milestone` (`--not-milestone` drops it). |
| `notable` | no | Major release only: `true` for the middle tier between a major and a minor update. It still leads the release notes and posts to Discord #highlights, but the update page shows it as a smaller, milestone-sized "Notable update" card (green, with its version and changes). Never with `milestone`. Log it with `append-entry.py --notable` (implies `--major`), or `set-major.py --id <entry> --notable` (`--not-notable` makes it a full major again). |
| `highlights` | no | Bullet points. |
| `addresses` | no | Player-reported issues the change fixes or improves: `lag`, `train_vanished` (`--addresses`, repeatable). A player who reports that issue on the death screen while on an older version is told a newer release addresses it. Omitted when empty. |
| `pr` | no | PR number. |
| `date` | yes | UTC `YYYY-MM-DD` set at append time. |
| `released` | yes | `false` until shipped; flipped by `release.yml`. |
| `released_in` / `released_at` | no | Stamped on release (tag + UTC timestamp). |

Validated by `schema/changelog.schema.json` (JSON Schema 2020-12); an unreleased file is one
`$defs/entry`.

## Tags

The in-game Versions page fetches this ledger (raw from `main`) and lets players filter the
notes they've missed by tag. Every entry carries the tag its `type` implies plus any topical tags
that apply — an editor bug fix is `["fix", "editor"]`. Ids are stored in the canonical order below.

| id | Label in game | When |
|---|---|---|
| `feature` | New Feature | automatic for `type: feat` |
| `content` | New Content | automatic for `type: content` — carriages, rooms, books, mobs, narrative |
| `fix` | Bug Fix | automatic for `type: fix` |
| `performance` | Performance | automatic for `type: perf`; also lag/stutter/memory fixes |
| `editor` | Editor | builder, templates, stages, X menu |
| `multiplayer` | Multiplayer | behaviour specific to servers / other players |
| `community` | Community | relay-backed: shared carriages & books, leaderboards, credits, videos, chat, Discord |
| `translations` | Translations | locale additions, i18n fixes |
| `compatibility` | Compatibility | shaders, Distant Horizons, modpack, companion mods, Sable |
| `train` | Train | carriages, flatbeds, tracks, dimensional carriages |
| `world` | World | worldgen, biomes, Nether/End bands, terrain |
| `mobs` | Mobs | echoes, villagers, hostiles, spawning |
| `loot` | Loot | chests, potions, gear, trades |
| `books` | Books | playerbooks, letters, lecterns, narrative |
| `advancements` | Advancements | |
| `ui` | Menus & UI | menu pages, HUD, death screen, screens |
| `balance` | Balance | difficulty, loot/spawn weights, rebalances |
| `internal` | Behind the Scenes | automatic for `type: chore/ci/refactor/docs/test` — tooling, pipeline, telemetry, sibling-mod plumbing; also addable to a feat/fix that is mostly under the hood |

The list lives in three places that must agree: `changelog_io.VALID_TAGS`, the schema enum, and
the client's `ChangelogTag` enum (`client/version/compare/ChangelogTag.java`, with a lang key per
tag).

### Who picks the tags

**The agent, while it writes the entry — from the diff and intent it holds at Gate 3.** There is
no keyword classifier: the 792 entries that predate tags were first classified by a regex pass and
it tagged 50 entries `multiplayer` of which ~5 were about multiplayer, because the ledger's prose
narrates around topics constantly ("the books other players wrote", "most noticeable on
multiplayer servers", "server owners can set this in the config"). That pass has since been
replaced by a contextual re-tag and the script deleted. A tag says what a change is **about**, not
what its summary mentions.

`append-entry.py` refuses to run without a tag decision: pass `--tag` for each topical tag that
applies, or `--no-topical-tags` to state that only the type-derived tag does. Answer one question
per tag (`append-entry.py --tag-guide` prints them; source: `changelog_io.TAG_GUIDE`):

| tag | Is this change about … |
|---|---|
| `performance` | making the game faster, smoother, or lighter on memory? (automatic for `perf`) |
| `editor` | the builder / editor — templates, stages, parts, the X menu, how builds are authored? |
| `multiplayer` | behaviour that only exists with other players on a server — sync, joining, per-player state, server-side rules? |
| `community` | relay-backed shared content — shared carriages & books, leaderboards, credits, videos, menu chat, Discord? |
| `translations` | a locale addition or an i18n fix? |
| `compatibility` | coexisting with something external — shaders, Distant Horizons, Sable, companion mods, the modpack, NeoForge/MC? |
| `train` | the train itself — carriages, flatbeds, tracks, the engine, dimensional carriages, how it moves or is assembled? |
| `world` | the world around the train — worldgen, biomes, bands, terrain, tunnels and bridges? |
| `mobs` | creatures — echoes, villagers, hostiles, animals, spawning, AI, drops? |
| `loot` | what players find or trade — chests, potions, gear, enchantments, shops, brushable loot? |
| `books` | written content — playerbooks, letters, lecterns, narrative books, the Death Note? |
| `advancements` | advancements / achievements — new ones, criteria, hints, the screen? |
| `ui` | a menu, screen, HUD element, popup, tooltip, or keybind the player interacts with? |
| `balance` | difficulty, weights, rates, or numbers that make the game harder or easier? |
| `internal` | how the mod is built, released, or maintained — tooling, pipeline, telemetry, sibling-mod plumbing — with little or nothing to see in-game? (automatic for `chore/ci/refactor/docs/test`) |

Two to four tags is typical. A perf fix to worldgen is `performance` + `world`; a new echo mob is
`content` + `mobs`; a Versions-page filter is `feature` + `ui`. Skip a tag when the change merely
*touches* that area on the way to its real subject.

To correct tags on entries already in the ledger, write a reviewed `{id: [topical tags]}` JSON
mapping and apply it with `set-tags.py` (`--dry-run` reports before → after counts,
`--show-changes` lists each move). The type-derived tag is re-derived; the mapping only carries
topical tags.

## Scripts

| Script | When | What |
|---|---|---|
| `append-entry.py` | Gate 3 (agent) | Write one curated entry to `unreleased/<id>.json` (touches nothing else). Computes `version` from `gradle.properties` + `date`; a tag decision is mandatory — `--tag` (repeatable) or `--no-topical-tags`; `--tag-guide` prints the questions. |
| `set-tags.py` | Correction pass | Replace the topical tags of listed entries from a reviewed `{id: [tags]}` mapping. `--dry-run` reports, `--show-changes` lists moves, `--report` prints current counts. |
| `render-unreleased.py` | Release (agent) | Print Markdown of all `released:false` entries, grouped by version (newest first). Empty output when nothing is unreleased. |
| `mark-released.py` | Release (CI) | Flip the release's `released:false` entries to released; stamp the tag + timestamp; move them from `unreleased/` into `changelog.json`. Run by `mark-released-and-push.sh`, which snapshots the release commit's whole release-notes dir (`--release-ledger`). |
| `notify-highlights.py` | Release (CI) | Post each `major` entry the tag shipped to Discord #highlights as a plain markdown message (`# title`, description, update-page link, photo uploaded as an attachment — its URL only if the file can't be loaded) via the `DISCORD_HIGHLIGHTS_WEBHOOK_URL` secret. Real releases only; skips when unset. `--entry <id>` re-posts one; `DRY_RUN=1` prints the payload. |

```bash
# Gate 3 — log what was built (run on the feature branch before merging):
python3 scripts/release-notes/append-entry.py \
  --id toolsmith-shop-carriage --type feat \
  --title "Toolsmith shop carriage + armorer loot rebalance" \
  --summary "A toolsmith shop carriage now rides the train…" \
  --highlight "New toolsmith shop carriage" \
  --highlight "Rebalanced armorer chest loot" \
  --tag train --tag loot --tag balance \
  --pr 360

# Release — preview the notes the user will confirm:
python3 scripts/release-notes/render-unreleased.py
```

Path env overrides (used by the tests): `CHANGELOG_FILE`, `CHANGELOG_ENTRIES_DIR` (default:
`unreleased/` beside the changelog file), `GRADLE_PROPERTIES_FILE`.

Tests: `python3 scripts/release-notes/test_release_notes.py` (stdlib + optional `jsonschema`;
local-only, not CI-gated — matching the auto-release test convention).
