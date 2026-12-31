package games.brennan.dungeontrain.client.live;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.net.LiveChatSpawnPacket;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LiveChatSpawnsTest {

    private static ChatLine line(String fields) {
        String body = "{\"live\":true,\"seq\":1,\"messages\":[{\"seq\":1,\"ts\":1,\"author\":\"Maya\"," + fields + "}]}";
        return LiveFeedClient.parseChat(new LiveFeedClient.Result(200, JsonParser.parseString(body).getAsJsonObject(), null)).lines().getFirst();
    }

    @Test
    @DisplayName("a Twitch or Kick newcomer is nameless, a known one and everyone elsewhere is named")
    void names() {
        for (String source : new String[] {"twitch", "kick"}) {
            assertEquals("", LiveChatSpawns.name(line("\"content\":\"x\",\"source\":\"" + source + "\"")));
            assertEquals("Maya", LiveChatSpawns.name(line("\"content\":\"x\",\"known\":true,\"source\":\"" + source + "\"")));
        }
        for (String source : new String[] {"game", "discord", "web", "youtube", "later"}) {
            assertEquals("Maya", LiveChatSpawns.name(line("\"content\":\"x\",\"source\":\"" + source + "\"")));
        }
    }

    @Test
    @DisplayName("one person is their account in game, their name on a platform elsewhere")
    void senders() {
        assertEquals("abc", LiveChatSpawns.senderKey(line("\"content\":\"x\",\"source\":\"game\",\"uuid\":\"abc\"")));
        assertNotEquals(LiveChatSpawns.senderKey(line("\"content\":\"x\",\"source\":\"twitch\"")),
            LiveChatSpawns.senderKey(line("\"content\":\"x\",\"source\":\"kick\"")));
    }

    @Test
    @DisplayName("only a line with a plant asks for one, short codes included")
    void plants() {
        assertNull(LiveChatSpawns.of(line("\"content\":\"hello\",\"source\":\"game\"")));
        LiveChatSpawnPacket packet = LiveChatSpawns.of(line("\"content\":\"take :mushroom:\",\"source\":\"game\""));
        assertEquals(ChatSpawn.MUSHROOM, packet.spawn());
    }

    @Test
    @DisplayName("a tribute remembers it came from a newcomer")
    void tributes() {
        String base = "\"name\":\"A\",\"target\":\"B\",\"flower\":\"Poppy\"";
        assertTrue(LiveFeedClient.readHonour(JsonParser.parseString("{" + base + ",\"newcomer\":true}").getAsJsonObject()).newcomer());
        assertFalse(LiveFeedClient.readHonour(JsonParser.parseString("{" + base + "}").getAsJsonObject()).newcomer());
    }
}
