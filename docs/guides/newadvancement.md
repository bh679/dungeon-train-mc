# How to add a new advancement

For a new Dungeon Train advancement, or a rename, re-parent or re-word of an existing one. The
design is prototyped in the advancement editor before Gate 1 (see
[.claude/gates/advancement-prototype.md](../../.claude/gates/advancement-prototype.md)).

## The rules

| Rule | Detail |
|---|---|
| **Counts towards the Everything Burrito** | Every new advancement counts, **unless it is in The Secrete Menu** (`secrete_menu/`, the backwards journey, which is never required). Outside the Dungeon Train tab the default is *not* counted, so set it in the editor: tick it in **Everything Burrito** paint mode, or click its Everything Burrito line. It lands in `advancement_tabs.json` → `burrito` as `true`. |
| Keep ids stable | Renaming changes the title, never the id. A new id orphans every earn, first record and leaderboard credit. A new advancement that takes an old one's name gets a new id; the old one keeps its own. |
| A hint for every one | `advancements.dungeontrain.<tab>.<name>.hint` in `en_us.json`. A hint, not a recipe. |
| Hidden stays hidden | A `"hidden": true` advancement is never named in public text: changelog, PR title, branch or commit (memory: hidden advancements stay hidden in notes). |
| All 20 locales | New or reworded title, description or hint: every locale, with provenance restamped. |
| No long dashes | None in player-visible text. |

## Steps

1. **Prototype** in the editor (`python3 scripts/advancements/editor/serve.py`, port 8833, or
   another port if that one is taken by another worktree). Set tab, parent, icon, title,
   description, hint, visibility, and **Everything Burrito: counts** (see the rule above). Show the
   screenshots; don't save until Gate 1 is approved.
2. **Save** from the editor (Save & commit also regenerates the Everything Burrito golden list), or
   apply a "Copy changes" file with `python3 scripts/advancements/editor/apply.py <file>`.
3. **Fix up what the editor drops on a brand-new advancement.** Save to repo writes `hidden: false`,
   a `minecraft:impossible` criterion and no `.hint` key. Rewrite the JSON's criteria and `hidden`
   flag by hand and add the hint key. The icon picker lists no `dungeontrain:` items, so a DT item
   icon only draws once the JSON is saved.
4. **Wire the trigger.** Most use `dungeontrain:gameplay_action` with an `actionId` fired from the
   code that sees it happen (`ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "<id>")`);
   list the new id in `GameplayActionTrigger`'s javadoc.
5. **Guard lists.** An Enchiridion advancement goes in the hand list in `EnchiridionAdvancements`
   (`EnchiridionAdvancementsTest`). A trigger type not used before goes in `ProgressCreditingGrants`
   (`ProgressCreditingGrantsTest`).
6. **Golden list.** If the burrito set changed and you didn't use Save & commit, regenerate
   `src/test/resources/advancement/burrito_required.txt` with
   `python3 scripts/advancements/editor/test_apply.py --regen-golden`.
7. **Locales.** All 20 locales, then restamp provenance.
8. **Gate 2 evidence.** The server log line "has made the advancement". `DevShotRequest` hides the
   HUD, so it never captures the toast.
