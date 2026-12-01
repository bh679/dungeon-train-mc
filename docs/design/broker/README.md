# The Riding Trader: character design (consignment trader)

**Decided 2026-11-30:** the mob type is the **Riding Trader** (`dungeontrain:riding_trader`). Traders have no specified gender; each one rolls a gender-neutral name (a train, Minecraft or trade word plus a surname, e.g. "Junction Fenwick", "Redstone Hale", "Tally Blythe"). Every trader is a different person with access to the same trade pool, and shows 8 listings of it (10 until 2026-12-01). **Decided 2026-11-30 (later):** no parrot. Each trader wears an **Edible Backpack** on their back and swings it round their right side to the front while you trade with them, then back again (renders 16 to 18; `PackSwing`, `EdibleBackpackLayer`). The painted satchel is gone from the kit; the quill, collar clasp and ink stay.

![pack options](16-pack-options.png)
![ways to wear it](17-edible-backpack-wear.png)
![the swing](18-edible-backpack-swing.png)

**Decided 2026-11-30 (later still):** the pack is rounder, closer to the Edible Backpack icon. The red flap's top row is one pixel in at each end, and the brown body has a one-pixel layer on each side, 5 pixels tall and centred, darker on its outer face so the tan edges read as an inner band (renders 19 to 23).

![the pack alone](19-edible-backpack-alone.png)
![rounded flap](20-edible-backpack-rounded.png)
![beside the item icon](21-edible-backpack-vs-item.png)
![rounder pack](22-edible-backpack-rounder.png)
![in game](23-rounder-pack-in-game.png)

The sections below are the design history; where they say "he" or "Ambrose Tally", read "they" and the trader's own name.

Status: Gate 1 proposal, 2026-11-30. Character only; the listing backend and the trade screens are
designed in two sibling sessions (`side-session-notes/…/ui-design.md`, the backend session).

## Look decided so far (Brennan, 2026-11-30)
- **Base:** concept 3: the vanilla wandering trader's robe and hood, hood purple-black.
- **Trim:** white, on the jacket and the face frame. No gold left.
- **Jacket colour:** random per broker, like vanilla variant mobs. Proposed palette: oxblood, rust,
  mustard, forest, teal, navy, plum, charcoal.
- **Parrot:** kept, colour random from vanilla's five parrot colours.
- **Eyes:** the vanilla wandering trader's eyes, unchanged. The spectacles were taken out of the kit (Brennan: "too creepy").

![vanilla eyes](15-vanilla-eyes.png)
- **Rolls:** coat and parrot are rolled from (world seed, carriage index) and saved on the entity, so the
  same carriage always shows the same broker and every player on a server sees the same one.
  He is still one man everywhere; he just owns a lot of coats.

![coats 1-4](13-coats-1-4.png)
![coats 5-8](14-coats-5-8.png)

## Round 6: black and white trim
Gold for comparison, then black and white, each on the jacket only and on the jacket plus the face frame.

![black and white](12-trim-black-white.png)

## Round 5: jacket trim on 3
Brennan: keep the parrot; show alternatives to the gold on the jacket. Only the robe, body and arm trim
changes; the gold frame round his face stays. Each set starts with the current gold.

![T1 to T5](10-trim-1-5.png)
![T6 to T10](11-trim-6-10.png)

T1 silver, T2 copper, T3 dark bronze, T4 black, T5 ivory, T6 verdigris, T7 emerald, T8 sapphire,
T9 bright scarlet, T10 ink purple.

## Round 4: variations on 3
Brennan picked 3 from the ladder. Eight variations on its colours, each beside the original 3:

![3.1 to 3.4](08-three-variants-1-4.png)
![3.5 to 3.8](09-three-variants-5-8.png)

| # | Robe | Hood | Trim |
|---|---|---|---|
| 3 | Oxblood | Purple-black | Gold |
| 3.1 | Oxblood | True black | Gold |
| 3.2 | Oxblood | Charcoal | Silver |
| 3.3 | Plum | Black | Gold |
| 3.4 | Oxblood | Navy | Gold |
| 3.5 | Oxblood | Bottle green | Gold |
| 3.6 | Rust | Black | Gold |
| 3.7 | Darker maroon | Purple-black | Silver |
| 3.8 | Oxblood | Purple-black | Copper |

All are runtime recolours of the vanilla texture plus DT's kit overlay, so no Mojang pixels ship.

## Round 3: ten concepts, vanilla to original
C and D were "much better, but too vanilla". The ladder runs from 1 (nearest vanilla) to 10 (all DT).
All of them carry the broker kit and Ledger the parrot.

![ladder 1-5](06-ladder-1-5.png)
![ladder 6-10](07-ladder-6-10.png)

| # | Concept | Vanilla it keeps |
|---|---|---|
| 1 | Copper trim | Whole robe, blue |
| 2 | Bottle green | Robe shape, recoloured green |
| 3 | Oxblood, dark hood | Robe shape, oxblood with a near-black hood |
| 4 | Hood down | Robe; hood gone, grey hair and mutton chops |
| 5 | Waistcoat | As 4, mustard waistcoat in the robe's opening |
| 6 | Top hat on robe | As 5, plus a short black top hat |
| 7 | Frock coat, gold edged | Only the robe's gold edging, on his own frock coat |
| 8 | Greatcoat | None: olive caped greatcoat, brown hat, red scarf |
| 9 | Banker | None: pinstripes, grey hat, monocle, white handlebar moustache |
| 10 | Conductor | None: navy peaked cap, double-breasted coat, scarlet waistcoat |

1 to 6 are built from the vanilla texture at runtime (recolour plus DT overlay), so no Mojang pixels ship.
7 to 10 are DT's own 64x64 textures (`ladder_07.png` to `ladder_10.png`).

## Round 2 (superseded)
Brennan asked for a look closer to the vanilla wandering trader, so C and D below are the current
concepts. A and B, the first round, are kept for reference.

![vanilla-close front](04-vanilla-close-front.png)
![vanilla-close back](05-vanilla-close-back.png)

## 1. Who he is

**Ambrose Tally, Broker.** (Alternates: Silas Penwright, Mr. Quillon.) A courteous, exact,
slightly old-fashioned bookkeeper who never haggles for himself. He only carries goods and word
between riders, and he never forgets a name or a debt.

- Polite, dry, a little formal. Speaks of "your account", "the ledger", "consignments".
- Incorruptible: can't be bribed, robbed, or killed for what he carries.
- His grey parrot, **Ledger**, squawks when he has news for you.
- Lore hook (optional): the oddly spoken "wandering shopkeeper" in Maxwell Valiant's letters.

### There is only one of him
Every broker on every train is the same Ambrose. The entity is only a window onto one ledger keyed by
the **player**, never by the entity. That answers "next time you see him": any broker counts.

Why it has to be this way: carriage mobs are snapshotted, despawned and re-spawned as the train rolls
(`train/ContentsDespawnController`), so no single entity survives to be met again.

## 2. Look

He keeps the vanilla wandering trader's model, hood and robe, so players read him as a trader at once.
What marks him out is the broker kit, the parrot and his name tag.

| | C: vanilla + broker kit | D: oxblood trader (recommended) |
|---|---|---|
| Hood and robe | Vanilla blue, untouched | Same pixels, blue recoloured to oxblood; gold trim kept |
| Broker kit | Brass spectacles, quill in the hood, leather ledger satchel, ink-stained fingers, brass collar clasp | Same |
| Companion | Ledger the grey parrot on his hood | Same |
| Tells him apart | Name tag, parrot, satchel only | Colour from across a carriage, plus all of C |

**No Mojang pixels shipped, either way.** [broker_overlay.png](broker_overlay.png) holds only DT's own
pixels (kit). The renderer draws the vanilla `wandering_trader.png` from the player's own client assets,
then the overlay. For D, the oxblood recolour is made at runtime (a hue shift of the blue pixels into a
`DynamicTexture`), not stored in the jar.

### First round (superseded): A and B
Original repaints on the villager layout (64x64):

![front](01-front-three-quarter.png)
![back](02-back-three-quarter.png)
![textures](03-texture-sheets.png)

| | A: Ambrose | B: the Clerk |
|---|---|---|
| Coat | Oxblood frock coat, brass buttons, black velvet collar | Charcoal pinstripe coat |
| Head | Black short top hat with red band, quill tucked in it | Green celluloid eyeshade |
| Face | Grey mutton chops and moustache, brass spectacles, blue eyes | Dark hair, thin moustache, spectacles |
| Hands | Ink-stained fingers, white cuffs | White sleeves, red garters, ink stains |
| Extra | Leather ledger satchel, gold watch chain | Same satchel |

**Name tag** always shown: "Ambrose Tally" (lang key, all 20 locales).

### Companion: Ledger the parrot (not llamas)
- Vanilla wandering traders lead two llamas. Leashed llamas on a moving Sable carriage are a known risk;
  pets already need special rules (`project_pets_on_carriages_rule`).
- Ledger is **render-only**: a parrot model drawn as a layer on his hood (vanilla parrot model and grey
  texture). There is no entity, so there is no pathing, no leash, no item pickup and no exploit.
- He bobs and squawks (vanilla parrot sounds) when the player in front has news.

## 3. Where and when he appears

| Source | Rule | Why |
|---|---|---|
| **Broker stop** | Guaranteed: at least one broker every ≤100 carriages. Pure in (seed, carriage index), like `train/RestStopPlan` | Sellers can always find him again; everyone on a server finds him in the same carriages |
| **Market carriages** | One of the 12 trader cells in `market.variants.json` may roll the broker | Bonus sightings |
| **Other rooms** | None at first | Keeps him special |

- Broker stop: in its window, force the existing **`market`** contents (no new template, no
  `house_credits` regen) and seat Ambrose in one fixed trader cell. A rest stop wins if both land on
  the same carriage; the broker window slides to the next room-sized shell.
- Nether and End: only if `market` is allowed there (to verify). Otherwise there is no guarantee in
  those phases at first, the same as rest stops before their templates existed.
- **News cue:** when a player with news (sale made, offers waiting, items to collect) comes within
  16 blocks of any broker, Ledger squawks, a bell rings, and Ambrose says one chat line. At most once
  per broker per player.

## 4. Behaviour

| Rule | Detail |
|---|---|
| Stays put | No wandering, no despawn timer, no invisibility potion at night. Like a wandering trader he runs from zombies and illagers, and panics when hurt |
| Can be hurt | Like a wandering trader: players and mobs can hurt and kill him. He holds nothing, so nothing is lost; a kill ends the visits he holds (`MarketService.traderGone`) |
| Idle | Looks at the nearest player; slowly swaps what's in his crossed arms: book and quill, an emerald, nothing |
| Interact | Right click opens the consignment screen (UI session) and opens or continues the seller's "visit". Offers it showed can be accepted or rejected; any still undecided go back to their buyers only when the trader the visit belongs to despawns (closing the window, logging out or dying never sends them back) |
| Can't be | Leashed, name-tagged, traded with vanilla trades, struck into a witch, raided |
| Lives on the train | Spawned as a carriage contents mob like today's traders, so Sable carry and despawn snapshots already apply |

## 5. Sounds (no new audio files)

| Moment | Sound |
|---|---|
| Ambient | Wandering trader ambient, pitch 0.85 (older, deeper) |
| Opens the screen | `item.book.page_turn` |
| News for you | Parrot squawk plus `block.note_block.bell` |
| Sale completes in front of him | `entity.villager.yes` plus `block.amethyst_block.chime` |
| Hurt, death | The wandering trader's own, pitch 0.85 |

## 6. Voice lines (chat, his name prefix, lang keys)

Greeting
- "Ah. Your account, then."
- "Ambrose Tally, at your service. Selling, buying, or simply looking?"
- "Mind the step. The train never does."

News cue
- "Something sold while you were away. Do come and see."
- "Offers are waiting on your goods. I hold them until you decide."
- "I have things set aside for you."

Visit end (undecided offers returned)
- "Very good. The rest go back to their owners."

Sale
- "A fair trade, and recorded."

No business
- "Nothing in the ledger under your name. Yet."

Hit
- "I keep accounts, not grudges. Mostly."

## 7. Rejected alternatives
- **Tagged vanilla wandering trader with a texture swap**: no code for goals, despawn and interaction
  without several mixins on a vanilla class; a real entity type is cleaner.
- **Separate traders per carriage**: offers would be stranded when the carriage rolls away.
- **Llama companions**: leash and pathing on moving Sable carriages.
- **New dedicated "counting house" room**: needs a new template from Brennan; `market` already fits.
