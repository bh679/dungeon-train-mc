<!-- gate: gate-3-merge (Dungeon Train add-on) | version: 2.6.0 -->
# Gate 3 — Merge Approval (Dungeon Train add-on)

**Follow `~/.claude/playbooks/gates/gate-3-merge.md` first.** This file only adds the Dungeon Train
steps below; everything else (PR, report structure, approval, cleanup, docs) comes from there.

## Extra Agent Actions (before entering plan mode)
**A. Draft + log the changelog entry** — unless the change is purely non-player-facing
(CI/tooling/docs/refactors), draft a curated, player-facing summary and run
`scripts/release-notes/append-entry.py` on the feature branch (plus `--highlight` bullets and
`--pr <number>`), then commit and push so the entry is in the PR diff. It writes one new file,
`.github/release-notes/unreleased/<id>.json`, so it can't conflict with other PRs or a release;
never edit `changelog.json` by hand. The shipped version is computed automatically. See
`.github/release-notes/README.md`.
- **Pick the tags yourself, from the diff** — you know what the change is *about* better than any
  keyword rule, and there is none. Run `append-entry.py --tag-guide`, answer its one question per
  tag, and pass `--tag <tag>` for each yes (or `--no-topical-tags` if only the type-derived tag
  applies — the script refuses to run without one or the other). Tag the subject, not what the
  prose mentions: "rides the train" is not `train`, "other players' books" is not `multiplayer`.
- **Major entry → Bilibili text:** a `--major` entry also gets its Bilibili video upload (title, description,
  tags, each in Chinese and English) with `scripts/release-notes/set-bilibili.py --id <id> --file <json>
  --by "<your model, e.g. Claude Opus 5.5>"`; the dp-relay Bilibili posts page shows it ready to paste, with who
  wrote it. Limits and format: the script's docstring.
- **Addresses:** if the change fixes or improves a player-reported issue the death-screen bug
  report offers — lag, or the train vanishing / derailing / duplicating — pass
  `--addresses lag` and/or `--addresses train_vanished`. Players who report that issue on an
  older version are then told this release addresses it.

**B. Modpack whitelist check** — if the diff adds an entry to `modpack/modpack.config.json`
(`optional_mods[]`), or changes an entry's `mod_ids` / pin: every mod the modpack ships is
**auto-approved for fair play** (the `generateApprovedMods` build task reads `mod_ids`), unless
the entry says `"whitelist": false`. Run `python3 scripts/modpack/check-mod-ids.py --fill` (new
entry) or `--verify` (bumped pin), then ask the user in the report: "`<name>` (`<mod_ids>`) will
be whitelisted for fair play — keep, or mark `whitelist: false`?" Creative/building-focused mods
are the usual candidates for an opt-out. Record the answer in the entry before merging.

**C. Minimum supported version** — if Brennan calls the change a hack fix, mark it on the relay
right after the merge: `node scripts/mark-hack-fix.js --pr <number>` in **dp-relay** (private). The
relay raises each launcher's minimum version once that build is listed there; builds below it play
Free Play, lose online play (uploads refused, pools empty) and must update; older builds hear it
from the relay. Never put the mark, or which PRs got one, anywhere in this public repo.
`--unmark <number>` undoes a wrong mark; `--list` shows marks and floors. Once the floor moves,
`unlist-unsupported-versions.yml` unlists the Modrinth versions below it (hourly while the repo
variable `UNLIST_UNSUPPORTED` is `true`); CurseForge files are archived by hand from the script's
`--curseforge` list.

## Extra Report Content
- **The changelog entry first** (as the template requires), with its tags and `--addresses`
  choice. The user must confirm the notes before the merge — leaving them in the diff is not enough.
- The modpack whitelist answer from step B, if it applied.

Approval includes sign-off on the changelog notes.

## After Merge: Wiki pages
- New blocks/items/entities → `Features.md`
- Sable interactions or quirks → `Compatibility.md`
- Build/dev environment changes → `Development.md`

## Never
- Never bump `mod_version` on the branch, except a breaking MAJOR. `version-bump.yml` does it on main
  after the merge (CLAUDE.md § Versioning).
- Never propose, suggest or ask about a leaderboard reset. Only when Brennan raises it first.
- Never run `git tag` or push a tag. Tags come only from `release.yml`.
