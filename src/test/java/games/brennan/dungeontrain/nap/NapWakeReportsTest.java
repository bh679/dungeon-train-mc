package games.brennan.dungeontrain.nap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.backup.PlayerBackupSpoolAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapWakeReports}: each wake is told to the relay once the player allows it, and until the relay has it. */
final class NapWakeReportsTest {

    @TempDir Path dir;
    private final UUID player = UUID.randomUUID();
    private final Set<UUID> consenting = new HashSet<>();
    private final List<String> sent = new ArrayList<>();
    private int relayAnswers = 200;
    private PlayerBackupSpoolAccess spool;

    @BeforeEach
    void setUp() {
        spool = new PlayerBackupSpoolAccess(dir, body -> { sent.add(body); return relayAnswers; },
            body -> NapWakeReports.mayGo(body, consenting::contains));
    }

    @Test
    @DisplayName("the report names the nap, the player, the slot and when")
    void body() {
        UUID nap = UUID.randomUUID();
        JsonObject o = JsonParser.parseString(NapWakeReports.body(player, "survival-hard", nap, 1765600000000L)).getAsJsonObject();
        assertEquals(1, o.get("v").getAsInt());
        assertEquals(player.toString().replace("-", ""), o.get("uuid").getAsString());
        assertEquals(nap.toString(), o.get("napId").getAsString());
        assertEquals("survival-hard", o.get("slot").getAsString());
        assertEquals(1765600000000L, o.get("wokeAt").getAsLong());
        assertTrue(o.has("modVersion"));
        assertEquals(6, o.size());
    }

    @Test
    @DisplayName("with internet features off it waits, and goes once they are turned on")
    void waitsForConsent() {
        NapWakeReports.report(spool.spool(), player, "survival-hard", UUID.randomUUID(), 5L);
        spool.awaitStores();
        assertEquals(0, spool.drainNow());
        assertTrue(sent.isEmpty());
        assertEquals(1, spool.waiting());
        consenting.add(player);
        assertEquals(1, spool.drainNow());
        assertEquals(0, spool.waiting());
    }

    @Test
    @DisplayName("one player's yes never sends another player's report")
    void onlyTheirOwn() {
        consenting.add(UUID.randomUUID());
        NapWakeReports.report(spool.spool(), player, "survival-hard", UUID.randomUUID(), 5L);
        spool.awaitStores();
        assertEquals(0, spool.drainNow());
        assertTrue(sent.isEmpty());
        assertFalse(NapWakeReports.mayGo("not json", u -> true));
        assertFalse(NapWakeReports.mayGo("{}", u -> true));
    }

    @Test
    @DisplayName("kept while the relay is down, throttled or doesn't know the route yet")
    void keptUntilDelivered() {
        relayAnswers = -1;
        consenting.add(player);
        NapWakeReports.report(spool.spool(), player, "survival-hard", UUID.randomUUID(), 5L);
        spool.awaitStores();
        for (int status : new int[] {-1, 404, 429, 500}) {
            relayAnswers = status;
            spool.drainNow();
            assertEquals(1, spool.waiting(), "kept on " + status);
        }
        relayAnswers = 200;
        assertEquals(1, spool.drainNow());
        assertEquals(0, spool.waiting());
    }

    @Test
    @DisplayName("a Test mode wake is never noted, so never sent")
    void testModeStaysHome() {
        consenting.add(player);
        NapWakeReports.report(spool.spool(), player, "survival-perktest", UUID.randomUUID(), 1L);
        NapWakeReports.report(spool.spool(), player, "freeplay-perktest", UUID.randomUUID(), 1L);
        spool.awaitStores();
        assertEquals(0, spool.waiting());
        assertEquals(List.of(), sent);
    }

    @Test
    @DisplayName("the report names this computer when it has a tag")
    void bodyCarriesTheTag() {
        JsonObject o = JsonParser.parseString(NapWakeReports.body(player, "survival-hard", UUID.randomUUID(), 1L, "a".repeat(32))).getAsJsonObject();
        assertEquals("a".repeat(32), o.get("tag").getAsString());
        assertEquals(7, o.size());
    }

    @Test
    @DisplayName("a moved wake is believed only when signed for this player and this very nap")
    void movedNap() throws Exception {
        java.security.KeyPair keys = games.brennan.dungeontrain.net.relay.SignedRelayDocTestSupport.keys();
        java.security.KeyPair other = games.brennan.dungeontrain.net.relay.SignedRelayDocTestSupport.keys();
        UUID nap = UUID.randomUUID();
        long now = 1_765_600_000_000L;
        String bare = player.toString().replace("-", "");
        String sentBody = NapWakeReports.body(player, "survival-hard", nap, now, "a".repeat(32));
        java.util.function.BiFunction<java.security.KeyPair, UUID, String> answer = (k, n) -> {
            try {
                JsonObject d = new JsonObject();
                d.addProperty("napId", n.toString().replace("-", ""));
                JsonObject a = games.brennan.dungeontrain.net.relay.SignedRelayDocTestSupport.answer(k, "nap-wake-moved", bare, now + 60_000, d);
                a.addProperty("moved", true);
                return a.toString();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        assertEquals(java.util.Optional.of(nap), NapWakeReports.movedNap(sentBody, answer.apply(keys, nap), now, keys.getPublic()));
        assertTrue(NapWakeReports.movedNap(sentBody, answer.apply(other, nap), now, keys.getPublic()).isEmpty(), "wrong key");
        assertTrue(NapWakeReports.movedNap(sentBody, answer.apply(keys, UUID.randomUUID()), now, keys.getPublic()).isEmpty(), "another nap");
        assertTrue(NapWakeReports.movedNap(sentBody, "{\"ok\":true,\"duplicate\":false,\"proven\":true,\"moved\":false}", now, keys.getPublic()).isEmpty());
        assertTrue(NapWakeReports.movedNap(sentBody, "{\"ok\":true,\"moved\":true}", now, keys.getPublic()).isEmpty(), "unsigned");
        assertTrue(NapWakeReports.movedNap(sentBody, "", now, keys.getPublic()).isEmpty());
    }
}
