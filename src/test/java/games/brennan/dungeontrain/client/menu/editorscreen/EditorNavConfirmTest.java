package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.editor.EditorDirtyCheck.DirtyEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Go here warns about unsaved work only when there is some.
 *
 * <p>The bug this pins (report TTT1169M): the confirm said "unsaved changes here will be lost" on
 * every switch, so an author who had just saved was told, in effect, that they had not.</p>
 */
final class EditorNavConfirmTest {

    private static DirtyEntry unsaved(String name) {
        return new DirtyEntry("contents", name, name, true, false);
    }

    @Test
    @DisplayName("nothing unsaved: the switch goes through without a question")
    void cleanEditorGoesStraight() {
        EditorNavConfirm.Answer answer = EditorNavConfirm.decide(List.of());
        assertEquals(EditorNavConfirm.Kind.GO, answer.kind());
    }

    @Test
    @DisplayName("a row that is only unpromoted is not unsaved work")
    void unpromotedAloneGoesStraight() {
        EditorNavConfirm.Answer answer = EditorNavConfirm.decide(
            List.of(new DirtyEntry("carriages", "black", "black", false, true)));
        assertEquals(EditorNavConfirm.Kind.GO, answer.kind());
    }

    @Test
    @DisplayName("no answer from the server yet: still ask, without naming anything")
    void noAnswerKeepsTheGeneralWarning() {
        EditorNavConfirm.Answer answer = EditorNavConfirm.decide(null);
        assertEquals(EditorNavConfirm.Kind.GENERAL, answer.kind());
        assertEquals(List.of(), answer.names());
    }

    @Test
    @DisplayName("one or two unsaved: each is named, none left over")
    void fewAreAllNamed() {
        EditorNavConfirm.Answer one = EditorNavConfirm.decide(List.of(unsaved("kitchen")));
        assertEquals(EditorNavConfirm.Kind.NAMED, one.kind());
        assertEquals(List.of("kitchen"), one.names());
        assertEquals(0, one.more());

        EditorNavConfirm.Answer two = EditorNavConfirm.decide(List.of(unsaved("kitchen"), unsaved("library")));
        assertEquals(List.of("kitchen", "library"), two.names());
        assertEquals(0, two.more());
    }

    @Test
    @DisplayName("five unsaved: the first two are named and the other three counted")
    void manyAreCounted() {
        EditorNavConfirm.Answer answer = EditorNavConfirm.decide(List.of(
            unsaved("kitchen"), unsaved("library"), unsaved("lab"), unsaved("vault"), unsaved("zoo")));
        assertEquals(List.of("kitchen", "library"), answer.names());
        assertEquals(3, answer.more());
    }
}
