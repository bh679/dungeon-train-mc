package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.narrative.NoteKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who takes a Vow of Peace for killing a note echo ({@link LoveNoteVow#applies}). */
final class LoveNoteVowTest {

    private static final UUID TARGET = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OTHER = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    @Test
    @DisplayName("the player a Love Note echo came for takes the vow for killing it")
    void targetKillsLoveNoteEcho() {
        assertTrue(LoveNoteVow.applies(NoteKind.LOVE, TARGET, TARGET.toString()));
    }

    @Test
    @DisplayName("anyone else killing it, or a missing killer, takes no vow")
    void otherKillers() {
        assertFalse(LoveNoteVow.applies(NoteKind.LOVE, OTHER, TARGET.toString()));
        assertFalse(LoveNoteVow.applies(NoteKind.LOVE, null, TARGET.toString()));
    }

    @Test
    @DisplayName("a Death Note echo never gives the vow, even to its target")
    void deathNoteEcho() {
        assertFalse(LoveNoteVow.applies(NoteKind.DEATH, TARGET, TARGET.toString()));
    }

    @Test
    @DisplayName("a blank or broken target matches no one")
    void badTarget() {
        assertFalse(LoveNoteVow.applies(NoteKind.LOVE, TARGET, ""));
        assertFalse(LoveNoteVow.applies(NoteKind.LOVE, TARGET, "not-a-uuid"));
    }

    @Test
    @DisplayName("the vow lasts five minutes")
    void fiveMinutes() {
        assertEquals(6000, LoveNoteVow.VOW_TICKS);
    }
}
