package games.brennan.dungeontrain.duel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelRelayParseTest {

    @Test
    void foundReplyCarriesTheEcho() {
        DuelRelay.StartResult r = DuelRelay.parseStart(
            "{\"ok\":true,\"found\":true,\"duelId\":7,\"record\":{\"playerId\":\"aabb\",\"name\":\"Rival\","
                + "\"carriage\":150,\"skinUrl\":\"\",\"snapshot\":\"QUJD\"}}");
        assertEquals(DuelRelay.Status.FOUND, r.status());
        assertEquals(7, r.duelId());
        assertEquals("Rival", r.echo().name());
        assertEquals(150, r.echo().carriage());
    }

    @Test
    void notFoundIsNoneButBrokenRepliesAreFailed() {
        assertEquals(DuelRelay.Status.NONE, DuelRelay.parseStart("{\"ok\":true,\"found\":false}").status());
        // Anything the game cannot trust must hand the book back, never burn it.
        for (String bad : List.of("", "[]", "{\"found\":true}", "{\"ok\":true,\"found\":true,\"duelId\":3}",
                "{\"ok\":true,\"found\":true,\"duelId\":3,\"record\":{\"snapshot\":\"\"}}", "not json")) {
            assertEquals(DuelRelay.Status.FAILED, DuelRelay.parseStart(bad).status(), bad);
        }
    }

    @Test
    void landedSkipsMalformedEntries() {
        List<DuelRelay.Landed> got = DuelRelay.parseLanded(
            "{\"duels\":[{\"id\":4,\"authorName\":\"Me\",\"echoName\":\"Rival\",\"carriage\":120,"
                + "\"outcome\":\"duel_won_kill\",\"outcomeTs\":99,\"encounter\":{\"end\":\"ECHO_SLAIN_BY_YOU\"},"
                + "\"message\":[\"Give it back.\",\"\",7,\"Now.\"]},"
                + "{\"id\":0,\"outcome\":\"duel_lost\"},{\"id\":5}]}");
        assertEquals(1, got.size());
        assertEquals("duel_won_kill", got.get(0).outcome());
        assertEquals(99L, got.get(0).outcomeTs());
        assertNotNull(got.get(0).encounter());
        assertEquals(List.of("Give it back.", "7", "Now."), got.get(0).message());
        assertTrue(DuelRelay.parseLanded(
            "{\"duels\":[{\"id\":6,\"outcome\":\"duel_lost\"}]}").get(0).message().isEmpty());
        assertTrue(DuelRelay.parseLanded("nope").isEmpty());
    }

    @Test
    void snapshotRoundTrips() throws IOException {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", "Rival");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, out);
        String wire = Base64.getEncoder().encodeToString(out.toByteArray());
        CompoundTag back = DuelSnapshot.decode(wire);
        assertNotNull(back);
        assertEquals("Rival", back.getString("Name"));
        assertNull(DuelSnapshot.decode("not base64!"));
        assertNull(DuelSnapshot.decode(""));
    }
}
