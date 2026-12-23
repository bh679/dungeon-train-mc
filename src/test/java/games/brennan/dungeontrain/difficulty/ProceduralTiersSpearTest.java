package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProceduralTiersSpearTest {

    private static final String[] TIERS = {"wooden", "stone", "copper", "iron", "diamond", "netherite", "golden"};

    private static Map<String, Integer> weapons(int level) {
        return ProceduralTiers.tierFor(level).weapon().mainhand().stream()
                .collect(Collectors.toMap(w -> w.item().toString(), DifficultyTier.WeightedItem::weight));
    }

    @Test
    void everySpearWeighsAFractionOfItsSword() {
        for (int level = 1; level <= 80; level++) {
            Map<String, Integer> pool = weapons(level);
            for (String tier : TIERS) {
                Integer sword = pool.get("minecraft:" + tier + "_sword");
                Integer spear = pool.get("minecraft:" + tier + "_spear");
                Integer expected = sword == null || ProceduralTiers.spearWeight(sword) == 0
                        ? null : ProceduralTiers.spearWeight(sword);
                assertEquals(expected, spear, tier + " at level " + level);
            }
        }
    }

    @Test
    void spearsAreThreeQuartersAsCommonAsSwordsOnceMobsAreArmed() {
        for (int level : new int[]{10, 25, 50, 80}) {
            Map<String, Integer> pool = weapons(level);
            int swords = sum(pool, "_sword");
            int spears = sum(pool, "_spear");
            assertEquals(0.75, spears / (double) swords, 0.03, "level " + level);
        }
    }

    private static int sum(Map<String, Integer> pool, String suffix) {
        return pool.entrySet().stream().filter(e -> e.getKey().endsWith(suffix))
                .mapToInt(Map.Entry::getValue).sum();
    }

    @Test
    void copperSitsBetweenStoneAndIron() {
        Map<String, Integer> early = weapons(15);
        assertTrue(early.containsKey("minecraft:stone_sword") && early.containsKey("minecraft:copper_sword"));
        assertTrue(!early.containsKey("minecraft:iron_sword"), "iron now starts after copper");
        Map<String, Integer> mid = weapons(30);
        assertTrue(mid.containsKey("minecraft:copper_sword") && mid.containsKey("minecraft:iron_sword"));
        assertTrue(!weapons(40).containsKey("minecraft:copper_sword"), "copper is gone by level 38");
    }

    @Test
    void spearsAreInTheEarlyPool() {
        assertTrue(weapons(1).keySet().stream().anyMatch(id -> id.endsWith("_spear")));
    }
}
