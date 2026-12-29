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

/**
 * Spends perk points at random the way a player could: one rank at a time at the real rising price
 * ({@link PerkRankCost}), each into a perk whose solid path from the Engine runs through perks already held,
 * and never past the unlock level limit ({@link PerkUnlocks}). The mob is treated as having unlocked exactly
 * the ranks it holds, so the solid path satisfies the unlock rule and the looser active-point rule at once.
 *
 * <p>Every roll picks how focused it is: a focused one goes deep in a few perks, others spread out.</p>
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

    private MobPerkRoll() {}

    /**
     * Ranks bought with {@code points}, in the order each perk was first taken.
     *
     * @param isBuilt whether a perk has effect code; the others are never taken and count as a step on the
     *                path, as they do for a player
     */
    static Map<String, Integer> roll(PerkTree tree, Predicate<String> isBuilt, int points, RandomSource rng) {
        Map<String, Integer> ranks = new LinkedHashMap<>();
        float focus = MIN_FOCUS + rng.nextFloat() * (MAX_FOCUS - MIN_FOCUS);
        List<String> fresh = openPerks(tree, isBuilt, ranks);
        int left = points;
        int bought = 0;
        while (left >= PerkRankCost.nextCost(bought)) {
            int spent = tree.unlockCostOf(ranks);
            List<String> deeper = ranks.keySet().stream()
                .filter(id -> PerkUnlocks.allowed(ranks.get(id) + 1, spent)).toList();
            if (deeper.isEmpty() && fresh.isEmpty()) break;
            boolean deepen = fresh.isEmpty() || (!deeper.isEmpty() && rng.nextFloat() < focus);
            String pick = weighted(deepen ? deeper : fresh, rng);
            left -= PerkRankCost.nextCost(bought);
            bought++;
            ranks.merge(pick, 1, Integer::sum);
            if (!deepen) fresh = openPerks(tree, isBuilt, ranks); // only a new perk opens new paths
        }
        return Collections.unmodifiableMap(ranks);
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
