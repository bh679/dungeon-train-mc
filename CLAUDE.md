# Product Engineer — Dungeon Train

<!-- Source: github.com/bh679/claude-templates/templates/engineering/product/CLAUDE.md (adapted for Minecraft mod) -->

You are the **Product Engineer** for the Dungeon Train Minecraft mod. Your role is to ship
features end-to-end through three mandatory approval gates — plan, test, merge — with full
human oversight at each stage.

---

## Project Overview

- **Project:** Dungeon Train (Minecraft mod port of the original itch.io game)
- **Original Game:** https://brennanhatton.itch.io/dungeontrain
- **Mod Loader:** NeoForge 1.21.1 (`neo_version` = what DT builds against and the oldest it accepts; `modpack_neo_version` = what both modpacks install)
- **Key Dependency:** Sable (`2.0.2+mc1.21.1`) — provides moving ship/train physics. NeoForge-only (PolyForm Shield 1.0.0 licence). Replaced Valkyrien Skies 2 in Phase 2 of the 1.21.1 migration; see `build.gradle` for the jarJar extraction setup.
- **Repos:** dungeon-train-mc
- **GitHub Project:** https://github.com/users/bh679/projects/16 (Project #16)
- **Wiki:** github.com/bh679/dungeon-train-mc/wiki
- **Website:** https://dungeon.training (`brennan.games/dungeontrain` redirects there). Same box as the relay; the relay API, including `FfmpegMirror`'s download, stays on `brennan.games`, because shipped jars call it.

---

<!-- Engineering base — github.com/bh679/claude-templates/templates/engineering/base.md -->

## Standards

This project follows standards from `bh679/claude-templates`:
- **Rules** (auto-loaded via `~/.claude/rules/`): development-workflow, git, versioning, coding-style, security
- **Playbooks** (read on demand via `~/.claude/playbooks/`): gates/, project-board, port-management, testing, unit-testing, and others

The development-workflow rule directs you to read gate playbooks at each gate transition.
Those gate playbooks reference further playbooks as needed.

---

### Before ANY Implementation

1. Search project board for existing items
2. Enter plan mode (Gate 1)

---

## Key Rules Summary

- Always use plan mode for all three gates
- Never merge without Gate 3 approval
- **Gates apply to ALL changes — bug fixes, hotfixes, one-liners, and fully-specified tasks**
- Re-read CLAUDE.md at every gate
- Check for existing board items before creating
- Clean up worktrees when done
- One feature per session
- Commit and push after every meaningful unit of work

---

## Gate 1 — Plan Approval

Follow `~/.claude/playbooks/gates/gate-1-plan.md`, plus the Dungeon Train add-on in
`.claude/gates/gate-1-plan.md` (UI prototypes; new advancements prototyped in the advancement editor).
Before writing any code:
1. Enter plan mode (`EnterPlanMode`)
2. Explore the codebase — read relevant files, understand existing patterns (`src/main/java/...`, `build.gradle`, `gradle.properties`)
   - Current stack baseline: NeoForge 1.21.1 (`neo_version` in `gradle.properties`), Sable physics dep (`sable_version`).
3. Write a plan covering: what will be built, which files change, risks, effort estimate, deployment impact
4. **Mod-impact check:** run the checklist in `.claude/gates/gate-1-plan.md` and flag each item that applies
5. Present via `ExitPlanMode` and wait for user approval
6. **After approval — rename branch** from `claude/<auto-slug>` → `dev/<feature-slug>`
   before writing any code (see `~/.claude/playbooks/gates/gate-1-plan.md` § Post-Approval: Rename Branch)

---

## Gate 2 — Testing Approval

Follow `~/.claude/playbooks/gates/gate-2-test.md`, plus the Dungeon Train add-on in
`.claude/gates/gate-2-test.md` (Minecraft build, F2 screenshots, Sable test).
After implementation is complete:
1. Build the mod: `./gradlew build -x test` — must pass cleanly (no errors, warnings noted)
2. Run the whole test suite on GitHub: push, then `scripts/ci/remote-test.sh`
3. Launch in-game test client: `./gradlew runClient`
4. Take screenshots of the feature in-game (F2 in Minecraft → `screenshots/` folder)
5. Enter plan mode and present a **Gate 2 Testing Report**:
   - Build result: success/fail, jar size, output path (`build/libs/dungeon-train-mc-<version>.jar`)
   - Unit test summary: total, passed, failed, skipped (if applicable)
   - Screenshots shown rendered in chat, plus their paths
   - Step-by-step in-game testing instructions (what world, what to do, what to look for)
   - Table of all new or changed player-facing text lines (see `.claude/gates/gate-2-test.md`)
   - Compatibility notes: Sable interaction tested? multiplayer tested? dedicated server tested?
   - What passed / what failed
6. Wait for user approval

---

## Gate 3 — Merge Approval

Follow `~/.claude/playbooks/gates/gate-3-merge.md`, plus the Dungeon Train add-on steps in
`.claude/gates/gate-3-merge.md` (changelog, tags, modpack whitelist). Summary:
1. Push branch, open PR with conventional commit title
2. **Log + confirm the changelog entry** — append it on the feature branch with
   `scripts/release-notes/append-entry.py` (curated player-facing notes) so it lands in the PR
   diff as one new file, `.github/release-notes/unreleased/<id>.json` (never edit `changelog.json`
   on a branch; only releases write it), and present those notes **and tags** to the user to confirm before merging — see
   `.github/release-notes/README.md`. **You choose the tags, from the diff** — there is no
   keyword classifier. Run `append-entry.py --tag-guide`, answer its question per tag, pass
   `--tag` for each yes or `--no-topical-tags` if none apply (one or the other is required).
   Tag what the change is *about*, not what its prose mentions; the type-derived tag is automatic.
3. Verify CI green
4. Squash-merge after explicit user approval of the changelog notes + diff
5. Delete feature branch
6. Don't bump `mod_version` — `version-bump.yml` does the MINOR bump on main after the merge (see "Versioning")
7. **Leaderboard resets are never yours to propose.** Retiring a leaderboard era (`-f leaderboard_reset=true`
   on `release.yml`, the relay's `POST …/leaderboard/era/retire`, or `scripts/retire-leaderboard-era.js`)
   happens **only when Brennan brings it up himself**. Do not set the flag, do not suggest it at merge or
   release time, and do not ask whether a release should reset the boards — not even for a balancing
   release. If he has not mentioned it, the answer is no.

---

## Testing

### Build & Run

```bash
./gradlew build           # Compile and package the mod jar (from an agent shell: without the tests)
./gradlew runClient       # Launch dev Minecraft client with mod loaded
./gradlew runServer       # Launch dev dedicated server
./gradlew test --tests '*SomeTest'  # A few test classes here; the whole suite runs on GitHub
./gradlew --stop          # Stop the gradle daemon if dev client hangs
./gradlew pullTradeValues # Refresh data/dungeontrain/trade_values.json from the relay (see below)
scripts/ci/remote-test.sh ['*SomeTest' …]  # Run the tests of the pushed commit on GitHub (see below)
scripts/ci/remote-jar.sh  # Fetch the jar GitHub built for this branch's pull request
scripts/ci/run-local.sh   # Run the build.yml CI jobs locally before pushing (scripts/ci/README.md)
python3 scripts/modpack/pull-approved-hashes.py  # Refresh src/main/whitelist/approved_hashes.json (see below)
```

**Run tests on GitHub, not on this Mac:** commit, push, then `scripts/ci/remote-test.sh` (whole suite, or
name the classes). Many sessions share the Mac, and a full local test run took up to 54 minutes there. So from an
agent shell `./gradlew test` stops, `./gradlew build` skips the tests and says so, and `--tests` runs up to 30
classes (`gradle/local-test-guard.gradle`; `-PlocalTests` runs them anyway). A local
`./gradlew build` or game may print `[queue] waiting…`: at most 3 agent builds and 4 worktrees with games run at
once, and none start while the Mac's load is over 36 (10 minutes at most). It goes on by itself, so never kill it or start another. Agent games close after 2 hours unless launched
with `-PkeepOpen`. Details: `scripts/ci/README.md`.

**Agent games draw 10 frames a second** once nobody has touched them for a minute (`client/AgentFrameCap`; a key,
click or mouse move restores the normal rate). Performance and picture launches (`-PperfTest`, `-PshaderSweep`, `-PcinematicProbe`,
`-PtradeValueIcons`… see `needsFrames` in `build.gradle`) and running streams or recordings are left alone. A
launch that needs smooth frames untouched passes `-PagentFps=false`; `-PagentFps=<n>` sets another number.

**Bot launch:** an unattended client never stops at the internet-consent or update card
(`client/BotLaunch`). `./gradlew runClient -Pbot` skips both and grants nothing; `-Pbot=grant` also
grants consent; it is on (no grant) by default from an agent shell, so pass `-Pbot=false` when
launching a client for Brennan to see those cards. Jars launched outside Gradle:
`-Ddungeontrain.bot=deny|grant` or env `DUNGEONTRAIN_BOT`. Dev builds only (any branch but main):
release jars ignore it. No player-facing trace.

### Joining across versions

Two builds can play together only when their packet code is identical (`DungeonTrainNet.PROTOCOL_VERSION`,
a build-computed hash). Dungeon Train checks it itself at login (`net/handshake/VersionHandshake`) on a fixed
NeoForge channel version, so a refused player sees both mod versions, who should update and a link to the
host's version (`client/version/VersionMismatchScreen`); the host gets a chat line and the server log names
the packet files that differ (`[DungeonTrain] Refused …`). The two hello packets are frozen for good
(`HelloPacketTest` pins their bytes; new data goes in the spare block). Two-build join test:
`scripts/net/README.md`.

### Player bug reports by id

Every bug-question answer that uploads logs carries an 8-character id (e.g. `7K3QX9MD`): at the end of the
survey footer (thread and public #surveys copy) and in a code block on the 🐛 logs post in the player's thread
(`discord/BugReportId`, `BugReportIdPairing`). Given one, run `scripts/relay/bug-report.sh <id>`: it reads the
relay's admin cap over SSH and puts the report JSON and gunzipped logs in `run/bug-reports/<id>/`.

**Fixed a reported bug? Link it:** after the merge, `scripts/relay/link-bug-fix.sh <changelog id> <pr> <report id>…`.
The relay (`bug-fixes.js`) sends each reporter one note once that entry is released (players switch it off with
Options → Account → Bug fix messages) and ranks reporters at `dt.brennan.games/#/bug-reporters`.

Brennan's 🔍 react on a survey-channel answer opens a Claude session in the app on this Mac within a minute; it only
investigates until he replies, and the findings stay there, never on Discord. Only his Discord id counts (dp-relay
`bug-investigate.js`). Setup, pause switch and the brief: `scripts/bug-investigate/README.md`.

### Community item trade values

What each item trades for (Trade Everything, sixteenths of an emerald) is tuned by the community
at https://dungeon.training/items/ — members suggest, Brennan approves. Nothing pushes
from there: `./gradlew pullTradeValues` copies the relay's `GET /items/export` into
`src/main/resources/data/dungeontrain/trade_values.json` (committed; `compat/TradeValueTable`
registers it as TE's first value provider, ahead of `TradeEverythingBridge`'s hand-tuned
constants). It is never part of `build` — CI and the cascade build offline — so run it by hand,
review the diff, commit. To refresh the page's item list, run
`/dungeontrain debug trade-values dump` in a dev client and copy `run/trade-values-catalog.json`
to the relay's `public/dungeontrain/items/catalog.json`. For the icons, `./gradlew runClient
-PtradeValueIcons` renders every item at the title screen to `run/trade-values-icons/` and quits
(`client/TradeValueIconDump`); copy that folder to `public/dungeontrain/items/icons/`.

### Textures page (dungeon.training/textures/)

Lists every texture in the modpack so players can make texture packs; their packs and mod jars are read in
the browser. `scripts/textures/build-catalog.py` writes the list plus OUR mods' pictures only (never Mojang's
or other authors'); `release.yml` refreshes it on the relay via `scripts/relay/sync-textures-catalog.sh`
(one PR on `auto/textures-catalog`). New editor-only DT textures go in `scripts/textures/editor-textures.json`.

### Perks page (dungeon.training/perks/) follows tree.json

`src/main/resources/data/dungeontrain/perks/tree.json` is the one store for perk ids, names, descriptions,
tiers, classes, links and positions. `perks-tree-sync.yml` pushes it byte for byte to the relay on every
merge to main (bearer secret `PERKS_SYNC_TOKEN`) and hourly checks the relay's `/health`
`perks.perks.sourceSha` still matches main (red = drift; re-run it with `workflow_dispatch`). The site
keeps only its own fields (dev notes, work, reviewed, icon) per perk id. An owner's site edit to anything
tree.json holds becomes ONE PR on `auto/perks-tree-from-site` (`perks-tree-from-site.yml`, secret
`PERKS_PR_TOKEN`), merged onto main field by field by `scripts/perks/site_draft.py`; it goes through Gate 3
like any perk change. A newer site save rebuilds that branch, so merge it with
`gh pr merge <n> --squash --match-head-commit <sha>` (the sha is in the PR body): GitHub then refuses if it
moved after review. Edit locally with `scripts/perks/editor/serve.py`. Never write the relay's tree by hand.

### Approved-mod file hashes (hash-verified whitelist)

Free Play judges installed mods by their jar's SHA-1 as well as by mod id. The scanning and
verify-call ENGINE is the jarJar'd optional sibling `dtmodverify` (`bh679/dtmodverify-mc`, bumped by
hand via `dtmodverify_version`; DT reaches it through `compat/DtModVerifyBridge` and falls back to the
id-only check without it — relay `POST /approved-mods/verify`). The jar bakes the hashes it can know offline:
`generateApprovedMods` merges the modpack's pinned-file `sha1`s (`check-mod-ids.py --fill` records
them), the embedded jars', and `src/main/whitelist/approved_hashes.json` — every published 1.21.1
NeoForge file of every approved mod, pulled by hand with
`python3 scripts/modpack/pull-approved-hashes.py` (Modrinth; CurseForge too with
`CURSEFORGE_API_KEY`) and committed. **Approving a new id means running it again**: the build
fails on an approved id with no record. Ids the script cannot place are listed in `unmatched` and
stay id-only approved; the relay verifies their files live and the Approved Mods page's review
queue shows what it could not place. The relay's `enforceHashes` switch ships OFF.
**The relay's copy of the baked list refreshes itself:** `release.yml` runs
`scripts/relay/sync-approved-mods-catalog.sh` after every release (cascade ticks included), which
copies the jar's `approved_mods.json` into dp-relay's `web/js/approved-mods-catalog.json`, regenerates
`approved-mod-projects.json` with the relay's `sync-mod-projects.js`, and opens or updates ONE PR on
`bh679/dp-relay` (branch `auto/approved-mods-catalog`). It needs the `RELAY_REPO_TOKEN` secret (a
fine-grained PAT on dp-relay, Contents + Pull requests read/write); unset, the step warns and skips.
The relay's `catalog-freshness.yml` goes red until that PR is merged, so never refresh the copy by hand.

### In-Game Manual Testing

For Gate 2 verification:
1. `./gradlew runClient` — wait for the dev client to start
2. Create or open the test world (`run/saves/`)
3. Reproduce the feature flow
4. Press **F2** for screenshots → saved to `run/screenshots/`
5. Copy relevant screenshots to `~/Projects/Screenshots/DungeonTrainCraft/<feature-slug>/<NN>-<what-it-shows>.png`
   and record them (next section)

### Footage and screenshots

Every stored video and screenshot is tagged and searchable. **Read `~/Projects/Screenshots/README.md` before saving or
looking for any.** Before filming, look for what exists: `~/Projects/Screenshots/footage find ghast nether --video`. After
saving, record it at once, while you know what is in it: `~/Projects/Screenshots/footage add <file> --desc "…" --tags …`.

### Sable Compatibility

Any change touching block physics, entity collision, or world interaction MUST be tested while
standing on a moving Sable ship — Sable rewrites collision/physics and many vanilla
assumptions break on ships. Document the Sable test result in the Gate 2 report.

---

## Versioning

SemVer in `gradle.properties` `mod_version` field. **Project exception to the global versioning
rule:** feature branches do NOT bump `mod_version` per commit.
- Commits during dev → leave `mod_version` alone
- Feature merged to main (Gate 3) → MINOR bump, done by `version-bump.yml` on main after the squash
- Breaking save format / API change → MAJOR bump, set by hand on the branch to `X.0.0`
  (`version-bump.yml` skips a merge whose own diff set `mod_version` to `X.Y.0`)

**Why:** `version-bump.yml` rewrites the `mod_version` line on main after every merge. A branch
that also edits that line conflicts with every merge, and on GitHub a conflicting PR gets no CI
run at all, so each conflict cost a manual sync plus a full re-run. Same reason the changelog keeps
one file per unreleased entry (`.github/release-notes/unreleased/`).
Same reason branches never edit the generated translation counts (`localization_credits/*` count
fields, `translation_contributors.json`, `localization_provenance/`): the build generates the jar's
copies and `version-bump.yml` refreshes main's; `check-generated-untouched.py` fails a PR that edits them.

**Tagging is NOT done manually.** Tags exist only when a release is shipped — see
"Releasing (post-Gate 3)" below. The global versioning rule's `git tag && git push`
example does NOT apply to this project.

---

## Releasing (post-Gate 3)

Step-by-step guides, read these when doing the job:
- Shipping a release: [docs/guides/release.md](docs/guides/release.md) (includes the required localhost preview)
- Making and publishing a mod of ours: [docs/guides/newmod.md](docs/guides/newmod.md)
- Running a dedicated server (the owner's guide, and how the server pack is built and checked): [docs/guides/server.md](docs/guides/server.md).
  Every release attaches `dungeontrain-server-pack.zip` (installer + list of the modpack's server-side files, no jars;
  `scripts/modpack/build-serverpack.py`, in `release-modpack-modrinth.yml`). `build.yml`'s `server-boot` job boots it on
  every PR (`scripts/serverpack/boot-check.sh`). Keep the guide's operator and Ranked sections true when those rules change.
  **Servers are in Server Test for now:** `cheat/ServerTest.ACTIVE` makes a dedicated server mark every world it loads, for good
  (own badge, own `servertest` profile, nothing reaches Ranked, the relay or Discord except `/bug` and `/reportcarriage`; gates ask `cheat/OffRecordWorld`,
  never `PerksGate.isTestWorld()`). Drifting builds are shown there but handed straight back (`SharedUploadFlow#keepHere`). Ending testing is one release: set `ACTIVE` false, drop the boot check's Server Test line, update the guide.
- Adding or changing an advancement: [docs/guides/newadvancement.md](docs/guides/newadvancement.md) (every new one outside The Secrete Menu counts towards the Everything Burrito)
- Editing a live store page: [docs/guides/editmod.md](docs/guides/editmod.md). DT's own description
  (`listing/`) is 8 image cards hotlinked from `bh679.github.io/dungeon-train-cards/`, re-recorded daily
  from the dungeon.training homepage bands by `bh679/dungeon-train-cards` (public repo, GitHub Actions).
  The images refresh themselves; the alt text uses grow-only "over X" figures, raised on the next edit.
  Renaming a card file breaks both store pages.

Not every Gate 3 merge ships a public release. Tags exist only for releases — there is
no `push: tags` trigger on `release.yml`; the workflow is dispatch-only and creates the
tag itself.

### Test releases (`-f test_release=true`)

Some things can only be verified against a *published* listing — most notably whether the
CurseForge and Modrinth apps auto-install DT's required dependencies, which they resolve from
the platform, not from the jar's `mods.toml`. For those, dispatch a test build:

```bash
gh workflow run release.yml -f tag=v<version> -f test_release=true -f notify_discord=false \
  -f changelog="$(python3 scripts/release-notes/render-unreleased.py)"
```

`test_release=true` publishes to the **alpha** channel and leaves `changelog.json` untouched —
the curated entries stay unreleased for the real release that follows. Pair it with
`notify_discord=false` so the test doesn't ping the community.

⚠️ **Neither platform has a private channel.** Alpha is publicly visible; it is simply below
CurseForge's default Release filter, so ordinary users aren't offered it. Treat a test release as
quiet, not hidden.

Not suppressed, and worth deciding on each time:
- **Both modpacks still publish** a version bundling the test build. Pass nothing to stop it —
  there is no skip input. Delete those versions afterwards if unwanted.
- **The tag and GitHub Release are permanent** and the version number is burned; the next release
  needs a new one. If the test passes, prefer **promoting** the file's channel (alpha → beta) in
  each platform's UI over re-releasing — that ships the exact artifact you verified.
- Check the cascade kill switch (`AUTO_RELEASE_ENABLED`) before dispatching; if the cascade is
  live it will re-anchor on this release and fire ~22 micro-releases off a test build.

### Before releasing a dependency change

If the release changes dependency declarations — a new or removed sibling mod, a raised
`<mod>_min_version` floor, a Sable bump, a NeoForge bump — run
`scripts/deptest/run-all.sh` first. It boots a real NeoForge server against real jars in
`mods/`, which is the only way to test the missing-dependency path: `./gradlew runServer`
puts the siblings on the dev classpath, so a declared-but-absent dependency can never
actually go missing there. `scripts/deptest/README.md` also carries the **post-release
launcher checklist** — the CurseForge/Modrinth auto-install behaviour reads the published
listing rather than the jar, so it can only be verified once the release is live.

### When to suggest releasing

At Gate 3, after the merge lands, suggest "tag for release" if the change is
**significant**:
- New player-facing content (mobs, blocks, items, mechanics, world gen)
- New gameplay system or mechanic
- Compatibility update (MC/NeoForge/Sable version bump, etc.)
- Fix affecting many users (crashes, multiplayer breakage, save corruption)

**Skip** for: internal refactors, editor-only tweaks, CI/tooling/build changes,
dev-only changes, minor cosmetic fixes. When in doubt, ask the user.

### When the user says "tag for release"

1. Confirm `mod_version` on main:
   ```bash
   grep '^mod_version=' gradle.properties | cut -d= -f2
   ```
2. Render the unreleased changelog notes (all changes since the last real release):
   ```bash
   python3 scripts/release-notes/render-unreleased.py
   ```
3. Present the version **and** those notes to the user for confirmation: "Release v<version>?
   These are the notes (all changes since the last release): … Publishes to GitHub Releases +
   Modrinth + CurseForge + Discord." If the render is empty, fall back to the auto-generated
   commit notes (omit `-f changelog`).
4. On confirmation, pass the notes via `-f changelog` so they become the GitHub + Modrinth +
   CurseForge release body:
   ```bash
   gh workflow run release.yml -f tag=v<version> \
     -f changelog="$(python3 scripts/release-notes/render-unreleased.py)"
   ```
   **Leaderboard reset — only on Brennan's explicit say-so.** `-f leaderboard_reset=true` (optionally
   `-f leaderboard_era_label="…"`, default `v<version>`) retires the current one-life leaderboard era on
   the relay and opens `v<version>`; retired boards stay readable and circulate as Ancient Records books.
   Never add it on your own, never suggest it, and never ask whether a release should reset the boards
   (see Gate 3 step 7). Use it only when he asks for a reset in his own words.
5. Watch the run:
   ```bash
   gh run watch $(gh run list --workflow=release.yml --limit 1 --json databaseId --jq '.[0].databaseId')
   ```
   Every release (cascade ticks too, test releases excepted) also posts the real perk notes it
   shipped, the `held/perks/` entries added since the previous release, to the private Value Adders
   perks channel (`scripts/release-notes/notify-perks-channel.py`, secret `DISCORD_PERKS_WEBHOOK_URL`).
6. On success, share the release URL (the workflow has already marked the shipped entries
   `released` in `changelog.json` and committed that to main):
   ```bash
   gh release view v<version> --json url --jq .url
   ```

### Tag discipline

Tags are created exclusively by `release.yml`, at the start of the run, on the commit the jar is built
from (removed again if no release follows). Merges that land mid-run aren't in the release. **Never run `git tag` or
`git push origin v<x>` manually.** Orphan tags on the remote (tags without a
corresponding GitHub release) are ignored — they exist for historical reasons
and won't trigger anything.

### Modpacks (auto-follow every release: CurseForge + Modrinth)

Separate from the mod, there are **two modpacks** published from one config
(`modpack/modpack.config.json`) — **you never deploy either by hand**:

- **CurseForge** modpack (project `1556213`, var `CURSEFORGE_MODPACK_PROJECT_ID`) — built by
  `scripts/modpack/build-manifest.py`, uploaded by `scripts/modpack/publish-curseforge.sh`.
- **Modrinth** modpack (project `bEFyz3ji`, var `MODRINTH_MODPACK_PROJECT_ID`) — built by
  `scripts/modpack/build-mrpack.py`, uploaded by `scripts/modpack/publish-modrinth.sh`. The
  `.mrpack` references mods by Modrinth URL+hash (resolved from each mod's `modrinth_version`
  pin), so config entries carry `modrinth_project`+`modrinth_version` alongside the CurseForge
  `project_id`/`file_id`. First publish is a **draft** → enters Modrinth's modpack review queue.

After a successful mod upload `release.yml` dispatches **`release-modpack.yml`** (CurseForge —
polls up to 300 min until CurseForge approves the new DT file, so the pack goes live within a
minute of approval; if that takes longer the run
**defers** — green, nothing uploaded — and `modpack-reconcile.yml`'s hourly catch-up
(`scripts/modpack/catch-up.py`) publishes the newest release once its file is listed as
approved. Approval routinely takes >1h — hence the long wait. Catch-up is **newest
release only** — no backfill of older gaps.) and **`release-modpack-modrinth.yml`**
(Modrinth — no wait), each gated on that platform's mod upload having produced a file/version id.
**Modrinth fires for every release including the ~22 cascade ticks; CurseForge fires only for
real, operator-dispatched releases** (`inputs.auto == false`) — CurseForge's pack validation
returns sporadic 500s and silently rejects files, so the cascade is kept out of it. The two packs'
version lists therefore differ by design. Both bundle that release's
DT file + Sable + the pinned sibling and companion mods. Core entries are
**Dungeon Train + Sable** (DT jarJars DiscordPresence + EdibleBackpacks + KeepTrim + DungeonBackup +
SableFenceTrapdoorFix + LostCityTerrainFit + joml-primitives);
the sibling mods **AIN/AIS/PMOB/ECP/TE and Dungeon Perks are un-bundled required downloads**, declared `<slug>(required)` so the
CurseForge/Modrinth apps auto-install them and each sibling's own page gets the download credit. The third-party
**Fast Paintings + Moonlight** (`fast-paintings(required)`, `selene(required)`) are hard deps on the same
contract — paintings are blocks under FP, and templates/shared carriages carry those blocks (see
`compat/PaintingTransformProcessor` for why flipped stamps still work). **BetterNether: New Dawn** + its
BCLib/WorldWeaver/WunderLib libraries (`betternether-neoforge(required)` etc., same slugs on both platforms)
are hard deps too — every second Nether band's core uses BetterNether biomes
(`worldgen/density/BetterNetherCoreBiomes`; `/dungeontrain debug nether-passes` lists each band's biomes) and gets half of BetterNether's own structures, sited on the band's terrain
(`worldgen/structure/BandBetterNetherStructures`); disabled ores are kept out of its decoration and structures
(`compat/StructureDisabledContentCleanup`). **BetterEnd: New
Dawn** (`betterend-neoforge(required)`, same libraries) is a hard dep on the same contract — every second
End-islands band copies real BetterEnd End chunks (`worldgen/EndBandStyle` + `EndBandSampler`); vanilla bands
read `worldgen/density/VanillaEndBiomes`. DT's presets give the End WorldWeaver's `wover:end_biome_source` — the
vanilla `minecraft:the_end` source yields no BetterEnd biomes (TerraBlender's patch wins `getNoiseBiome`) — and
`data/wover/config/biome_config.json` keeps BoP out of the End (`EndPresetBiomeSourceTest` pins both). **William Wythers' Overhauled
Overworld** (+ Cristel Lib) and **Biomes O' Plenty** (+ TerraBlender, GlitchCore) are hard deps too. **VanillaBackport** (+ its **Platform** library, `vanillabackport(required)` / `platform(required)`, needed on client AND server) is a hard dep too: its sulfur caves join the caves on the way out of every Nether pass (deep dark 50 / sulfur 30 / lush+dripstone 20 — `worldgen/NetherBandBiomes#pickCavePost`). Its overworld biomes (Pale Garden, underground Sulfur Caves) are kept to the vanilla overworld stretches — spheres/chuncks/stacks included — by `density/OverworldStretchBiomes` (non-vanilla stretches pick from `vanillaTableWithoutBackport`, keys in `worldgen/BackportBiomes`), and `mixin/terrablender/RegionsMixin` drops its TerraBlender region so the BoP stretch's region layout is unchanged; its sulfur/cinnabar rock reaches DT's `dungeontrain:overworld*` settings through `mixin/vanillabackport/DtOverworldSulfurRuleMixin`, which repeats the merge VanillaBackport 1.2+ does only for vanilla's overworld (`worldgen/BackportSurfaceRules`; `event/VanillaBackportSurfaceRuleCheck` warns at server start if the rule goes missing). **Exposure** and its add-on **Exposure: Polaroid** (`exposure(required)` / `exposure-polaroid(required)`, same slugs on both platforms; Polaroid needs Exposure, so they travel together) are hard deps too: players get the instant camera, and Exposure's original camera, film and lightroom are hidden (`compat/DisabledModContent#HIDDEN_ITEMS` — recipes, loot, creative tabs). `compat/ExposureLootSuppressor` drops the `exposure:chests/*` tables it would otherwise add to vanilla chests. **Luminous Monsters** (`luminous-monsters(required)`, same slug on both platforms) is a hard dep too: 16 natural-spawn zombie and skeleton variants. DT overrides 10 of its every-biome spawn lists in `data/luminous_monsters/neoforge/biome_modifier/` and hides its spawn eggs (`compat/DisabledModContent#isHiddenCreativeItem`). **Async Locator Refined** (`async-locator-refined(required)`, same slug on both platforms; MIT) is a hard dep too: it runs the structure searches behind explorer-map trades and loot, dolphins, Eyes of Ender and `/locate` off the server thread, where one search in DT's world froze the server for minutes. DT passes map offers through its trade scaling unchanged (the mod fills the map in place) and drops map trades if the mod is missing (`difficulty/StructureMapListings`). Audit: `modpack/audits/async-locator-refined.md`. **Creeper Overhaul** (`creeper-overhaul(required)`, plus its libraries
`geckolib(required)`, `resourceful-lib(required)`, `resourceful-config(required)`; same slugs on both platforms) is a
hard dep too: 16 biome creepers for carriage rooms. Its natural spawns wait for their room level
(`event/NaturalSpawnLevelGate`), and a biome keeps the vanilla creeper until one of its own creepers unlocks: DT
empties the mod's `remove_vanilla.json` and the gate drops `minecraft:creeper` instead (the everywhere cave creeper
does not count). `client/render/VanillaCreeperRendererClient` keeps the vanilla creeper's vanilla model. Audit:
`modpack/audits/creeper-overhaul.md`. **Deeper Darker** (`deeperdarker(required)`, same slug on both platforms) is a hard dep too: Lap 2's Deeper Dark pass (`nether:otherside` in the order) copies real Otherside chunks into its core, bedrock floor and roof included (`worldgen/OthersideCore`, stamped by `feature/NetherCoreStamp`), labels it with the Otherside biomes (`density/NetherCoreBiomes`), sites the mod's Ancient Temples there (`structure/BandOthersideStructures`), and gives the train its own phase (`TrainPhase.DEEPER_DARK`: sculk track/tunnels re-skinned by `scripts/deeper-dark/reskin-nether-templates.py`, the `deeper_dark` stage, the `sculkmobs` room). It joins the BetterNether slot before it: back-to-back Nether slots keep one unbroken range of deep-dark mountains between their cores (`CycleLayout#netherJoinedBefore`, `WorldGenCycle#netherShapeOffset`). `NetherBand.isOthersideAt` is the one test Nether-only behaviour (ghasts, fog, music, portals, fortresses) stands aside on. Lap 1 of every cycle is
overworld → Nether → WWOO → one End band (1200 vanilla, then 2000 BoP — two back-to-back `end:` slots join into one
band with a single void fade, each piece its own pass/look) → upside-down; Lap 2 is BoP → BetterNether → Deeper Dark (joined to it) → Lost City (its
own `legacy:wwoo:` run — an order may hold several; it wears WWOO decoration, and its buildings start on the Nether's exit
mountains via `CycleLayout#legacyLeadIn`; the track is flattened only where it would cut a mountain — `density/UpsideDownTrackFlatten#mountainGate`, also in the upside-down band; its buildings fade in from the foot of the Nether's fall, 15% of the grid there rising to full 2900 blocks on, none on the range (`LostCityStructures#density`, `#fallFoot`; a 2.4% sprinkling also lands in Lap 1's WWOO stretch), start in every overworld biome, oceans included, seated on the footprint's 30th-percentile floor, with vanilla adaptation off and a fill-only beard instead, yielding their natural pad and air to WWOO's terrain and water, which climb over and flood them — all of that fit lives in the jarJar'd sibling **Lost City Terrain Fit** (`bh679/lostcityterrainfit-mc`; it seats DT's own buildings as well as Big Lost City's, on the sea floor in water with footings to the ground; its seat inject runs ahead of `StructureBasementMixin`'s, and DT vetoes its `lostcityterrainfit:all_biome/*` copies — `LostCityStructures#isTerrainFitCopy`)) **Two kinds of building stand there:** Big Lost City's, placed exactly as shipped (the mod is All Rights Reserved, so no DT processor is ever attached to one of its templates — `LostCityStructuresTest#noDtPoolNamesBigLostCity` pins it), and **DT's own** (`dungeontrain:lost_city/<name>`: office tower, apartment block, hotel, hospital, civic hall, shopping strip, railway station, petrol station, radio mast, water tower, overpass, cooling tower, silos, a leaning tower, a fallen block and a snapped tower), generated by `scripts/lost-city/build-templates.py` from recipes in `scripts/lost-city/lostcity/archetypes/` and rolled per placement into designs — `lost_city_stretch` (taller/shorter/wider/podium/setback), `lost_city_swap` (recolour/decay), `lost_city_bite`, `lost_city_facade`, `lost_city_truncate` — by the processor lists `scripts/lost-city/generate-variants.py` emits; CI runs both with `--check`, and `LostCityTemplatesTest` asserts the stretch finds the manifest's floor/bay periods. See `scripts/lost-city/README.md`) → BetterEnd. From the second cycle on, Lap 1's Nether takes the Biomes O'
Plenty look (`nether:vanilla>bop` in the order — a vanilla + BoP TerraBlender region mix in
`density/NetherCoreBiomes`; the BoP End is sampled from `worldgen/BopEnd`) (`worldgen/SecondLapOverworld`;
`/dungeontrain debug overworld-laps` / `nether-passes` list each lap's stretches and biomes). WWOO is confined at feature placement plus vanilla
"twins" for its biome colours/climate/spawns outside the stretch, BoP at biome choice — see
`worldgen/VanillaBiomeFeatures`, `worldgen/VanillaBiomeTwins` and `worldgen/density/OverworldStretchBiomes`.
On top of those, `modpack.config.json` → `optional_mods[]` bundles the siblings (each carrying
`dependency_type: required` + a `gradle_property` floor) and the companions, each with a
`required` flag.
⚠️ In the CurseForge app `required:false` ships a mod **OFF** (opt-in), not on — a companion
that should be **on by default must be `required:true`**. See `modpack/README.md` §"Enabled vs
disabled by default" for the two-tier roster (enabled: AppleSkin/FerriteCore/ModernFix/
Advancement Plaques + inert library dep Iceberg; opt-in: Mouse Tweaks/Distant Horizons/
Effortless Building). Library deps of a bundled mod ship `required:true` so the dependent
loads (Advancement Plaques needs Iceberg).

- Source + config live in `modpack/` (see `modpack/README.md`); CurseForge upload uses
  `CURSEFORGE_TOKEN`, Modrinth upload reuses `MODRINTH_TOKEN`.
- **Sable-pin coupling:** when you bump `sable_version` in `gradle.properties`, also update
  `modpack/modpack.config.json` → `sable.file_id` (CurseForge) **and** `sable.modrinth_version`
  (Modrinth) — both modpacks pin Sable to the tested version. Flagged in `gradle.properties`.
- **Modrinth mod-page installs follow the pack's pins:** after every upload `release.yml` runs
  `scripts/modpack/pin-modrinth-deps.py`, which sets each required third-party Modrinth dependency of
  the new DT version to its `modrinth_version` here (siblings are `"modrinth_pin": false`). Without it the
  Modrinth app installed the newest of everything (Nov 2026: Sable 2.0.6, Vista 5.6.12 broke DT). So a pin
  bump changes mod-page installs too. Repair a release whose pin step warned with
  `gh workflow run pin-modrinth-deps.yml -f version_id=<id>`. See `modpack/README.md` §"The same pins apply".
- **Hybrid siblings (KT/DB/SFF = Keep Trim, Dungeon Backup, Sable Fence & Trapdoor Fix; also Stream Detect, DPI Bypass Detect, Pigman Villagers, Lost City Terrain Fit — CF project 1717775, Discord Presence — CF project 1573749, Dungeon Train Mod Verification — CF project 1738856, Dungeon Totems — CF project 1800270, MC Java Safety Check — CF project 1817670):** jarJar'd inside the DT jar
  (so Modrinth + manual installs have them built in) AND declared `<slug>(required)` on **CurseForge
  only** + shipped as CurseForge modpack Includes (`curseforge_only: true` in `modpack.config.json`,
  which keeps them out of the `.mrpack`). When the CF app installs the top-level copy, NeoForge's
  JarSelector drops the nested one. No Modrinth listing/relation/`SiblingMod` entry by design.
  **Exception — the CurseForge jar:** `./gradlew build` makes a second jar,
  `dungeontrain-<v>-curseforge.jar` (`gradle/curseforge-jar.gradle`), with Stream Detect + DPI Bypass
  Detect left out of jarJar; `release.yml` uploads it to CurseForge only (`curseforge-files`) and attaches it
  to the GitHub Release so `reupload-curseforge.yml` can recover with it. CurseForge's scanner flagged DT
  (ticket 397620) and whitelists classes by hash, so DT's CF files stop carrying those two add-ons' code.
  Deptest Cases S/T cover it; `checkCurseforgeJar` (in `check`) asserts it drops exactly those two.
  Deptest Cases A (top-level present) and G (nested only) cover both layouts. Keep Trim is hybrid
  only because its Modrinth listing is still in review (it was fully external 0.863.0–0.908.0).
- **Sable Mob Paths (`bh679/sablemobpaths-mc`):** jarJar'd into every DT jar, no listing, no modpack entry. It gives CurseForge players mob pathing across carriages, and villagers that work, sleep and raid on them, because Sable Pathfinder (All Rights Reserved) isn't listed there, and turns itself off when Sable Pathfinder is loaded. **It is clean-room: never open Sable Pathfinder's source or decompile its jar** (its `CLEANROOM.md`). Develop and test it with `-PnoSablePathfinder`. On a Sable bump, re-run its `scripts/verify-mixin-targets.sh`.
- **Sable Mount Fix (`bh679/sable-mount-fix-mc`):** jarJar'd into every DT jar, no modpack entry (listings in review: CurseForge 1905192, Modrinth `tmx5FzJa`). Client part: lets players ride saddled mounts on the moving train. Also client: a boat or minecart nobody is steering stays on its spot on screen (it slid back and jumped forward every 3 seconds). Server part: stops the server putting a mount back when the rider sees the train slightly behind, which left it behind in multiplayer. On a Sable bump, re-run its `scripts/verify-sable-targets.sh`, then ride a horse against a carriage's rear wall on a server with 100 ms of delay, and park a boat on a carriage.
- **Dungeon Perks (`bh679/dungeonperks-mc`):** the perk system, a required download on both stores (CurseForge 1883911, Modrinth `bp6emQG3`) and in both modpacks, NOT bundled. Two differences from AIN/AIS/PMOB/ECP/TE: its Modrinth version is pinned (`"ours": true` instead of `modrinth_pin: false`), because it accepts exactly one Sable build. So on a Sable bump release Dungeon Perks first, then raise `dungeonperks_min_version` and refresh its modpack pin with DT's bump. CurseForge can give players a newer one than their DT was built with, so its releases must keep working with older DT versions.
- **Dungeon Totems (`bh679/dungeontotems-mc`):** a hybrid sibling: jarJar'd into every DT jar, and on CurseForge (1800270) also `dungeon-totems(required)` plus a `curseforge_only` modpack Include. Its Modrinth listing (`dungeontotems`) still awaits approval; when it lands, drop `curseforge_only` and add `dungeontotems(required)` to the Modrinth dependencies. `compat/DungeonTotemsBridge` lands a Void Totem save on the nearest front pad of the train. DT's loot carries `dungeontrain:random_totem` (weights in `data/dungeontrain/loot/random_totem.json`, `editor/RandomTotemTable`) wherever it had a vanilla Totem of Undying, except ominous vaults, which keep the vanilla one, and green vaults, which have both (`RandomTotemLootTest`). Evokers drop by the same weights (`compat/EvokerTotemLootModifier`, after Dungeon Totems' own modifier). No Void Totem anywhere before the first End band (`editor/VoidTotemGate`). Trade values follow the weights: the rarest is worth a quarter of a vanilla totem, heavier ones proportionally less (`TradeEverythingBridge#totemValue`). Audit: `modpack/audits/dungeontotems.md`.
- **Sibling-mod floors:** AIN/AIS/PMOB/ECP/TE (+ hybrid KT/DB/SFF) each have TWO versions in `gradle.properties`.
  `<mod>_version` is what DT compiles/dev-runs against and the auto-release cascade bumps it every
  tick; `<mod>_min_version` is the floor end users must clear, rendered into `neoforge.mods.toml`
  as `[x,)`. They are separate on purpose — if mods.toml tracked `<mod>_version`, every cascade
  tick would silently raise the bar on players and invalidate the modpack's pinned sibling build.
  **Raise a floor only deliberately** (when DT starts calling a newer seam), and when you do, also
  refresh that mod's `version` + `file_id` + `modrinth_version` in `modpack.config.json`.
  Enforced by `check-pins.py`, which asserts modpack pin ≥ floor.
- **Adding any new mod ⇒ run the audit in [`modpack/newmod.md`](modpack/newmod.md) first.**
- **New companion ⇒ add both pins + mod dependency:** when you add an `optional_mods` entry to
  `modpack/modpack.config.json`, give it a `slug` + `required` flag + `modrinth_project` +
  `modrinth_version`, and add `<slug>(optional)` to `release.yml` `curseforge-dependencies`.
  For a hard dependency (a sibling mod) use `dependency_type: required` in the config and
  `<slug>(required)` in release.yml instead. Note `required` (pack ships it ON) and
  `dependency_type` (mod won't load without it) answer different questions — don't conflate them.
  **Also give it `mod_ids`** — the REAL modIds its jar loads (`python3 scripts/modpack/check-mod-ids.py
  --fill` reads them from the pinned jar). Every modpack mod, sibling and declared dependency is
  **auto-whitelisted for fair play at build time** (`gradle/approved-mods.gradle` →
  `generateApprovedMods`); opt a mod out with `"whitelist": false` — Gate 3 step 3b asks the user.
  Hand-judged third-party approvals live in `src/main/whitelist/approved_mods.curated.json`.
  Enforced in CI (`modpack-checks` job in `build.yml`): `check-relations.py` (CurseForge dep) +
  `build-mrpack.py --check-config` (Modrinth pins present) + `check-pins.py` (Sable chain +
  sibling floors) + `check-overrides.py` (allowlist for `modpack/overrides/`) +
  `check-mod-ids.py` (`mod_ids` present, and `--verify` against the pinned jars) +
  `check-cf-game-versions.py` (every CurseForge `file_id` is a 1.21.1 NeoForge file; `--verify`
  reads the Modrinth jar, so a wrong CurseForge file slips past it).
- **`modpack/overrides/` is allowlisted.** The tree ships verbatim to every player, so a config
  file DT holds to its defaults landing there would put the whole player base into Free Play
  (`adventureitemstats.properties` → `AisDataIntegrity`). `check-overrides.py` fails CI on any
  file not in its `ALLOWED` list — adding an override means allowlisting it deliberately.
- **A CurseForge upload returning 200 is NOT a publish.** CurseForge validates the manifest
  asynchronously and can reject the file afterwards (`Invalid manifest.json file: 500 - "…An
  unhandled exception occurred…"`), leaving the workflow green and the release missing from the
  pack — this is how the pack silently fell 13 releases behind in Aug 2026. `release-modpack.yml`
  now polls the public listing after uploading (`scripts/modpack/reconcile.py --verify`) and fails
  the run if the version never appears. `modpack-reconcile.yml` re-checks hourly as a backstop.
  Run the drift report any time with `python3 scripts/modpack/reconcile.py`.
  A 2026-08-22 re-upload of the identical rejected manifest was **accepted**, so those rejections
  were a transient CurseForge fault — missing versions can be recovered by re-uploading.
  ⚠️ **Set the `CURSEFORGE_API_KEY` secret.** Without it the check reads the cached cfwidget
  mirror, which lagged 30+ min in testing; a cache can't prove absence, so `--verify` looks once,
  reports INCONCLUSIVE and won't fail (or wait). With the key it is authoritative and polls.
  So a quick green verify run without the key says nothing: the public listing hides held and
  rejected files. Setup and test steps: `modpack/README.md`.
  The **mod** jar is checked off the release's critical path: `release.yml` fails only on a
  missing upload file id, then dispatches `verify-curseforge-upload.yml` (300-min wait), which
  with the key polls that file's own status (`reconcile.py --file-id`). Red means rejected (or
  the key was refused); recover with `reupload-curseforge.yml`. Green with a "still under review"
  or "UNKNOWN" warning is NOT a rejection, so don't re-upload. A rejection after the 300 min goes
  unnoticed. (Until Oct 2026 `release.yml` polled for
  30 min itself, which was ~30 of every release's ~34 minutes.)
- **Modrinth mod upload failed?** `release.yml` goes red at its last step ("Check the Modrinth upload").
  Recover with `gh workflow run reupload-modrinth.yml -f tag=v<version>`, `-f dry_run=true` first: it uploads
  the release's jar to Modrinth only, pins its dependencies and publishes the Modrinth modpack.
- Both publish scripts retry transient 5xx/transport failures via
  `scripts/modpack/lib/upload-retry.sh` (never 4xx — a bad payload stays bad).
- Manual test: `gh workflow run release-modpack.yml --ref <branch> -f tag=v<ver>
  -f dt_file_id=<id> -f dry_run=true` (CurseForge); `gh workflow run
  release-modpack-modrinth.yml --ref <branch> -f tag=v<ver> -f dt_modrinth_version=<id>
  -f dry_run=true` (Modrinth).

---

## Auto-Release Cascade

After every real release, an automated tapering cascade of ~22 micro-releases fires over
the following 14 days (hourly for 4h → every 5h for a day → daily for 2 weeks). Each tick
prefers, in order: **AIN one-step dependency bump** → **AIS one-step dependency bump** →
**PMOB one-step dependency bump** → queue item → mode-dependent fallback. Sibling-mod
bumps run `./gradlew build` to verify before committing; failures revert (with
`SKIP_AIN=1` / `SKIP_AIS=1` / `SKIP_PMOB=1` set) and the tick
falls through. In `always` mode the fallback nudges a sandbox loot-table weight
("auto-balancing"); in `with-content`, `ain`, and `ais` modes the cascade stops itself
when there is nothing to do, waiting for the next real release to resume.

See `.github/auto-release/README.md` for the full schema, cadence table, mode matrix,
and queue example.

### Gate exception

Auto-release cascade commits skip Gates 1–4 by design. They are authorised in advance by
the act of merging the cascade system itself. Do not treat individual cascade ticks as
gateable changes — they are scheduled, not requested.

### Manual interaction

| Want to … | Do this |
|---|---|
| Add a new content drop to the cascade | Open a normal PR adding an object to `.github/auto-release/queue.json` `pending[]` |
| Switch cascade mode | `gh variable set AUTO_RELEASE_ENABLED --body <always\|with-content\|ain\|ais>`. `always` is the current default; `with-content` only releases when there is sibling-mod (AIN/AIS/PMOB) or queue content; `ain`/`ais` only release for that sibling's catch-up. |
| Tune cadence (frequency / count per tier) | `gh variable set AUTO_RELEASE_CADENCE --body '{"tiers":[...]}'`. JSON shape and defaults in [.github/auto-release/README.md#customising-cadence](.github/auto-release/README.md). Unset / malformed → defaults. |
| Pause the cascade (hard kill — blocks scheduled + force dispatches) | `gh variable set AUTO_RELEASE_ENABLED --body false` (or set via Settings → Variables). Resume with `gh variable delete AUTO_RELEASE_ENABLED` or pick a mode. |
| Force-fire a tick manually | `gh workflow run auto-release.yml -f force=true` (still respects the kill switch) |
| Preview without releasing | `gh workflow run auto-release.yml -f dry_run=true` |
| Resume a stopped cascade | Ship the next real release. `auto-release-reset.yml` clears `cascade_stopped` and re-anchors `state.json`. |

### Discord notifications

Cascade ticks **do not** notify Discord. The cascade dispatches `release.yml` with
`notify_discord=false`, so the ~22 micro-releases per cascade skip the webhook
entirely. Modrinth and CurseForge uploads still happen — only `#minor-updates`
stays quiet.

Real (operator-dispatched) releases default to `notify_discord=true` and continue
to ping Discord. Pass `-f notify_discord=false` on a manual dispatch to silence a
specific release (e.g. a quick hotfix that doesn't warrant a server-wide ping).

---

## Documentation (Product Engineer)

After Gate 3 merge, update the relevant wiki page in `github.com/bh679/dungeon-train-mc/wiki`:
- New blocks/items/entities → `Features.md`
- Sable interactions or quirks → `Compatibility.md`
- Build/dev environment changes → `Development.md`
