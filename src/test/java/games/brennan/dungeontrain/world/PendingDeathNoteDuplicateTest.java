package games.brennan.dungeontrain.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.narrative.DeathNoteSigning;
import games.brennan.dungeontrain.narrative.NoteKind;
import games.brennan.dungeontrain.world.PendingDeathNotes.PendingDeathNote;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * Guards the "one note per life, Love or Death" rule: {@link PendingDeathNotes#hasNoteBy}.
 *
 * <p>The pending list is drained on the author's death, so "has a note in the list" is exactly
 * "has already written one this life".</p>
 */
class PendingDeathNoteDuplicateTest {

    private static final UUID AUTHOR = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID OTHER_AUTHOR = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    private static PendingDeathNote note(UUID author, String target, NoteKind kind) {
        return new PendingDeathNote(author, "Author", target, "", kind, java.util.List.of());
    }

    /** Whatever the first note was, it is the life's only one: kind and target play no part. */
    @Test
    void aNoteOfEitherKindUsesUpTheLife() {
        for (NoteKind kind : NoteKind.values()) {
            assertTrue(PendingDeathNotes.hasNoteBy(List.of(note(AUTHOR, "Steve", kind)), AUTHOR));
        }
    }

    @Test
    void anotherAuthorsNoteDoesNotCount() {
        List<PendingDeathNote> notes = List.of(note(AUTHOR, "Steve", NoteKind.DEATH));
        assertFalse(PendingDeathNotes.hasNoteBy(notes, OTHER_AUTHOR));
    }

    /** Dying drains the author's notes, so the next life may write one again. */
    @Test
    void deathFreesTheNextLifeToWriteAgain() {
        PendingDeathNotes store = PendingDeathNotes.load(new CompoundTag());
        assertFalse(store.hasPendingBy(AUTHOR));
        store.add(note(AUTHOR, "Steve", NoteKind.LOVE));
        store.add(note(OTHER_AUTHOR, "Steve", NoteKind.DEATH));
        assertTrue(store.hasPendingBy(AUTHOR));

        assertEquals(1, store.takeForAuthor(AUTHOR).size());

        assertFalse(store.hasPendingBy(AUTHOR));
        assertTrue(store.hasPendingBy(OTHER_AUTHOR));
    }

    @Test
    void emptyAndNullInputsNeverMatch() {
        assertFalse(PendingDeathNotes.hasNoteBy(List.of(), AUTHOR));
        assertFalse(PendingDeathNotes.hasNoteBy(null, AUTHOR));
        assertFalse(PendingDeathNotes.hasNoteBy(List.of(note(AUTHOR, "Steve", NoteKind.DEATH)), null));
    }

    /**
     * The chat line the guard sends must exist in every shipped locale — including en_us, which
     * {@code check-provenance.py} does not validate (it is the reference the others align against).
     */
    @Test
    void everyLocaleShipsTheAlreadyWrittenLine() throws IOException {
        Path langDir = RepoPaths.langFile("en_us").getParent();
        try (Stream<Path> files = Files.list(langDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject lang = JsonParser
                    .parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                String key = DeathNoteSigning.ALREADY_WRITTEN_KEY;
                assertTrue(lang.has(key), file.getFileName() + " is missing " + key);
            }
        }
    }
}
