package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins Brennan's totem tiers (2026-11-29) and the Breathlessness hold rule. */
class PlayerMobTotemTiersTest {

    private static final Map<Integer, List<String>> EXPECTED = Map.of(
        1, List.of("minecraft:totem_of_undying"),
        2, List.of("hunger", "melon_diet", "restraint", "blindness", "morphing", "zombification"),
        3, List.of("void", "feather", "boom", "fire", "slowness", "pacifism"),
        4, List.of("loneliness", "heartbreak", "rage", "weakness", "fatigue", "insomnia"),
        5, List.of("breathlessness"));

    @Test
    void everyTotemIsInItsTier() {
        int count = 0;
        for (Map.Entry<Integer, List<String>> tier : EXPECTED.entrySet()) {
            for (String name : tier.getValue()) {
                String id = name.contains(":") ? name : "dungeontotems:" + name + "_totem";
                assertEquals(tier.getKey(), PlayerMobTotemTiers.tierOf(id), id);
                count++;
            }
        }
        assertEquals(count, PlayerMobTotemTiers.all().size(), "no extra totems ranked");
        assertEquals(20, count, "the Totem of Undying and all 19 Dungeon Totems");
    }

    @Test
    void otherItemsAreNotTotems() {
        assertEquals(0, PlayerMobTotemTiers.tierOf("minecraft:shield"));
        assertEquals(0, PlayerMobTotemTiers.tierOf("dungeontotems:unknown_totem"));
    }

    @Test
    void breathlessIsHeldOnlyWhileThereIsAir() {
        assertTrue(PlayerMobTotemBridge.breathlessMayHold(1, 300, true), "held: keep it while air is left");
        assertFalse(PlayerMobTotemBridge.breathlessMayHold(0, 300, true), "held: put away when air runs out");
        assertFalse(PlayerMobTotemBridge.breathlessMayHold(299, 300, false), "not held: wait for full air");
        assertTrue(PlayerMobTotemBridge.breathlessMayHold(300, 300, false), "not held: take it at full air");
    }
}
