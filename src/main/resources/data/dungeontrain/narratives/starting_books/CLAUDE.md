# Starting Books — Writing Guide

Authoritative instruction set for drafting Dungeon Train **starting books** (the welcome / lightning-strike books) — schema, page mechanics, context routing, and the per-book drafting workflow.

Follow this guide when writing starting-book content.

> **Previewing while you write:** `python3 scripts/books-editor/serve.py` opens a local editor that renders any book on the vanilla page — same paginator, same 256-char budget, same ~19×14 visible page — and writes your edits straight back to these files. It is the fastest way to see where the page breaks actually land. See `scripts/books-editor/README.md`.

> **What a starting book is:** A one-off written book handed to the player at a defining lifecycle moment — first login, new world, joined world, respawn. Delivered via in-game lightning strike, opened once, then burned on close. The player sees ONE variant of ONE book per fire, picked from a context-specific pool with fallback to the DEFAULT pool. Unlike narrative letters there is no progression; unlike random books there is no chest-loot context. Starting books are the **mod creator speaking directly to the player** at a charged moment.

---

## 1. Context routing — the most important thing to know first

This folder is partitioned by **lifecycle context** via subfolders. The subfolder a book lives in determines when it can be rolled.

| Subfolder | Context | Fires when |
|---|---|---|
| (root) | `DEFAULT` | First-ever play of the mod on this machine. Also the fallback when any other context pool is empty / zero-weight. |
| `new_world/` | `NEW_WORLD` | Player has played the mod before (gamedir marker present) but this world has no other welcomed players yet. |
| `joined_world/` | `JOINED_WORLD` | First login on a multiplayer world where at least one other player has already been welcomed. |
| `respawn/` | `RESPAWN` | Every non-End-conquered respawn. RESPAWN pool **cycles** — each (book, variantIndex) tuple is only shown once per world until exhausted; then widens permanently to RESPAWN + DEFAULT. |
| `nether/` | `NETHER` | First login of a run that *starts* in the Nether. Per-installation playlist — each (book, variant) shown once, then falls through to the lifecycle welcome. |
| `end/` | `END` | Same, for runs that start in the End. |
| `cursed/` | `CURSED` | A Death Note curse **this player wrote** has landed in its target's world, and the ending was never reported. Also the fallback when an outcome folder below is empty. |
| `cursed_fulfilled/` | `CURSED_FULFILLED` | …and the author's echo killed the target. |
| `cursed_defied/` | `CURSED_DEFIED` | …and the target killed the author's echo. |
| `loved/` | `LOVED` | A **Love Note** this player wrote has landed and the ending was never reported. Unlike `cursed/`, this is the *good* ending — no ending reported means there was no fight. Also the fallback when an outcome folder below is empty. |
| `loved_betrayed/` | `LOVED_BETRAYED` | …and the target killed the echo that came to love them. |
| `loved_turned/` | `LOVED_TURNED` | …and the echo killed the target. Only reachable when the target attacked first and it defended itself. |
| `perks/` | `PERKS` | Every welcome strike from the player's first life with an unlocked perk, ahead of every other context, until they have read it or eaten 10 Cosmic Apples. Then it joins the DEFAULT rolls, counted as already read (so it only comes up once every welcome book is read). Never given while perks are off. Not part of any collection milestone. Code: `narrative/PerkWelcomeBook`, `event/PerkWelcomeBookEvents`. |

Fallback rule: an empty or zero-weight context pool falls through to DEFAULT. So if you ship no `respawn/` books, every respawn rolls from DEFAULT. **The six note-story folders are the exception** — they never fall through to DEFAULT (an outcome folder falls back to its own kind's no-outcome pool, `cursed/` or `loved/`, and if that is empty too the story is skipped for that life), because handing out a cheerful welcome book in place of a note's story would be worse than handing out nothing. A curse never falls back to love prose, or the reverse.

### The note-story folders in detail

Note-story books are the only starting books that are *earned*, and the only ones written as templates. Everything below applies to both kinds; `CursedBookFactory` serves both, routing on `NoteKind` + outcome.

- **When:** as mail. Once the note lands, the author's mailbox turns up on the train (or lights up) and hands the story over, ahead of any book replies. Note stories never take the welcome strike.
- **One story per note:** reading the book retires that note's story permanently. An unread book just burns and the same story comes back in the mailbox next life. A player with several landed notes gets one book per press, oldest first.
- **Cycling:** the variant shown is one this installation hasn't seen before where possible, so a serial author gets fresh prose each time. The two kinds keep **separate** seen-stores (`cursed_starting_books` / `loved_starting_books`), so a curser's history never consumes a lover's fresh prose.
- **Not part of any collection milestone** — see `StartingBookContext.achievementSetId()`. Don't write one assuming players will "collect" it.
- **Voice, cursed:** the reader is the *curser*. They wrote a name in a book and the name came true. Don't congratulate them, and don't scold them — the corpus's warm-unreliable narrator has more than enough room to sit with what they did.
- **Voice, loved:** the reader wrote a name *kindly* and then died before anything came of it. These sit with **love they weren't there for**: something with their face was good to someone on their behalf, in a world they will never see, and all they get is the report. `loved/` should be the warmest thing the mod says to a player and should still ache. `loved_turned/` must neither blame the author nor let them off — the target swung first.

Code: `narrative/CursedBookFactory` (routing + tokens, both kinds), `narrative/CursedStoryPool` (what landed, carrying its `NoteKind`), `mail/NoteStoryMailSource` (mailbox delivery). Dev: `/dungeontrain debug mailbox mail note [death|love] [outcome]`.

---

## 1b. Tokens — note-story books only

A note-story variant (cursed or loved) is a **template**. These tokens are substituted (everywhere they appear, in the body **and** the title) before the book is built:

| Token | Becomes | Notes |
|---|---|---|
| `%TARGET%` | The name the author wrote on page one | Falls back to `someone` when the relay has no name |
| `%CARRIAGE%` | The carriage the author died at, where their echo lay in wait | Can be negative (behind the origin) |
| `%DAYS%` | Whole days the echo waited between the author's death and finding its target | `0` when unknown or under a day — write it so "0 days" still reads ("%DAYS% days later" → prefer "after %DAYS% days" phrasings that survive zero, or avoid the token) |
| `%STORY%` | The whole encounter as second-person prose — gear, beats and ending in one block | Can run to several sentences, so give it its own page. Vanishes cleanly when the note has no journal (older relay, target logged out) — don't write punctuation that dangles without it |
| `%GEAR%` | Just the gear the echo was still carrying, as its own sentence | Renders like "It still carried a netherite axe." — put it on its own line, not mid-sentence |
| `%ENDING%` | Just the closing line of the encounter | Use when you want the ending without the full `%STORY%` block |

Tokens are literal — no spacing or case variants. `%target%` will NOT substitute.

`%PAGE%` is NOT one of these: it is the page break (Section 3), read by the paginator after substitution, and it is the same in every book and every locale.

Remember the 32-char title clamp applies **after** substitution: `Cursed: %TARGET%` can overflow with a 16-char username. Prefer tokens in the body.

Preview any note-story variant in-game without owning a landed note. Note the command lives under
`/dungeontrain` — `NarrativeCommand.build()` is attached as a child of `TrainCommand`, so a bare
`/narrative …` is "Unknown or incomplete command":

```
/dungeontrain narrative startingbook fire cursed
/dungeontrain narrative startingbook fire cursed_fulfilled
/dungeontrain narrative startingbook fire cursed_defied
/dungeontrain narrative startingbook fire loved
/dungeontrain narrative startingbook fire loved_betrayed
/dungeontrain narrative startingbook fire loved_turned
```

That fires against a stub story (your own name, your current carriage, 3 days) and consumes nothing.
The loved contexts stub gift beats rather than blows, since a Love Note echo never opens hostilities.

**Pick the right subfolder before drafting.** A book about "joining your friend's world" belongs in `joined_world/`. A book about "ahhh a brand new world" belongs in `new_world/`. A book about "back from the dead" belongs in `respawn/`. A generic welcome belongs in the root (DEFAULT).

Resolution code: `StartingBookEvents.resolveLoginContext` decides the context at strike-fire time, not enqueue time. Registry sub-pools: `StartingBookRegistry.POOLS`.

---

## 1c. Tiers — top-level welcome books only

The top-level books are delivered in **tiers** (`"tier": N`, code `narrative/StartingBookTiers`):

- A welcome roll draws from the **lowest tier that still holds a book this player hasn't read**, and only from that tier's unread books (weighted by `weight`). Tier 2 never appears until every tier 1 book has been read, and so on.
- A book counts as read once **any** of its variants has been opened and closed.
- Once every book is read, the roll is the plain weighted pick over the whole folder.
- Progress is per player **per installation** (`PlayerPlayedMarker`, key `welcome_books_read`), because every death starts a fresh world.
- Tiers apply wherever a roll lands in the top-level pool, including every respawn while `respawn/` is empty. Other folders ignore `tier`.

Current order:

| Tier | Books |
|---|---|
| 1 | `questions` |
| 2 | `brennan_intro` |
| 3 | `a_paper_algorithm`, `blank_pages`, `infinite_vs_repeat`, `journey`, `lighting`, `looking_for_answers`, `more_questions_next_time`, `what_is_an_end` |
| 4 | `meme_start`, `description` |

A new top-level book must declare its `tier` (`StartingBookTiersTest` pins every file's tier). Dev: `/dungeontrain narrative startingbook list` shows your current tier and which books you've read; `startingbook reset` starts you at tier 1 again.

---

## 2. The JSON shape

Same schema as random books (the registry shares the `RandomBookFile` record):

```json
{
  "id": "filename_slug",
  "title": "Book Title",
  "author": "Author Name",
  "generation": 0,
  "weight": 1,
  "tier": 3,
  "variants": [
    "First variant body — a complete welcome…",
    "Second variant — same moment, different take…"
  ]
}
```

Rules:
- **Filename must be a valid Minecraft ResourceLocation path** — `[a-z0-9._-]` only. No spaces, no uppercase, no punctuation outside that set. The registry will skip-and-warn on invalid filenames (e.g. `"lighting copy.json"`) rather than crashing — but the book won't load. **Author paper-cut to watch.**
- **Filename matches `id`** — snake_case.
- `title` omitted or `"Untitled"` → basename is used as the title.
- `author` omitted → defaults to `"Anonymous"`. In practice every shipped starting book is authored by `"Brennan Hatton"` — see Section 8.
- `generation` — vanilla 0..3 (silently clamped). Use `0` unless the conceit calls for an aged / passed-down book (rare for starting books).
- `weight` — integer ≥ 0. `1` is baseline. See Section 7.
- `tier` — **top-level (DEFAULT) books only.** Integer ≥ 1, default `1`. Delivery order — see Section 1c. Read from the English file only; locale copies never need it.
- `variants[]` — **required, non-empty**. Each variant is a **complete book body**; the runtime picks ONE per fire.

**Read the existing corpus first.** Before drafting anything new, read every `.json` file in this folder ([starting_books/](.)) end-to-end, including the subfolders ([new_world/](new_world), [joined_world/](joined_world), and [respawn/](respawn) when it has content). The shipped corpus is the style reference — absorb the voice (recursive trinity questions, meta self-awareness, Brennan-as-narrator), page composition, and tone. Treat this as mandatory context, not optional background.

Loader path: `RandomBookCodec.java` → `RandomBookFile` → `StartingBookFactory.buildUnstampedBook`.

---

## 3. Newline semantics — DIFFERENT FROM NARRATIVE / RANDOM BOOKS

Starting books use **`paginateExplicit`** instead of the flow paginator. This means **a line holding exactly `%PAGE%` is a hard page break**, fully author-controlled — and every newline is content, so blank lines can go anywhere, in any number.

| In JSON | Meaning | In rendered book |
|---|---|---|
| `\n` | Single line break | Forces a new line on the current page |
| `\n\n`, `\n\n\n`, `\n\n\n\n`… | Blank lines | That many empty lines, on the page, verbatim — including at the top, to start the text lower down |
| a line that is exactly `%PAGE%` | **Hard page break** | Always starts a new page |
| two `%PAGE%` lines in a row | **Blank page slot** | An empty page between two real pages |

Practical consequences:
- **You design the pagination directly.** Every `%PAGE%` is a page boundary you authored. The paginator does NOT pack short paragraphs together — each chunk between page breaks is its own page, full or sparse.
- **Blank pages are a tool.** See `blank_pages.json` for the canonical pattern: dense use of `%PAGE%\n.\n%PAGE%` to create deliberately-dotted "blank" pages between thoughts, as a rhythmic / comic device.
- **Leading and trailing blanks are auto-trimmed** — opening on a blank page or having dead pages at the end is never useful. Internal blanks are preserved.
- **Overflow safety:** if a chunk between markers exceeds 256 chars it spills into additional pages via the flow paginator. So oversize paragraphs still don't clip, but you lose your hand-placed layout — the flow packer repacks paragraphs and does not keep your blank lines.

> The mental model: **every `%PAGE%` is a "next page" button press by the author**; newlines are just the return key. Compose deliberately.

> The marker was `\n\n` until 2026-09, then briefly `\n\n\n`. Both were made of the same character as the text, which capped how many blank lines an author could write; `%PAGE%` shares no alphabet with the prose, so nothing is capped. The corpus and every translation of it were migrated with each change, so no shipped book's pagination moved. `check-book-placeholders.py` now fails CI if a translation drops or invents a `%PAGE%`.

---

## 4. Hard limits (engine-enforced)

| Limit | Value | Source |
|---|---|---|
| Chars per page (target) | 256 | `BookFactory.MAX_CHARS_PER_PAGE` |
| Visible UI capacity | ~14 lines × ~19 chars | `BookFactory.java:41-43` |
| Pages per book | 100 (truncated with warning) | `BookFactory.MAX_PAGES` |
| Title chars | 32 (silently clamped) | `BookFactory.MAX_TITLE_CHARS` |
| Generation | 0..3 (silently clamped) | `RandomBookFile:42-44` |
| Weight | ≥ 0 (negatives rejected) | `RandomBookFile:36-39` |
| Filename | `[a-z0-9._-]` only | `ResourceLocation` (warn+skip on violation) |

The Minecraft font is proportional. Plan for **~19 chars per line** as the safe width; longer lines auto-wrap. For predictable pages, write short lines or insert `\n` explicitly.

---

## 5. Page composition rules

### Default page = sparse

- **A few short lines per page.** Starting books are a **moment**, not an essay. Leave space for the player to feel the beat.
- The trinity-question opener (Section 8) is a longer block but reads as one unit at the page level — it's an intentional incantation, not a wall of text.

### Special pages (full, 200–256 chars) — **only 1 or 2 per variant**

A "full" page should be earned. Use it for one of these:

- **The pay-off / pivot** — the moment the book stops asking and says something.
- **Key info** — the only directive the player needs ("There's a train ahead. Get on it.").
- **The closing line** — the beat that lands as the player closes the book (and it burns).

### Blank pages (intentional)

`blank_pages.json` is the canonical example. Used for:
- Comic timing (silence between thoughts).
- "This page was intentionally left blank" gag.
- Spacing out a slow read so the player keeps flipping.

Use sparingly. One book per pool with a blank-page conceit is plenty.

### Book length

- **3–10 pages per variant by default.** Some are 1–2 (`more_questions_next_time.json`), some are very long (`infinite_vs_repeat.json`, `a_paper_algorithm.json`).
- The player **only sees one variant per fire**, and the book burns on close. Longer is acceptable if the conceit needs it — the player isn't grinding through a chest.
- Justify any variant > 15 pages in chat first.

---

## 6. Rendering proposed content in chat (CRITICAL)

Before any variant goes into JSON, render it in chat **page by page**, exactly as it will appear in the in-game book. **Because `%PAGE%` is a hard page break, the rendered preview is a 1:1 layout — what you draw is what the player sees.**

### Format

For each page:

```
Page 1
─────────────────
Welcome to the
Dungeon Train
What is the train?
Why are you here?
What are you meant
to do?
These are all
good questions
─────────────────
```

Rules for the rendered preview:
- Horizontal rule above and below each page.
- Each chunk between `%PAGE%` markers is one page — render them in order.
- A line break inside a page = `\n` in the JSON string.
- A blank-page slot (e.g. just `.` alone on a page) gets its own rendered block.
- Keep visible line widths ≤ ~19 chars where possible. Longer lines are fine, but flag that Minecraft will auto-wrap.
- Render each variant separately, page by page.

### After the rendered pages

Show the JSON string form in a fenced code block:

```
"Welcome to the Dungeon Train\nWhat is the train?\nWhy are you here?\nWhat are you meant to do?\nThese are all good questions\n%PAGE%\nNow go explore"
```

And a one-line variant-diff note when applicable:

> What variant B does that A doesn't: B drops the trinity-question opener and instead jumps straight to "Hey, you. You're finally awake." — same lifecycle moment, Skyrim-reference framing.

---

## 7. Variant rules

Each starting book can carry multiple variants. The runtime picks one per fire, deterministically. Unlike random books, **starting books are not cycled at the variant level globally** — but the `RESPAWN` pool does track `(book, variantIndex)` tuples per world for cycling semantics.

### Same lifecycle moment, different vibes (mandatory)

All variants of a book belong to the same lifecycle moment and conceit. A reader who gets variant A and a friend who gets variant B at the same lifecycle moment should agree that "this is the same book / same kind of welcome", just delivered differently.

> Example from `meme_start.json`: 5 variants, all are the "you've just arrived" moment. Variant 1 is Skyrim ("Hey, you. You're finally awake."), Variant 4 is Stanley Parable ("Stanley worked for a company…"), Variant 5 ends "There is cake." (Portal). All play on **arrival as media-reference jokes** — same conceit, different jokes.

### New material per variant (mandatory)

Each variant MUST be substantively new. A variant that paraphrases another is a wasted slot. Acceptable kinds of variation:

- A different **answer** to the trinity questions (see `brennan_intro.json` — 4 variants, each gives different answers to "what is this train?").
- A different **reference / gag** layered on the same moment (see `meme_start.json`).
- A different **mood** of the same arrival.
- A different **focus** — one variant is curious, another is sarcastic, another is somber.

### Counts

- **1–6 variants** is typical. Single-variant books are common and valid (most of the corpus is single-variant).
- For RESPAWN pool books, more variants = more fresh respawns before cycling kicks in. Variants there work harder.

---

## 8. The Brennan voice — recognise it before you write it

Every shipped starting book is authored by `"Brennan Hatton"`. This is intentional. Starting books are **the mod creator speaking directly to the player** at a charged moment (just spawned, just respawned, just joined a friend's world). The corpus has a recognisable voice — match it unless you have a strong reason not to.

### The trinity opener

The phrase

```
Welcome to the Dungeon Train
What is the train?
Why are you here?
What are you meant to do?
These are all good questions
```

…appears (verbatim or near-verbatim) in most starting books. Treat it as the **opening incantation**. Many variants either:
- **Use it straight,** then pivot to the actual content.
- **Subvert it** — drop it, mock it, claim the answers are elsewhere, twist "good questions" into "good questions don't always get good answers".
- **Recurse on it** — interleave it with more questions, or repeat fragments of it for hypnotic effect.

Look at `infinite_vs_repeat.json` for the recursive pattern, `questions.json` for the "I ask the questions, you find the answers" pivot, `description.json` for the "what is the point" escalation, `looking_for_answers.json` for the meta-question pattern.

### Voice traits

Brennan-the-narrator is:
- **Self-aware about being a book.** Lines like "Stop grabbing the paper", "the paper is diminishing", "I'm just a book, so I can't hear you" — the book knows it's a book.
- **Meta about the mod / creator.** "Developed by an award winning VR developer", "Am I as the author of this paper, human?"
- **Question-heavy.** Statements often arrive as questions. "Doesn't a feeling equal trust?" "Is this the meaning of life?"
- **Comfortable with absurdity.** Long lists, fake-out blank pages, escalating nonsense, "There is cake."
- **Warm but unreliable.** Gives the player permission to explore but undercuts its own authority.

### When to depart from Brennan-voice

Acceptable to use a different `author` when:
- The conceit explicitly calls for someone / something else speaking (a found note, a passenger's voice, a system message).
- The lifecycle moment doesn't fit Brennan-as-host (e.g. a RESPAWN book from a dying NPC's perspective).

If you depart, **say so in Step 1** of the drafting workflow.

---

## 9. Weight & generation

### Weight

Drives how often this book is picked from its context pool (proportional to total pool weight).

| Use weight | When |
|---|---|
| `0` | Disabled — won't be picked. Use for variants in progress / blocked. |
| `1` | Default. Every shipped starting book uses `1`. |
| `2`+ | Unusual — justify in chat. Starting books are first-impression content; the pool is meant to feel varied. |

The shipped corpus is uniformly weight `1`. Stay there unless you have a reason.

### Generation

- `0` — fresh, default. Use this.
- `1`–`3` — copy / tattered look. Rare for starting books (the conceit is a fresh delivery, not an artifact).

---

## 10. Drafting workflow — Claude MUST follow this order

When the user asks for a new starting book (or a new variant on an existing one), walk these four steps in order. Step 3 → Step 4 → loop back to Step 3 for the next variant, until the user calls the book done.

### Step 1 — Context, voice & book concept

Before writing any variant, propose to the user:

- **Target context / subfolder** (root DEFAULT, `new_world/`, `joined_world/`, `respawn/`) — see Section 1.
- **Lifecycle moment the book is meant to inhabit** — what is the player feeling when this fires?
- **Author** (default `"Brennan Hatton"` — see Section 8; deviation needs justification).
- **In-world conceit / hook** — recursive questions? Meme reference? Direct address? Blank-page joke?
- **Title** (≤ 32 chars).
- **Filename** (`[a-z0-9._-]` only — verify it's a valid ResourceLocation path).
- **Weight** (default `1`).
- **Generation** (default `0`).
- **Will this book use the trinity opener?** Y/N/subverted — flag it explicitly.

Then **wait for user confirmation** before proceeding.

### Step 2 — Variant scope & overview

Propose the variant set:

- **How many variants** (1–6 typical, more for RESPAWN pool).
- **What axis of variation** distinguishes them (different answers? different gags? different moods?).
- A one-line gist of each variant.
- The page count target for each (varies — `infinite_vs_repeat.json` is one long variant; `meme_start.json` mixes short and long).

Then **wait for user confirmation** before proceeding.

### Step 3 — Present the next variant

For each variant, in order:

1. Render page-by-page using the Section 6 format. **Because `%PAGE%` is a hard page break, what you render is what the player sees — be precise.**
2. Show the JSON string form in a fenced code block.
3. Add the one-line variant-diff note when applicable.

Then **wait for user approval** on this variant.

Do not batch multiple variants into one response. One variant at a time.

### Step 4 — On approval, persist & link, then move on

The moment the user approves a variant:

1. **Write it to the JSON file** in the chosen subfolder. If it's variant 1 of a new book, create the file (filename = `<id>.json` in the target subfolder). If later, append the new string to the existing `variants[]` array.
2. **Post a clickable link to the file** using the markdown form `[filename.json](src/main/resources/data/dungeontrain/narratives/starting_books/<subfolder>/filename.json)` (or omit `<subfolder>/` for DEFAULT).
3. **Briefly summarise what's in the file now** — "3 variants written of the planned 5" — so the reviewer knows the scope.
4. **Move to the next variant** (loop back to Step 3) without waiting for a fresh prompt.

The user can review the whole book end-to-end at any time via the linked file.

If the user rejects or edits a variant at Step 3, do NOT write to the file. Re-draft in chat, present again, wait for approval.

---

## 11. Serialization checklist

Before writing the JSON file:

- [ ] Filename matches the `id` field (snake_case, `[a-z0-9._-]` only).
- [ ] File is in the correct subfolder for its target context.
- [ ] `title` ≤ 32 chars (or accept silent truncation).
- [ ] `author` set (typically `"Brennan Hatton"`; otherwise justified per Section 8).
- [ ] `generation` ∈ 0..3.
- [ ] `weight` ≥ 0 (typically `1`).
- [ ] `variants[]` non-empty.
- [ ] Every `%PAGE%` is a deliberate page break — the rendered preview matches the planned layout.
- [ ] No chunk between `%PAGE%` markers exceeds 256 chars (otherwise spills into surprise pages).
- [ ] Each variant ≤ 100 pages.
- [ ] Each variant is substantively distinct from the others.

---

## 12. Auto-release reference

Starting books ship through the same cascade as narrative letters and random books:

- **New whole book** → add a `new_file` queue item to `.github/auto-release/queue.json` `pending[]`, targeting `src/main/resources/data/dungeontrain/narratives/starting_books/<subfolder>/<id>.json` (omit `<subfolder>/` for DEFAULT).
- **New variant on an existing book** → add an `add_variant` queue item targeting the same file. (Verify the `add_variant` schema in `.github/auto-release/README.md` supports the random-book shape — narrative letters expect `letter.index` / `letter.label`; starting books have no letter concept and need either a schema variant or a `new_file` rewrite. Flag this in chat if it bites.)
- Full schema: `.github/auto-release/README.md`.

---

## 13. Anti-patterns

Avoid these:

- **Wrong subfolder.** A "welcome to multiplayer" book in DEFAULT will fire for solo first-spawns. Put context-specific content in the right subfolder.
- **Invalid filenames.** `lighting copy.json` won't load — capital letters and spaces break the ResourceLocation parser. Stick to `[a-z0-9._-]`.
- **Padding pages to fill them.** Half-empty pages are the style.
- **Variants that paraphrase each other.** Each variant must be new content.
- **Generic tutorial voice.** Starting books are a moment with the creator, not a manual.
- **Skipping the trinity opener without thinking about it.** It's the project's recognisable beat. Drop it deliberately, not absentmindedly.
- **Long unbroken chunks between `%PAGE%` markers.** They spill and you lose your authored layout.
- **Mixing author voices within one book's variants.** All variants of one book should share author and conceit.
- **Skipping Step 1 or 2** of the workflow. Even when the user pushes for variant drafts, anchor context and conceit first.

---

## 14. References

- Corpus (read all): every `.json` file in this folder and its subfolders.
- Explicit-page-break paginator: `src/main/java/games/brennan/dungeontrain/narrative/StartingBookFactory.java:266-289`
- Starting-book builder: `src/main/java/games/brennan/dungeontrain/narrative/StartingBookFactory.java`
- Schema record (shared with random books): `src/main/java/games/brennan/dungeontrain/narrative/RandomBookFile.java`
- Codec: `src/main/java/games/brennan/dungeontrain/narrative/RandomBookCodec.java`
- Registry / context-routed load: `src/main/java/games/brennan/dungeontrain/narrative/StartingBookRegistry.java`
- Context enum: `src/main/java/games/brennan/dungeontrain/narrative/StartingBookContext.java`
- Lifecycle resolution: `src/main/java/games/brennan/dungeontrain/event/StartingBookEvents.java`
- Auto-release queue schema: `.github/auto-release/README.md`
