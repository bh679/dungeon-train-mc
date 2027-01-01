package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.visits.VisitLog.Visitor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which players an upload of a drifting build credits. */
class BuildEditorsTest {

    private static final Visitor HOST = new Visitor(new UUID(1, 1), "Host");
    private static final Visitor GUEST = new Visitor(new UUID(2, 2), "Guest");

    private final BuildEditors editors = new BuildEditors();

    @Test
    void everyEditorIsNamedOnceAndOnlyUntilTheUpload() {
        editors.edited(GUEST, 0);
        editors.edited(HOST, 1);
        editors.edited(GUEST, 2);
        assertEquals(List.of(GUEST, HOST), editors.take(false));
        assertEquals(List.of(), editors.take(false));
    }

    @Test
    void aClickCountsOnlyIfTheBuildThenChanges() {
        editors.touched(GUEST, 1000);
        assertEquals(List.of(), editors.take(false));
        editors.changed(1000 + BuildEditors.TOUCH_MS);
        assertEquals(List.of(GUEST), editors.take(false));
        editors.changed(1001 + BuildEditors.TOUCH_MS);
        assertEquals(List.of(), editors.take(false), "an explosion later on is not theirs");
    }

    @Test
    void onePlayersEditIsNotAlsoCreditedToWhoClickedJustBefore() {
        editors.touched(HOST, 1000);
        editors.edited(GUEST, 1100);
        editors.changed(1110);
        assertEquals(List.of(GUEST), editors.take(false));
    }

    @Test
    void parkedStorageCountsOnlyOnceItIsReallyQueued() {
        editors.parked(GUEST);
        assertEquals(List.of(), editors.peek());
        editors.parkedReleased(false);
        editors.parkedReleased(true);
        assertEquals(List.of(), editors.peek(), "emptied and refilled is no change");
        editors.parked(GUEST);
        editors.parkedReleased(true);
        assertEquals(List.of(GUEST), editors.peek());
    }

    @Test
    void decorCountsOnlyIfTheUploadCarriesChangedDecor() {
        editors.decorTouched(GUEST);
        assertEquals(List.of(), editors.take(false));
        assertEquals(List.of(), editors.take(true), "looked at, and forgotten with that upload");
        editors.decorTouched(GUEST);
        assertEquals(List.of(GUEST), editors.take(true));
    }

    @Test
    void aFailedUploadKeepsItsEditorsAheadOfLaterOnes() {
        editors.edited(GUEST, 0);
        List<Visitor> sent = editors.take(false);
        editors.edited(HOST, 1);
        editors.putBack(sent);
        assertEquals(List.of(GUEST, HOST), editors.take(false));
    }

    @Test
    void consentTakenBackWhileAnUploadFailedStaysTakenBack() {
        editors.edited(GUEST, 0);
        List<Visitor> sent = editors.take(false);
        Visitor unnamed = new Visitor(GUEST.id(), "");
        editors.edited(unnamed, 1);
        editors.putBack(sent);
        assertEquals(List.of(unnamed), editors.take(false));
    }
}
