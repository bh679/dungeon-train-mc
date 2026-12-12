package games.brennan.dungeontrain.perks.effects.hoarder;

import games.brennan.dungeontrain.perks.PerkStats;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class HoarderPerksTest {

    private static PerkStats.Stat stat(String perk, String id) {
        return PerkStats.of(perk).stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("Luck: 10% a point; 10 points make Luck I certain, then Luck II is the chance")
    void luckOverflow() {
        assertEquals(10, HoarderLuck.percent(1));
        assertEquals(100, HoarderLuck.percent(10));
        assertEquals(200, HoarderLuck.percent(20));
        RandomSource random = RandomSource.create(3);
        for (int i = 0; i < 100; i++) {
            assertEquals(1, HoarderLuck.rollLevels(10, random));
            assertEquals(2, HoarderLuck.rollLevels(20, random));
            int l = HoarderLuck.rollLevels(11, random);
            assertEquals(true, l == 1 || l == 2);
        }
        assertEquals(2.0f, HoarderLuck.effectiveLuck(2.0f, 1), 1e-6);
        assertEquals(1.0f, HoarderLuck.effectiveLuck(0.0f, 1), 1e-6);
        // Bad Luck stays when the perk rolls nothing, and a perk roll above it replaces it
        assertEquals(-2.0f, HoarderLuck.effectiveLuck(-2.0f, 0), 1e-6);
        assertEquals(1.0f, HoarderLuck.effectiveLuck(-2.0f, 1), 1e-6);
    }

    @Test
    @DisplayName("Luck: the perk decides a roll only when it beats the player's own Luck")
    void luckPerkDecides() {
        assertEquals(true, HoarderLuck.perkDecides(0f, 1));
        assertEquals(true, HoarderLuck.perkDecides(1f, 2));
        assertEquals(false, HoarderLuck.perkDecides(0f, 0));
        assertEquals(false, HoarderLuck.perkDecides(1f, 1));
        assertEquals(false, HoarderLuck.perkDecides(2f, 1));
        assertEquals(true, HoarderLuck.perkDecides(-1f, 1)); // Bad Luck never blocks the perk
    }

    @Test
    @DisplayName("Luck: the 3 s effect a roll grants never counts as the player's own Luck on the next roll")
    void luckGrantNotCarriedOver() {
        // Perk's Luck I, 40 ticks left of a grant that ends in 40: left out.
        assertEquals(0f, HoarderLuck.ownLuckExcludingGrant(1f, 0, 40, 40), 1e-6);
        // Perk's Luck II with a hidden perk Luck I that ends later: still left out.
        assertEquals(0f, HoarderLuck.ownLuckExcludingGrant(2f, 1, 30, 60), 1e-6);
        // A potion drunk on top lasts longer than the grant: the player's own.
        assertEquals(1f, HoarderLuck.ownLuckExcludingGrant(1f, 0, 3000, 40), 1e-6);
        // Grant ran out: whatever is active is the player's own.
        assertEquals(1f, HoarderLuck.ownLuckExcludingGrant(1f, 0, 3000, 0), 1e-6);
        // No active effect: the attribute alone.
        assertEquals(1f, HoarderLuck.ownLuckExcludingGrant(1f, -1, 0, 40), 1e-6);
    }

    @Test
    @DisplayName("Luck: the effect lasts 3 seconds")
    void luckEffectLength() {
        assertEquals(60, HoarderLuck.EFFECT_TICKS);
    }

    @Test
    @DisplayName("Looting: 10% a point; 10 points make +1 certain, then +2 is the chance")
    void lootingOverflow() {
        assertEquals(10, HoarderLooting.percent(1));
        RandomSource random = RandomSource.create(5);
        for (int i = 0; i < 100; i++) assertEquals(1, HoarderLooting.rollLevels(10, random));
    }

    @Test
    @DisplayName("overflow chips: chance below 100%, then 'always' plus the next level's chance")
    void overflowChips() {
        PerkStats.Stat chance = stat("luck", "luck_chance"), always = stat("luck", "luck_always");
        assertEquals(10.0, ((PerkStats.Num) chance.valueAt(1)).value(), 1e-9);
        assertNull(always.valueAt(1));
        assertNull(chance.valueAt(10));
        assertNotNull(always.valueAt(10));
        assertEquals(10.0, ((PerkStats.Num) chance.valueAt(11)).value(), 1e-9);
        assertEquals(1, always.labelArgsAt(11).length);
        PerkStats.Stat lootChance = stat("looting", "looting_chance");
        assertEquals(1, lootChance.labelArgsAt(1)[0]);
        assertEquals(2, lootChance.labelArgsAt(11)[0]);
        assertEquals(10.0, ((PerkStats.Num) lootChance.valueAt(11)).value(), 1e-9);
    }
}
