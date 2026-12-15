# Eating Speed: design (2026-12-14)

Settled with Brennan. Follows the conventions of `perks-unbuilt-designs.md`: r = points in the perk;
chips carry the numbers, descriptions say what the perk does.

## History

Brennan first asked for a food class, Chef: Eating Speed (tier 1) and Eating Effect (tier 3, a bonus
effect per food item, with fish giving every water effect), with Cooking Time moved in. He then dropped
the class and Eating Effect: **Eating Speed replaces Cooking Time** (2026-12-14).

2026-12-15: **Eating Speed replaces Sprint Hunger.** It moves from Crafter to Sprint Hunger's star
(Speedster `c8`, tier 2), with the same id and numbers. Sprint Hunger is removed and its points are
refunded (`PerkRetired`). The Tree section below is the older Crafter placement; today's links are solid
to Speed, Sprint Speed and Sprint Jump, and dashed to Healing and Cooking Time. Cooking Time now opens from
Healing or Craft Level Stats. The code lives in
`perks/effects/speedster/` (`EatingSpeed`, `SpeedsterPerks.eatShare`).

## Tree (2026-12-14, superseded)

- Same star as Cooking Time: Crafter (`c6`), tier 2, same position and links. It **keeps the id
  `cooking-time`** so points already spent there carry over (as Stack Stew kept `hunger`).
- New dashed link `cooking-time` ↔ `sprint-hunger`. The solid line to Stack Stew is already there.

### Eating Speed (tier 2) — CONFIRMED 2026-12-14

**How it works**
- Eating and drinking take less time: food (stews, edible backpacks and cosmic apples included), potions,
  milk and honey bottles. The cooking speed-up is gone.
- Same curve as Cooking Time (`CrafterPerks.cookShare`): 80% of the time at 1 point, each point after keeps
  88% of the last (80, 70, 62, 55, 48 ... 25% at 10). No floor on the share; the use time is whole
  ticks, at least 1.

**Details card**
- Description: "You eat and drink faster."
- Chip: `Eat time 62% → 55%` (PERCENT).

**Build notes**
- Remove the Cooking Time effect: `AbstractFurnaceCookingTimeMixin`, `CampfireCookingTimeMixin`,
  `BaseContainerBlockEntityCookingOwnerMixin`, `CrafterCookingOwner`, the `cook_time` stat.
- Shorten the use duration for the player with points (e.g. NeoForge `LivingEntityUseItemEvent.Start`,
  scaling `getDuration()`), for food, potions, milk and honey.
- Rename lang keys `perk.dungeontrain.cooking-time.name/.desc` text in all locales (restamp provenance).
- Changelog: perk change, so a unique "something secret" public entry and the real entry in
  `held/perks/`.
