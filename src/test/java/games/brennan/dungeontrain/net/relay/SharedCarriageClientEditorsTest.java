package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.train.visits.VisitLog.Visitor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an upload tells the relay about who made the changes in it. */
class SharedCarriageClientEditorsTest {

    private static final Visitor ALICE = new Visitor(new UUID(1, 1), "Alice");
    private static final Visitor BOB = new Visitor(new UUID(2, 2), "Bob");
    private static final Visitor SHY = new Visitor(new UUID(3, 3), "");

    @Test
    void everyEditorGoesUpWithTheirOwnNameAndADashlessUuid() {
        JsonArray sent = SharedCarriageClient.editorsJson(List.of(ALICE, BOB));
        assertEquals(2, sent.size());
        JsonObject bob = sent.get(1).getAsJsonObject();
        assertEquals("Bob", bob.get("name").getAsString());
        assertEquals("00000000000000020000000000000002", bob.get("uuid").getAsString());
    }

    @Test
    void aPlayerWithoutConsentSendsNeitherNameNorUuid() {
        assertTrue(SharedCarriageClient.editorsJson(List.of(SHY)).isEmpty());
        assertEquals(1, SharedCarriageClient.editorsJson(List.of(SHY, ALICE)).size());
    }

    @Test
    void nobodyToNameIsSentAsAnEmptyListSoTheLeaseHolderIsNotCredited() {
        JsonObject body = new JsonObject();
        SharedCarriageClient.addEditors(body, SharedCarriageClient.editorsJson(List.of()));
        assertTrue(body.getAsJsonArray("editors").isEmpty());
    }

    @Test
    void sayingNothingSendsNoField() {
        JsonObject body = new JsonObject();
        SharedCarriageClient.addEditors(body, null);
        assertFalse(body.has("editors"));
    }
}
