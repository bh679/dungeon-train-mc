package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveFeedClientViewerCountTest {

    private static LiveFeedClient.Result reply(int status, String json) {
        JsonObject body = json == null ? null : JsonParser.parseString(json).getAsJsonObject();
        return new LiveFeedClient.Result(status, body, null);
    }

    @Test
    void readsTheTotalFromAPresignReply() {
        assertEquals(3, LiveFeedClient.parseViewerCount(
            reply(200, "{\"ok\":true,\"session\":\"s\",\"urls\":{},\"viewers\":{\"total\":3,\"game\":2,\"web\":1}}")));
        assertEquals(0, LiveFeedClient.parseViewerCount(reply(200, "{\"viewers\":{\"total\":0}}")));
    }

    @Test
    void unknownWhenTheRelaySaysNothingUsable() {
        assertEquals(-1, LiveFeedClient.parseViewerCount(reply(200, "{\"ok\":true,\"urls\":{}}")), "an older relay");
        assertEquals(-1, LiveFeedClient.parseViewerCount(reply(200, "{\"viewers\":5}")));
        assertEquals(-1, LiveFeedClient.parseViewerCount(reply(200, "{\"viewers\":{\"total\":\"lots\"}}")));
        assertEquals(-1, LiveFeedClient.parseViewerCount(reply(403, "{\"error\":\"forbidden\"}")));
        assertEquals(-1, LiveFeedClient.parseViewerCount(reply(0, null)));
    }

    @Test
    void onTikTokOnlyWhenTheRelaySaysLiveInSoManyWords() {
        assertTrue(LiveFeedClient.parseTikTokLive(reply(200, "{\"ok\":true,\"outputs\":{\"twitch\":\"live\",\"tiktok\":\"live\"}}")));
        assertFalse(LiveFeedClient.parseTikTokLive(reply(200, "{\"outputs\":{\"tiktok\":\"on\"}}")), "TikTok is on air, but not with this stream");
        assertFalse(LiveFeedClient.parseTikTokLive(reply(200, "{\"outputs\":{\"tiktok\":\"paused\"}}")));
        assertFalse(LiveFeedClient.parseTikTokLive(reply(200, "{\"outputs\":{\"twitch\":\"live\"}}")));
        assertFalse(LiveFeedClient.parseTikTokLive(reply(200, "{\"ok\":true,\"urls\":{}}")), "an older relay");
        assertFalse(LiveFeedClient.parseTikTokLive(reply(200, "{\"outputs\":{\"tiktok\":true}}")));
        assertFalse(LiveFeedClient.parseTikTokLive(reply(200, "{\"outputs\":\"live\"}")));
        assertFalse(LiveFeedClient.parseTikTokLive(reply(403, "{\"outputs\":{\"tiktok\":\"live\"}}")), "a refused heartbeat says nothing");
        assertFalse(LiveFeedClient.parseTikTokLive(reply(0, null)));
    }

    @Test
    void aNegativeTotalReadsAsZero() {
        assertEquals(0, LiveFeedClient.parseViewerCount(reply(200, "{\"viewers\":{\"total\":-4}}")));
    }
}
