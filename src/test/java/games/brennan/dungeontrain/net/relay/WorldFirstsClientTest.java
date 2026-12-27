package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.loot.VaultFindEvent;
import games.brennan.dungeontrain.loot.VaultFindReportQueue.Report;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class WorldFirstsClientTest {

    @Test
    void anEventReportSaysWhatHappenedByWhomAndHowLongAgo() {
        UUID id = UUID.randomUUID();
        UUID claim = UUID.randomUUID();
        UUID ada = UUID.randomUUID();
        JsonObject body = WorldFirstsClient.eventBody(
            new Report(id, "minecraft:mace", claim, VaultFindEvent.LOST, ada, "Ada", 1_000L), 61_000L);
        assertEquals("minecraft:mace", body.get("itemId").getAsString());
        assertEquals(1, body.get("serial").getAsInt());
        assertEquals("lost", body.get("kind").getAsString());
        assertEquals(id.toString(), body.get("eventId").getAsString());   // so a retry counts once
        assertEquals(60_000L, body.get("agoMs").getAsLong());
        assertEquals(claim.toString(), body.get("claimId").getAsString());
        assertEquals(ada.toString(), body.get("uuid").getAsString());
        assertEquals("Ada", body.get("name").getAsString());
    }

    @Test
    void anUnknownPlayerIsLeftForTheRelayToName() {
        JsonObject body = WorldFirstsClient.eventBody(
            new Report(UUID.randomUUID(), "minecraft:mace", UUID.randomUUID(), VaultFindEvent.USED, null, "", 9_000L), 1_000L);
        assertFalse(body.has("uuid") || body.has("name"));
        assertEquals(0L, body.get("agoMs").getAsLong());      // a clock set back is not the future
    }
}
