package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PerkUnlocksTest {

    @Test
    @DisplayName("a perk reaches 5 freely; each 50 Advancement Points spent opens 5 more")
    void gate() {
        assertTrue(PerkUnlocks.allowed(1, 0));
        assertTrue(PerkUnlocks.allowed(5, 0));
        assertFalse(PerkUnlocks.allowed(6, 49));
        assertTrue(PerkUnlocks.allowed(6, 50));
        assertTrue(PerkUnlocks.allowed(10, 50));
        assertFalse(PerkUnlocks.allowed(11, 99));
        assertTrue(PerkUnlocks.allowed(11, 100));
        assertFalse(PerkUnlocks.allowed(0, 500));
    }

    @Test
    @DisplayName("spent needed and the level limit agree")
    void spentNeeded() {
        assertEquals(0, PerkUnlocks.spentNeeded(5));
        assertEquals(50, PerkUnlocks.spentNeeded(6));
        assertEquals(100, PerkUnlocks.spentNeeded(11));
        assertEquals(5, PerkUnlocks.levelLimit(0));
        assertEquals(15, PerkUnlocks.levelLimit(120));
    }

    @Test
    @DisplayName("repeat unlocks stack and survive a new life")
    void stateLevels() {
        PerkState s = PerkState.EMPTY.withUnlockedOnce("health").withUnlockedOnce("health");
        assertEquals(2, s.unlockLevel("health"));
        assertEquals(2, s.withUnlocked("health").unlockLevel("health"), "withUnlocked never lowers a level");
        s = s.withActive("health", 2);
        assertEquals(2, s.rank("health"));
        s = s.clearedActive();
        assertEquals(2, s.unlockLevel("health"));
        assertEquals(0, s.rank("health"));
    }
}
