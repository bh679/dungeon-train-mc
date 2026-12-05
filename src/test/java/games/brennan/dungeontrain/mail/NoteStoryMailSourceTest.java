package games.brennan.dungeontrain.mail;

import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Note-story letter ids: {@code note-<id>}, and nobody else's ids are taken for one. */
class NoteStoryMailSourceTest {

    @Test
    void idRoundTrips() {
        assertEquals("note-42", NoteStoryMailSource.letterId(42));
        assertEquals(OptionalInt.of(42), NoteStoryMailSource.storyId("note-42"));
    }

    @Test
    void otherSourcesIdsAreNotStories() {
        assertEquals(OptionalInt.empty(), NoteStoryMailSource.storyId("42"));       // a reply
        assertEquals(OptionalInt.empty(), NoteStoryMailSource.storyId("stub-3"));   // the dev stub
        assertEquals(OptionalInt.empty(), NoteStoryMailSource.storyId("note-"));
        assertEquals(OptionalInt.empty(), NoteStoryMailSource.storyId("note-0"));
        assertEquals(OptionalInt.empty(), NoteStoryMailSource.storyId("note-x"));
        assertEquals(OptionalInt.empty(), NoteStoryMailSource.storyId(null));
    }
}
