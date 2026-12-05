package games.brennan.dungeontrain.perks;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a cosmic apple shows the perks: 3D and sky by turns, a life each, unless the player picked one. */
class PerkDisplayModeTest {

    @Test
    @DisplayName("auto takes turns: first life 3D, then sky, then 3D again")
    void autoAlternates() {
        PerkDisplayMode[] expected = {
            PerkDisplayMode.THREE_D, PerkDisplayMode.SKY, PerkDisplayMode.THREE_D,
            PerkDisplayMode.SKY, PerkDisplayMode.THREE_D, PerkDisplayMode.SKY
        };
        for (int lives = 0; lives < expected.length; lives++) {
            assertEquals(expected[lives], PerkDisplayMode.resolve(PerkDisplayMode.AUTO, lives), "lives " + lives);
        }
    }

    @Test
    @DisplayName("a picked mode sticks, whatever life it is")
    void pickedModeSticks() {
        for (PerkDisplayMode mode : List.of(PerkDisplayMode.TWO_D, PerkDisplayMode.THREE_D, PerkDisplayMode.SKY)) {
            for (int lives = 0; lives < 5; lives++) {
                assertEquals(mode, PerkDisplayMode.resolve(mode, lives));
            }
        }
    }

    @Test
    @DisplayName("no setting reads as auto; a bad count never breaks the turn")
    void missingOrOddInput() {
        assertEquals(PerkDisplayMode.THREE_D, PerkDisplayMode.resolve(null, 0));
        assertEquals(PerkDisplayMode.SKY, PerkDisplayMode.resolve(null, 1));
        assertEquals(PerkDisplayMode.SKY, PerkDisplayMode.resolve(PerkDisplayMode.AUTO, -1));
        assertEquals(PerkDisplayMode.SKY, PerkDisplayMode.resolve(PerkDisplayMode.AUTO, Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("parse takes the four ids in any case, and nothing else")
    void parse() {
        assertEquals(Optional.of(PerkDisplayMode.TWO_D), PerkDisplayMode.parse("2d"));
        assertEquals(Optional.of(PerkDisplayMode.THREE_D), PerkDisplayMode.parse("3D"));
        assertEquals(Optional.of(PerkDisplayMode.SKY), PerkDisplayMode.parse(" Sky "));
        assertEquals(Optional.of(PerkDisplayMode.AUTO), PerkDisplayMode.parse("auto"));
        assertTrue(PerkDisplayMode.parse("4d").isEmpty());
        assertTrue(PerkDisplayMode.parse("").isEmpty());
        assertTrue(PerkDisplayMode.parse(null).isEmpty());
    }

    // ---- saved in the perk file ----

    @Test
    @DisplayName("a perk file with no display tag is auto, no lives ended")
    void defaultDisplay() {
        assertEquals(PerkProfileStore.Display.DEFAULT, PerkProfileStore.displayIn(new CompoundTag()));
    }

    @Test
    @DisplayName("a picked mode is saved and read back, and survives a life ending")
    void modeRoundTrips() {
        CompoundTag root = PerkProfileStore.withDisplayMode(new CompoundTag(), PerkDisplayMode.SKY);
        assertEquals(PerkDisplayMode.SKY, PerkProfileStore.displayIn(root).mode());
        root = PerkProfileStore.withLifeEnded(root);
        assertEquals(new PerkProfileStore.Display(PerkDisplayMode.SKY, 1), PerkProfileStore.displayIn(root));
        root = PerkProfileStore.withDisplayMode(root, PerkDisplayMode.AUTO);
        assertEquals(new PerkProfileStore.Display(PerkDisplayMode.AUTO, 1), PerkProfileStore.displayIn(root));
    }

    @Test
    @DisplayName("each ended life counts once, so auto flips between 3D and sky")
    void livesFlipTheTurn() {
        CompoundTag root = new CompoundTag();
        for (int i = 0; i < 4; i++) {
            PerkProfileStore.Display d = PerkProfileStore.displayIn(root);
            assertEquals(i, d.lives());
            assertEquals(i % 2 == 0 ? PerkDisplayMode.THREE_D : PerkDisplayMode.SKY,
                PerkDisplayMode.resolve(d.mode(), d.lives()));
            root = PerkProfileStore.withLifeEnded(root);
        }
    }

    @Test
    @DisplayName("writes never change the root they are given, nor the unlocks and past lives beside them")
    void immutableAndLeavesOthersAlone() {
        CompoundTag root = PerkProfileStore.withUnlocks(new CompoundTag(), "normal", Map.of("health", 2));
        root = PerkProfileStore.withPastLives(root, null, PerkLifeHistory.of(List.of(List.of("health"))));
        CompoundTag before = root.copy();

        CompoundTag after = PerkProfileStore.withLifeEnded(PerkProfileStore.withDisplayMode(root, PerkDisplayMode.TWO_D));

        assertEquals(before, root);
        assertEquals(Map.of("health", 2), PerkProfileStore.unlocksIn(after, "normal"));
        assertEquals(1, PerkProfileStore.pastLivesIn(after, null).size());
        assertEquals(new PerkProfileStore.Display(PerkDisplayMode.TWO_D, 1), PerkProfileStore.displayIn(after));
    }

    @Test
    @DisplayName("an unknown saved mode reads as auto")
    void unknownSavedMode() {
        CompoundTag tag = new CompoundTag();
        tag.putString(PerkProfileStore.TAG_DISPLAY_MODE, "hologram");
        tag.putInt(PerkProfileStore.TAG_DISPLAY_LIVES, 3);
        CompoundTag root = new CompoundTag();
        root.put(PerkProfileStore.TAG_PERK_DISPLAY, tag);
        root.put("unused", new ListTag());
        assertEquals(new PerkProfileStore.Display(PerkDisplayMode.AUTO, 3), PerkProfileStore.displayIn(root));
    }
}
