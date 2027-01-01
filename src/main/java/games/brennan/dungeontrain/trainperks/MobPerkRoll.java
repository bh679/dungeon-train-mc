package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerkRankCost;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkUnlocks;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Spends perk points at random the way a player could: one rank at a time at the real rising price
 * ({@link PerkRankCost}), each into a perk whose solid path from the Engine runs through perks already held,
 * and never past the unlock level limit ({@link PerkUnlocks}). The mob is treated as having unlocked exactly
 * the ranks it holds, so the solid path satisfies the unlock rule and the looser active-point rule at once.
 *
 * <p>Every roll picks how focused it is: a focused one goes deep in a few perks, others spread out. The deeper the
 * mob, the more of its points go to {@link #PRIORITY} first. One wearing a Live Eye or a TV buys its way to
 * {@link #LIVE_ARMOUR} before anything else, then counts it among the priorities.</p>
 */
final class MobPerkRoll {

    /** The perks with an effect on a PlayerMob that carries them (Dungeon Perks reads them off any living thing). */
    static final Set<String> USEFUL_TO_MOBS = Set.of(
        "health", "armour", "totem", "healing",
        "speed", "sprint-speed", "cooking-time", "wind-resistance", "haste",
        "damage", "debuff-aura", "crits", "kill-buff", "vampirism",
        "friendliness", "aura", "save-ally", "enchant-bonus");

    /** How much likelier a perk that works on a mob is than one that does nothing for it. */
    static final int USEFUL_WEIGHT = 3;
    /** Chance that a rank deepens a held perk rather than starting a new one: rolled per mob between these. */
    static final float MIN_FOCUS = 0.3F;
    static final float MAX_FOCUS = 0.85F;

    /** Hearts, damage and armour: what a deep mob puts its points in first. */
    static final List<String> PRIORITY = List.of("health", "damage", "armour");
    /** Chance per Diff-Level that a rank goes to a priority perk, and the most it gets to (level 40). */
    static final float PRIORITY_PER_LEVEL = 0.02F;
    static final float MAX_PRIORITY = 0.8F;

    static final String LIVE_ARMOUR = "live-eye-armour";
    /** The perks that lead to {@link #LIVE_ARMOUR}: the first, then either of the others. */
    private static final Set<String> LIVE_ARMOUR_PATH = Set.of("stackable-book-quill", "vote-weight", "fav-author");
    /** Points the whole way to {@link #LIVE_ARMOUR} costs: three ranks at the starting price. */
    static final int LIVE_ARMOUR_POINTS = 3;

    private MobPerkRoll() {}

    /**
     * Ranks bought with {@code points}, in the order each perk was first taken.
     *
     * @param diffLevel how deep the mob is; the deeper, the likelier a rank goes to a priority perk
     * @param liveHat   whether the mob wears a Live Eye or a TV, which Live Armour works with
     * @param isBuilt whether a perk has effect code; the others are never taken and count as a step on the
     *                path, as they do for a player
     */
    static Map<String, Integer> roll(PerkTree tree, Predicate<String> isBuilt, int points, int diffLevel,
                                     boolean liveHat, RandomSource rng) {
        Map<String, Integer> ranks = new LinkedHashMap<>();
        float focus = MIN_FOCUS + rng.nextFloat() * (MAX_FOCUS - MIN_FOCUS);
        float priority = priorityChance(diffLevel);
        List<String> wanted = liveHat ? Stream.concat(PRIORITY.stream(), Stream.of(LIVE_ARMOUR)).toList() : PRIORITY;
        boolean seekLive = liveHat && isBuilt.test(LIVE_ARMOUR) && points >= LIVE_ARMOUR_POINTS;
        List<String> fresh = openPerks(tree, isBuilt, ranks);
        int left = points;
        int bought = 0;
        while (left >= PerkRankCost.nextCost(bought)) {
            int spent = tree.unlockCostOf(ranks);
            List<String> deeper = ranks.keySet().stream()
                .filter(id -> PerkUnlocks.allowed(ranks.get(id) + 1, spent)).toList();
            if (deeper.isEmpty() && fresh.isEmpty()) break;
            List<String> first = seekLive && !ranks.containsKey(LIVE_ARMOUR) ? towardsLiveArmour(fresh) : List.of();
            if (first.isEmpty() && rng.nextFloat() < priority) {
                first = takeable(wanted, deeper, fresh);
            }
            String pick = first.isEmpty()
                ? anyPerk(deeper, fresh, focus, rng) : first.get(rng.nextInt(first.size()));
            left -= PerkRankCost.nextCost(bought);
            bought++;
            ranks.merge(pick, 1, Integer::sum);
            if (fresh.contains(pick)) fresh = openPerks(tree, isBuilt, ranks); // only a new perk opens new paths
        }
        return Collections.unmodifiableMap(ranks);
    }

    /** Chance that a rank goes to a priority perk at {@code diffLevel}. */
    static float priorityChance(int diffLevel) {
        return Math.min(MAX_PRIORITY, Math.max(0, diffLevel) * PRIORITY_PER_LEVEL);
    }

    /** The {@code wanted} perks a rank can go to now. */
    private static List<String> takeable(List<String> wanted, List<String> deeper, List<String> fresh) {
        return wanted.stream().filter(id -> deeper.contains(id) || fresh.contains(id)).toList();
    }

    /** Live Armour itself once it is open, else the open perks that lead to it. */
    private static List<String> towardsLiveArmour(List<String> fresh) {
        if (fresh.contains(LIVE_ARMOUR)) return List.of(LIVE_ARMOUR);
        return fresh.stream().filter(LIVE_ARMOUR_PATH::contains).toList();
    }

    /** A held perk to deepen or a new one, as {@code focus} leans. At least one of the lists has a perk in it. */
    private static String anyPerk(List<String> deeper, List<String> fresh, float focus, RandomSource rng) {
        boolean deepen = fresh.isEmpty() || (!deeper.isEmpty() && rng.nextFloat() < focus);
        return weighted(deepen ? deeper : fresh, rng);
    }

    /** Built perks not held yet that a solid path through {@code ranks} opens. */
    private static List<String> openPerks(PerkTree tree, Predicate<String> isBuilt, Map<String, Integer> ranks) {
        List<String> open = new ArrayList<>();
        for (PerkTree.Perk p : tree.perks()) {
            String id = p.id();
            if (p.isRoot() || ranks.containsKey(id) || !isBuilt.test(id)) continue;
            if (tree.pathOpen(id, ranks::containsKey, isBuilt.negate(), false)) open.add(id);
        }
        return open;
    }

    private static String weighted(List<String> ids, RandomSource rng) {
        int total = 0;
        for (String id : ids) total += weight(id);
        int roll = rng.nextInt(total);
        for (String id : ids) {
            roll -= weight(id);
            if (roll < 0) return id;
        }
        throw new IllegalStateException("weights do not add up for " + ids);
    }

    private static int weight(String id) {
        return USEFUL_TO_MOBS.contains(id) ? USEFUL_WEIGHT : 1;
    }
}
