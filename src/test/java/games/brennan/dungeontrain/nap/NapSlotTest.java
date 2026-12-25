package games.brennan.dungeontrain.nap;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapSlot#matches}: a nap only wakes from the slot its own run belongs to. */
final class NapSlotTest {

    private static NapSnapshot nap(boolean cheated, String difficulty) {
        return new NapSnapshot(UUID.randomUUID(), 1L, "0", "World 1", new CompoundTag(),
            0, 0, "", 1, 0, cheated, difficulty);
    }

    @Test
    @DisplayName("a nap matches the slot it was saved to")
    void matchesOwnSlot() {
        assertTrue(NapSlot.matches(NapSlot.key(false, Difficulty.EASY), nap(false, "easy")));
        assertTrue(NapSlot.matches(NapSlot.key(true, Difficulty.HARD), nap(true, "hard")));
    }

    @Test
    @DisplayName("an Easy nap renamed into the Hard slot is refused")
    void renamedDifficultyRefused() {
        assertFalse(NapSlot.matches(NapSlot.key(false, Difficulty.HARD), nap(false, "easy")));
    }

    @Test
    @DisplayName("a Free Play nap renamed into a Survival slot is refused, and the other way")
    void freePlayMismatchRefused() {
        assertFalse(NapSlot.matches(NapSlot.key(false, Difficulty.HARD), nap(true, "hard")));
        assertFalse(NapSlot.matches(NapSlot.key(true, Difficulty.HARD), nap(false, "hard")));
    }

    @Test
    @DisplayName("an old nap without a difficulty is judged on its Free Play flag; a garbled one is refused")
    void emptyAndUnknownDifficulty() {
        assertTrue(NapSlot.matches(NapSlot.key(false, Difficulty.HARD), nap(false, "")));
        assertFalse(NapSlot.matches(NapSlot.key(true, Difficulty.HARD), nap(false, "")));
        assertFalse(NapSlot.matches(NapSlot.key(false, Difficulty.HARD), nap(false, "nightmare")));
    }

    @Test
    @DisplayName("a Test mode nap wakes only in a test slot, and only a Test mode nap wakes there")
    void testModeNapsKeptApart() {
        String test = games.brennan.dungeonperks.perks.PerksGate.TEST_PROFILE;
        String testSlot = NapSlot.keyFor(false, Difficulty.HARD, test);
        assertTrue(NapSlot.matches(testSlot, nap(false, test)));
        assertFalse(NapSlot.matches(NapSlot.key(false, Difficulty.HARD), nap(false, test)), "test nap into a live slot");
        assertFalse(NapSlot.matches(NapSlot.key(false, Difficulty.NORMAL), nap(false, test)));
        assertFalse(NapSlot.matches(testSlot, nap(false, "hard")), "live nap into a test slot");
        assertFalse(NapSlot.matches(testSlot, nap(true, test)), "a Free Play test nap keeps to its own kind");
        assertTrue(NapSlot.matches(testSlot, nap(false, test), false), "kind unchecked still matches");
    }

    @Test
    @DisplayName("an empty Survival slot gives way to the Free Play one only when an installed mod made the session Free Play")
    void whenEmpty() {
        assertEquals("freeplay-hard", NapSlot.whenEmpty("survival-hard", true));
        assertEquals("survival-hard", NapSlot.whenEmpty("survival-hard", false));
        assertEquals("freeplay-hard", NapSlot.whenEmpty("freeplay-hard", true));
    }

    @Test
    @DisplayName("The next run wakes its own slot first, and the Free Play one only when a mod makes it so")
    void toWake() {
        assertEquals("survival-hard", NapSlot.toWake("survival-hard", "survival-hard"::equals, () -> true));
        assertEquals("freeplay-hard", NapSlot.toWake("survival-hard", s -> false, () -> true));
        assertEquals("survival-hard", NapSlot.toWake("survival-hard", s -> false, () -> false));
        assertEquals("freeplay-hard", NapSlot.toWake("freeplay-hard", s -> false, () -> false));
    }

    @Test
    @DisplayName("Mods are only looked at when the slot is empty")
    void modsAskedLast() {
        NapSlot.toWake("survival-hard", s -> true, () -> {
            throw new AssertionError("asked about mods with a nap already found");
        });
    }

    @Test
    @DisplayName("A slot reads back as its kind and its difficulty")
    void slotParts() {
        assertTrue(NapSlot.isFreePlay(NapSlot.key(true, Difficulty.HARD)));
        assertFalse(NapSlot.isFreePlay(NapSlot.key(false, Difficulty.HARD)));
        assertEquals("hard", NapSlot.profileOf(NapSlot.key(true, Difficulty.HARD)));
    }
}
