# Perks: how points are earned

Two currencies feed the perks tree.

| | Unlock points | Active points |
|---|---|---|
| Earned from | advancements | eating cosmic apples |
| Spent on | unlocking a perk (tier 1/2/3 cost 1/2/3) | ranks on unlocked perks |
| On death | kept | lost, with every rank they bought |
| Unspent | kept forever | lost on death |

## Unlock points (Advancement Points)

Only advancements on Dungeon Train's own tabs earn points (vanilla and other mods' count for
nothing). Each is worth:

| advancement | points |
|---|---|
| task | 1 |
| goal | 2 |
| challenge | 3 |
| hidden, on The Secret Menu tab only | +1 |
| Everything Burrito, It's Not That Simple, every tab-complete advancement | 10 |

Dungeon Train marks most of its advancements hidden so they reveal on earn, so only The Secret
Menu's hidden ones get the bonus. Every Dungeon Train advancement adds up to about 561 (259
advancements), against 122 to unlock the whole tree.

### Repeat unlocks

A perk can be unlocked again and again (`perks/PerkUnlocks`). Every unlock costs the same flat tier
price (1 / 2 / 3, never growing) and raises the most points that perk can hold by one: the first
unlock allows 1 point, the fifth allows 5. There is no hard cap, but a perk can only go past 5 once
50 Advancement Points have been spent across the whole tree, past 10 once 100 have, and so on
(limit = 5 x (1 + spent / 50)). A perk already past its limit (from before the step was 10 per 100)
keeps its level; it just can't be raised again until the spend catches up.

### The tier below holds a perk up

Every 5 points in a perk need 1 more point **in total** across the perks one tier down that a line joins
to it (`perks/PerkSupport`): points 1 to 5 need 1, 6 to 10 need 2, 11 to 15 need 3. Tier 3 looks only at
tier 2, tier 2 only at tier 1, and tier 1 needs nothing. Solid and dashed lines both count, in any class.
Unlock levels are held up by unlock levels, active points by active points. Only a perk's first unlock
also needs a solid path from the Engine.

Coming soon perks can't hold points, so they are left out. Aura and Cooking Time are tier 2 with no line to
a tier 1, so the rule skips them until one is drawn. Points and levels already past the rule stay; only
the next one is turned down, flashing the linked perks that could take the missing points.

In the menu and on the Engine Star, a star's levels draw as a ring of up to five segments (a fifth of
the loop each) with a gold moon outside it for every full five before them (`perks/PerkRing`). Ten moons
at most: past that, every ten before the last ten merge into one gold star of 50. Points fill the stars
first, then the moons, each from the bottom up, then the segments. Unlock levels keep across deaths; the points in them do not. In the
menu, a perk at its limit shows "Raise limit" instead of "Add point". Saves from before repeat
unlocks read each unlocked perk as level 1.

`editor/*` and tab-head copies (`TabGateways.isLinked`) count for nothing.

**Derived, not accumulated.** `earned` is recomputed from the advancements the player has done
right now (`perks/PerkPointEvents#recompute`), and `available = max(0, earned - spent)`, where
`spent` is the tier cost of every unlocked perk (the foundation installs it through
`perks/PerkSpend#setSpentFunction`). So:

- relogging, the login replay from `GlobalAchievementStore` and a difficulty-partition swap can
  never credit an advancement twice;
- existing players are credited for everything they already earned, on their first login after
  this ships, silently (no chat line);
- a revoked advancement lowers `earned`; the balance clamps at 0 and no unlocked perk is taken back;
- each difficulty keeps its own advancement profile, so each shows its own total, and its own
  unlocks: `perks/PerkProfiles` saves them per difficulty in `dungeontrain/perks/<uuid>.dat`, across
  worlds. A difficulty change also parks active ranks and apple points until the player switches back.
  Free Play purchases are not saved, like Free Play advancements.

Earns only mark the player dirty; the next player tick recomputes once, so a login replay of
hundreds of earns costs one pass. A genuine earn prints `+N Advancement Points (M unspent)`.

The advancements screen shows the unspent total in a small box under the window's bottom-right
corner, the same on every tab; hovering it says "Advancement Points" (`client/AdvancementPointsBadge`;
Better Advancements' window bounds come from `BetterAdvancementsScreenBoundsMixin`).

## Active points and cosmic apples

Three tiers, one class (`item/CosmicAppleItem`), all stacking to 8, always edible, eaten fast, 1 hunger:

| item | points | name colour |
|---|---|---|
| `dungeontrain:cosmic_apple` Cosmic Apple | 1 | white |
| `dungeontrain:celestial_bite` Celestial Bite | 5 | aqua (rare) |
| `dungeontrain:violet_core` Violet Core | 10 | purple (epic) |

Eating one adds its points, prints the new count and calls `PerkMenu.openPerksMenu(player)`, which
sends `OpenPerksMenuPacket` and opens the perks menu. Eating any of them never breaks the
melon-diet challenge (`CosmicAppleItem.isCosmicApple`). They replaced Cosmic Debris before it shipped.

Active points live in the `perk_active_points` attachment: saved with the player, copied on End
return, not `copyOnDeath`, and cleared on respawn.

### What a rank costs

Every rank on any perk costs active points, and the price rises with the ranks bought this life,
counted across all perks (`perks/PerkRankCost`). Tier does not change it; tier is paid once, in
Advancement Points, to unlock.

| price | ranks at that price | rank numbers | running total |
|---|---|---|---|
| 1 | 10 | 1 to 10 | 10 |
| 2 | 9 | 11 to 19 | 28 |
| 3 | 8 | 20 to 27 | 52 |
| 4 | 7 | 28 to 34 | 80 |
| 5 | 6 | 35 to 40 | 110 |
| 6 | 5 | 41 to 45 | 140 |
| 7 | 4 | 46 to 49 | 168 |
| 8 | 3 | 50 to 52 | 192 |
| 9 | 2 | 53 to 54 | 210 |
| 10 | 1 | 55 | 220 |

After rank 55 each rank costs one more than the last: 11, 12, 13 … (rank 70 costs 25).
The run at each price shrinks so each price rise still bites (1 to 2 doubles, 9 to 10 would not
if it lasted as long). Death clears every rank, so the next life starts at 1 again. Active points
too few for the next rank stay in the balance until another apple is eaten, or are lost on death.

### Where they drop

About one carriage group in five holds one cosmic apple, in one of its chests, barrels or shulker
boxes (`perks/CosmicAppleDrops`, called from `TrainAssembler.spawnGroup` right after the drawn
carriage's contents pass, before a fresh shared carriage registers, so it never counts as an edit).

- The draw is a seeded hash of (world generation seed, group index), so a group rolls the same way
  every time, like the rest of its loot. Held groups reload with their containers, so no second roll.
- The first 40 carriages (Diff-Level 0, either direction: 20 carriages per level, one level of delay) get none.
- A drawn group whose chosen carriage has no container with a free slot gets none (relay-leased and
  whole-room carriages have no contents pass), so the real rate is a little under one in five.
- No loot prefab carries any of them (`CosmicAppleLootTest`).
- None turn up (carriage groups, the twenty-minute pot apple, first-apple extras) while nobody online
  needs one (`perks/AppleNeed`). A player needs one while ranks are still buyable: unlocked, built,
  below their unlock level, and on a points path. They also need one only while their balance plus the
  apples they carry (nested containers included) can't pay for those ranks. A new unlock or a new life
  brings apples back; ones already placed stay.
- Which apple depends on the drop's Diff-Level (`CosmicAppleDrops.tierFor`, its own seeded roll), so
  the rarer ones only turn up deeper. The chance of each rarer apple follows a curve over Diff-Level
  (`AppleTierCurve.BITE` / `.CORE`, cubic bezier segments, flat outside their ends): Celestial Bites
  ease in from level 5 and reach 25% at 100; Violet Cores ease in from 25 and reach 10% at 150. At the
  default 20 carriages per level, level 100 is about 2,000 carriages in and level 150 about 3,000:

  | Diff-Level | Cosmic Apple | Celestial Bite | Violet Core |
  |---|---|---|---|
  | 1 to 5 | 100% | | |
  | 25 | 93.4% | 6.6% | |
  | 50 | 81.9% | 17.3% | 0.8% |
  | 100 | 69.8% | 25% | 5.2% |
  | 150 and up | 65% | 25% | 10% |
