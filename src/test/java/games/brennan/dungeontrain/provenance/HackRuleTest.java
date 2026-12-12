package games.brennan.dungeontrain.provenance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@link HackRule} calls hacked, from the Dec 2026 god-gear case to honest perk gear. */
final class HackRuleTest {

    private static final Map<String, Integer> MAX = Map.of(
        "minecraft:protection", 4, "minecraft:sharpness", 5, "minecraft:looting", 3,
        "minecraft:mending", 1, "deeperdarker:sculk_smite", 5);
    private static final ToIntFunction<String> MAX_OF = id -> MAX.getOrDefault(id, Integer.MAX_VALUE);

    private static Optional<HackRule.Verdict> verdict(Map<String, Integer> levels, boolean unbreakable,
                                                      Map<String, Integer> allowance) {
        return HackRule.verdict(levels, unbreakable, allowance, MAX_OF);
    }

    @Test
    @DisplayName("the Protection 120 unbreakable set is hacked and absurd")
    void godGear() {
        HackRule.Verdict v = verdict(Map.of("minecraft:protection", 120), true, Map.of()).orElseThrow();
        assertEquals(HackRule.Reason.UNBREAKABLE, v.reason());
        assertTrue(v.absurd());
        assertTrue(v.detail().contains("unbreakable"));
        assertTrue(v.detail().contains("minecraft:protection 120"));
    }

    @Test
    @DisplayName("Sharpness 15 / Looting 15 is hacked and absurd-free below 20")
    void overMaxSword() {
        HackRule.Verdict v = verdict(Map.of("minecraft:sharpness", 15, "minecraft:looting", 15), false, Map.of())
            .orElseThrow();
        assertEquals(HackRule.Reason.ENCHANT_OVER_MAX, v.reason());
        assertFalse(v.absurd());
    }

    @Test
    @DisplayName("unbreakable alone is hacked")
    void unbreakableAlone() {
        assertTrue(verdict(Map.of(), true, Map.of()).isPresent());
    }

    @Test
    @DisplayName("levels at or under max are clean")
    void vanillaLevelsClean() {
        assertTrue(verdict(Map.of("minecraft:sharpness", 5, "minecraft:mending", 1), false, Map.of()).isEmpty());
    }

    @Test
    @DisplayName("one level over max with no perk allowance is hacked (strict rule)")
    void oneOverWithoutAllowance() {
        assertTrue(verdict(Map.of("minecraft:sharpness", 6), false, Map.of()).isPresent());
    }

    @Test
    @DisplayName("a perk allowance covers its level, up to max + 4, never more")
    void allowance() {
        assertTrue(verdict(Map.of("minecraft:sharpness", 9), false, Map.of("minecraft:sharpness", 9)).isEmpty());
        assertTrue(verdict(Map.of("minecraft:sharpness", 8), false, Map.of("minecraft:sharpness", 9)).isEmpty());
        assertTrue(verdict(Map.of("minecraft:sharpness", 10), false, Map.of("minecraft:sharpness", 10)).isPresent(),
            "a forged allowance past the perk ceiling covers nothing");
        assertTrue(verdict(Map.of("minecraft:sharpness", 9), false, Map.of("minecraft:sharpness", 7)).isPresent());
        assertTrue(verdict(Map.of("minecraft:sharpness", 9), false, Map.of("minecraft:smite", 9)).isPresent());
    }

    @Test
    @DisplayName("modded enchants are judged by their own registered max")
    void modded() {
        assertTrue(verdict(Map.of("deeperdarker:sculk_smite", 5), false, Map.of()).isEmpty());
        HackRule.Verdict v = verdict(Map.of("deeperdarker:sculk_smite", 7), false, Map.of()).orElseThrow();
        assertFalse(v.absurd(), "over max but not absurd: no ping");
        assertTrue(verdict(Map.of("deeperdarker:sculk_smite", 25), false, Map.of()).orElseThrow().absurd());
    }

    @Test
    @DisplayName("level 20+ is absurd even with an allowance or an unknown max")
    void absurdAlways() {
        assertTrue(verdict(Map.of("somemod:unknown", 20), false, Map.of()).orElseThrow().absurd());
        assertTrue(verdict(Map.of("minecraft:protection", 50), false, Map.of("minecraft:protection", 50))
            .orElseThrow().absurd());
    }

    @Test
    @DisplayName("an unknown modded enchant below 20 is clean (its max is unknown)")
    void unknownModdedClean() {
        assertTrue(verdict(Map.of("somemod:unknown", 19), false, Map.of()).isEmpty());
    }

    private static Optional<HackRule.Verdict> disabled(Map<String, Integer> levels, boolean unbreakable) {
        return HackRule.verdict(levels, unbreakable, true, Map.of(), MAX_OF);
    }

    @Test
    @DisplayName("an item taken out of the game (a Buckler) is hacked, not absurd")
    void disabledAlone() {
        HackRule.Verdict v = disabled(Map.of(), false).orElseThrow();
        assertEquals(HackRule.Reason.DISABLED_ITEM, v.reason());
        assertEquals("not_in_game", v.reason().code());
        assertFalse(v.absurd());
        assertEquals("not in game", v.detail());
    }

    @Test
    @DisplayName("a disabled item with clean enchants is still hacked")
    void disabledWithCleanEnchants() {
        HackRule.Verdict v = disabled(Map.of("minecraft:sharpness", 5), false).orElseThrow();
        assertEquals(HackRule.Reason.DISABLED_ITEM, v.reason());
        assertEquals("not in game", v.detail());
    }

    @Test
    @DisplayName("an over-max enchant outranks disabled as the reason; both are in the detail")
    void disabledOverMax() {
        HackRule.Verdict v = disabled(Map.of("minecraft:sharpness", 9), false).orElseThrow();
        assertEquals(HackRule.Reason.ENCHANT_OVER_MAX, v.reason());
        assertEquals("minecraft:sharpness 9; not in game", v.detail());
    }

    @Test
    @DisplayName("unbreakable outranks disabled and stays absurd")
    void disabledUnbreakable() {
        HackRule.Verdict v = disabled(Map.of(), true).orElseThrow();
        assertEquals(HackRule.Reason.UNBREAKABLE, v.reason());
        assertTrue(v.absurd());
        assertEquals("unbreakable; not in game", v.detail());
    }

    @Test
    @DisplayName("the old four-argument rule treats the item as not disabled")
    void defaultNotDisabled() {
        assertTrue(HackRule.verdict(Map.of(), false, Map.of(), MAX_OF).isEmpty());
    }
}
