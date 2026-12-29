package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerkRankCost;
import games.brennan.dungeonperks.perks.PerkRegistry;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import games.brennan.dungeonperks.perks.PerkUnlocks;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rolls against the real perk tree and replays each result by the rules a player's own points follow. */
class MobPerkRollTest {

    private static final int ROLLS = 200;
    private static final int[] POINTS = {0, 1, 2, 5, 11, 35, 66, 174, 310};
    private static final Predicate<String> ALL_BUILT = id -> true;

    private static PerkTree tree;

    @BeforeAll
    static void loadTree() throws IOException {
        try (Reader in = new InputStreamReader(Objects.requireNonNull(
                MobPerkRollTest.class.getResourceAsStream("/data/dungeontrain/perks/tree.json")), StandardCharsets.UTF_8)) {
            tree = PerkTreeLoader.parse(in);
        }
    }

    private static Map<String, Integer> roll(Predicate<String> built, int points, long seed) {
        return MobPerkRoll.roll(tree, built, points, RandomSource.create(seed));
    }

    private static int ranks(Map<String, Integer> held) {
        return held.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** Fails unless a player could have ended up with {@code held}, unlocking only those ranks. */
    private static void assertLegal(Map<String, Integer> held, Predicate<String> built, String what) {
        Set<String> before = new HashSet<>();
        for (String id : held.keySet()) {
            assertTrue(built.test(id), what + ": " + id + " is not built");
            assertTrue(tree.pathOpen(id, before::contains, built.negate(), false), what + ": no unlock path to " + id);
            assertTrue(tree.pathOpen(id, before::contains, built.negate(), true), what + ": no active path to " + id);
            before.add(id);
        }
        // Take ranks in any order the level limit allows: it only ever loosens, so greedy finds one if there is one.
        Map<String, Integer> taken = new HashMap<>();
        boolean grew = true;
        while (grew) {
            grew = false;
            for (String id : held.keySet()) {
                int next = taken.getOrDefault(id, 0) + 1;
                if (next > held.get(id) || !PerkUnlocks.allowed(next, tree.unlockCostOf(taken))) continue;
                taken.put(id, next);
                grew = true;
            }
        }
        assertEquals(held, taken, what + ": over the unlock level limit");
    }

    @Test
    @DisplayName("every roll is one a player could have, and is paid for")
    void legalAndPaidFor() {
        for (int points : POINTS) {
            for (long seed = 0; seed < ROLLS; seed++) {
                Map<String, Integer> held = roll(ALL_BUILT, points, seed);
                String what = points + " points, seed " + seed + " -> " + held;
                assertLegal(held, ALL_BUILT, what);
                int bought = ranks(held);
                assertTrue(PerkRankCost.totalCost(bought) <= points, what + ": overspent");
                assertTrue(PerkRankCost.totalCost(bought + 1) > points, what + ": left points it could spend");
            }
        }
    }

    @Test
    @DisplayName("perks that are not built are never taken, and the rest stay legal")
    void skipsUnbuilt() {
        Set<String> unbuilt = Set.of("health", "armour", "haste");
        Predicate<String> built = id -> !unbuilt.contains(id);
        for (long seed = 0; seed < ROLLS; seed++) {
            Map<String, Integer> held = roll(built, 66, seed);
            assertLegal(held, built, "seed " + seed + " -> " + held);
        }
    }

    @Test
    @DisplayName("no points or nothing built: no perks")
    void nothingToSpend() {
        assertTrue(roll(ALL_BUILT, 0, 1).isEmpty());
        assertTrue(roll(id -> false, 50, 1).isEmpty());
    }

    @Test
    @DisplayName("the same seed rolls the same perks; seeds differ")
    void seeded() {
        assertEquals(roll(ALL_BUILT, 66, 7), roll(ALL_BUILT, 66, 7));
        Set<Map<String, Integer>> seen = new HashSet<>();
        for (long seed = 0; seed < ROLLS; seed++) seen.add(roll(ALL_BUILT, 66, seed));
        assertTrue(seen.size() > ROLLS / 2, "only " + seen.size() + " different rolls");
    }

    @Test
    @DisplayName("perks that work on mobs come up more often than their share of the tree")
    void favoursUseful() {
        int useful = 0;
        int all = 0;
        for (long seed = 0; seed < ROLLS; seed++) {
            for (Map.Entry<String, Integer> e : roll(ALL_BUILT, 66, seed).entrySet()) {
                all += e.getValue();
                if (MobPerkRoll.USEFUL_TO_MOBS.contains(e.getKey())) useful += e.getValue();
            }
        }
        double share = (double) MobPerkRoll.USEFUL_TO_MOBS.size() / (tree.perks().size() - 1);
        assertTrue((double) useful / all > share, useful + " of " + all);
        assertTrue(useful < all, "the others still turn up");
    }

    @Test
    @DisplayName("every perk listed as useful to mobs is in the tree and built")
    void usefulPerksExist() {
        PerkRegistry.bootstrap();
        for (String id : MobPerkRoll.USEFUL_TO_MOBS) {
            assertTrue(tree.perk(id).isPresent(), id + " is not in tree.json");
            assertTrue(PerkRegistry.isBuilt(id), id + " is not built");
        }
    }

    @Test
    @DisplayName("a mob finds between 30% and 90% of the points on its way")
    void foundShare() {
        RandomSource rng = RandomSource.create(3);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            int found = PlayerMobPerks.pointsFound(100, rng);
            assertTrue(found >= 30 && found <= 90, "found " + found);
            seen.add(found);
        }
        assertTrue(seen.size() > 40);
        assertFalse(seen.contains(100));
    }
}
