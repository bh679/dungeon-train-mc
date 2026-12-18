package games.brennan.dungeontrain.difficulty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link MinionGear}: a summoned minion's number of gear pieces is fixed by its level (the
 * carriage roll's expected count, rounded), never left to luck.
 */
final class MinionGearTest {

    private static int armorAt(int level) {
        return MinionGear.armorPieces(ProceduralTiers.tierFor(level).armor().slotChance());
    }

    private static boolean weaponAt(int level) {
        return MinionGear.hasWeapon(ProceduralTiers.tierFor(level).weapon().chance());
    }

    @Test
    @DisplayName("armor pieces climb with the level, one at a time, to a full set")
    void armorByLevel() {
        assertEquals(0, armorAt(1));
        assertEquals(1, armorAt(2));
        assertEquals(2, armorAt(6));
        assertEquals(3, armorAt(9));
        assertEquals(4, armorAt(12));
        assertEquals(4, armorAt(50));
        int previous = 0;
        for (int level = 1; level <= 100; level++) {
            int pieces = armorAt(level);
            assertTrue(pieces >= previous && pieces - previous <= 1, "level " + level);
            previous = pieces;
        }
    }

    @Test
    @DisplayName("a weapon from level 5, when a carriage mob holds one more often than not")
    void weaponByLevel() {
        assertFalse(weaponAt(4));
        assertTrue(weaponAt(5));
        assertTrue(weaponAt(80));
    }

    @Test
    @DisplayName("out-of-range chances still give 0 to 4 pieces")
    void clamped() {
        assertEquals(0, MinionGear.armorPieces(-1.0));
        assertEquals(4, MinionGear.armorPieces(3.0));
    }
}
