package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.net.relay.LiveRoutes.Route;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRoutesTest {

    private static final Route HETZNER = new Route("hetzner", "https://cn-play.dungeon.training:8443");
    private static final Route LIGHTSAIL = new Route("lightsail", "https://dungeon.training/live-cn");

    @AfterEach
    void clear() {
        LiveRoutes.resetAdvertised(null);
    }

    private static List<Route> parse(String json, boolean loopback) {
        return LiveRoutes.parse(JsonParser.parseString(json).getAsJsonObject(), loopback);
    }

    @Test
    void parsesTheRelaysRoutesInOrder() {
        List<Route> r = parse("{\"routes\":[{\"id\":\"hetzner\",\"base\":\"https://cn-play.dungeon.training:8443\"},"
            + "{\"id\":\"lightsail\",\"base\":\"https://dungeon.training/live-cn/\"}]}", false);
        assertEquals(List.of(HETZNER, LIGHTSAIL), r);
    }

    @Test
    void refusesBasesOffTheAllowlist() {
        String[] bad = {
            "https://evil.example", "http://cn-play.dungeon.training:8443", "https://cn-play.dungeon.training",
            "https://cn-play.dungeon.training:9443", "https://dungeon.training", "https://dungeon.training/other",
            "https://u@dungeon.training/live-cn", "https://dungeon.training/live-cn?x=1", "https://live.dungeon.training",
            "http://127.0.0.1:8080",
        };
        for (String b : bad) assertFalse(LiveRoutes.acceptableBase(b, false), b);
        assertTrue(LiveRoutes.acceptableBase("http://127.0.0.1:8080", true), "loopback in dev builds");
    }

    @Test
    void dropsMalformedDuplicateAndReservedEntries() {
        List<Route> r = parse("{\"routes\":[{\"id\":\"cloudflare\",\"base\":\"https://dungeon.training/live-cn\"},"
            + "{\"id\":\"Bad\",\"base\":\"https://dungeon.training/live-cn\"},{\"id\":\"x\"},7,"
            + "{\"id\":\"lightsail\",\"base\":\"https://dungeon.training/live-cn\"},"
            + "{\"id\":\"lightsail\",\"base\":\"https://cn-play.dungeon.training:8443\"}]}", false);
        assertEquals(List.of(LIGHTSAIL), r);
        assertEquals(List.of(), parse("{}", false));
        assertEquals(List.of(), parse("{\"routes\":\"no\"}", false));
    }

    @Test
    void readsMapOntoTheRouteByOrigin() {
        assertEquals("https://cn-play.dungeon.training:8443/p/main/abc-1/r640/live.m3u8",
            LiveRoutes.rewriteRead("https://play.dungeon.training/main/abc-1/r640/live.m3u8", HETZNER));
        assertEquals("https://dungeon.training/live-cn/l/main/abc-1/seg00012.ts",
            LiveRoutes.rewriteRead("https://live.dungeon.training/main/abc-1/seg00012.ts", LIGHTSAIL));
        String other = "https://example.com/main/abc/live.m3u8";
        assertEquals(other, LiveRoutes.rewriteRead(other, HETZNER), "unknown hosts stay as they are");
        assertEquals("https://play.dungeon.training/health", LiveRoutes.rewriteRead("https://play.dungeon.training/health", HETZNER));
        String cf = "https://play.dungeon.training/main/abc/live.m3u8";
        assertEquals(cf, LiveRoutes.rewriteRead(cf, null), "no route = Cloudflare");
    }

    @Test
    void uploadsKeepPathAndQueryExactly() {
        String r2 = "https://3434abcd.r2.cloudflarestorage.com/dt-live/main/abc/seg00003.ts"
            + "?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=k%2F20261204%2Fauto%2Fs3%2Faws4_request&X-Amz-Signature=ff";
        assertEquals("https://cn-play.dungeon.training:8443/r2/dt-live/main/abc/seg00003.ts"
                + "?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=k%2F20261204%2Fauto%2Fs3%2Faws4_request&X-Amz-Signature=ff",
            LiveRoutes.rewriteUpload(r2, HETZNER));
        assertEquals("https://dungeon.training/live-cn/pl/up/main/abc/live.m3u8?exp=1&sig=ab",
            LiveRoutes.rewriteUpload("https://play.dungeon.training/up/main/abc/live.m3u8?exp=1&sig=ab", LIGHTSAIL));
        String odd = "https://r2.cloudflarestorage.com/x";
        assertEquals(odd, LiveRoutes.rewriteUpload(odd, HETZNER), "no account label = not an R2 endpoint");
        String read = "https://play.dungeon.training/main/abc/live.m3u8";
        assertEquals(read, LiveRoutes.rewriteUpload(read, HETZNER), "only /up/ is an upload on the playlist host");
    }

    @Test
    void routeOfNamesTheRouteAUrlGoesThrough() {
        List<Route> routes = List.of(HETZNER, LIGHTSAIL);
        assertEquals("hetzner", LiveRoutes.routeOf("https://cn-play.dungeon.training:8443/p/main/a/live.m3u8", routes));
        assertEquals("lightsail", LiveRoutes.routeOf("https://dungeon.training/live-cn/r2/x", routes));
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutes.routeOf("https://play.dungeon.training/main/a/live.m3u8", routes));
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutes.routeOf("https://dungeon.training/live-cnx/a", routes));
    }

    @Test
    void anOkReplyWithoutRoutesTurnsThemOff() {
        assertNull(LiveRoutes.advertised());
        LiveRoutes.noteReply(new LiveFeedClient.Result(200, JsonParser.parseString(
            "{\"live\":false,\"routes\":[{\"id\":\"hetzner\",\"base\":\"https://cn-play.dungeon.training:8443\"}]}").getAsJsonObject(), null), false);
        assertEquals(List.of(HETZNER), LiveRoutes.advertised());
        LiveRoutes.noteReply(new LiveFeedClient.Result(503, null, null), false);
        assertEquals(List.of(HETZNER), LiveRoutes.advertised(), "a failed call changes nothing");
        LiveFeedClient.parseStatus(new LiveFeedClient.Result(200, JsonParser.parseString("{\"live\":false}").getAsJsonObject(), null));
        assertEquals(List.of(), LiveRoutes.advertised(), "status without routes = off");
    }
}
