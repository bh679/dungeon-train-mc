package games.brennan.dungeontrain.net.relay;

import games.brennan.dungeontrain.discord.DeathKind;
import games.brennan.dungeontrain.net.relay.RecentDeathsClient.Death;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Reading the relay's list of recent deaths. */
class RecentDeathsClientTest {

    private static String answer(String deaths) {
        return "{\"ok\":true,\"deaths\":[" + deaths + "]}";
    }

    @Test
    void readsDeathsInOrder() {
        assertEquals(List.of(new Death("Alpha", 10L, 20L, DeathKind.BLOWN_UP), new Death("Beta_2", 5L, 9L, DeathKind.VOID)),
            RecentDeathsClient.parse(answer("{\"name\":\"Alpha\",\"start\":10,\"end\":20,\"kind\":\"blown_up\"},"
                + "{\"name\":\"Beta_2\",\"start\":5,\"end\":9,\"kind\":\"void\"}")));
    }

    @Test
    void aKindFromANewerRelayReadsAsKilled() {
        assertEquals(DeathKind.KILLED, RecentDeathsClient.parse(
            answer("{\"name\":\"Alpha\",\"start\":10,\"end\":20,\"kind\":\"eaten\"}")).get(0).kind());
    }

    @Test
    void dropsWhatCannotBeAGrave() {
        assertEquals(List.of(), RecentDeathsClient.parse(answer("7,{},"
            + "{\"name\":\"not a name\",\"start\":10,\"end\":20,\"kind\":\"fell\"},"
            + "{\"name\":\"Alpha\",\"start\":30,\"end\":20,\"kind\":\"fell\"},"
            + "{\"name\":\"Alpha\",\"start\":\"x\",\"end\":20,\"kind\":\"fell\"},"
            + "{\"name\":\"Alpha\",\"start\":10,\"end\":20,\"kind\":\"left\"}")));
    }

    @Test
    void malformedIsNull() {
        assertNull(RecentDeathsClient.parse("[]"));
        assertNull(RecentDeathsClient.parse("{\"ok\":false,\"deaths\":[]}"));
        assertNull(RecentDeathsClient.parse("{\"ok\":true}"));
    }
}
