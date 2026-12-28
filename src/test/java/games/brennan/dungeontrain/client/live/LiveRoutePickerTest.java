package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.live.LiveRoutePicker.Lane;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Result;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.SignedPut;
import games.brennan.dungeontrain.net.relay.LiveRoutes;
import games.brennan.dungeontrain.net.relay.LiveRoutes.Route;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRoutePickerTest {

    private static final Route HETZNER = new Route("hetzner", "https://cn-play.dungeon.training:8443");
    private static final Route LIGHTSAIL = new Route("lightsail", "https://dungeon.training/live-cn");
    private static final String CF_PLAYLIST = "https://play.dungeon.training/main/abc/live.m3u8";
    private static final String R2_PUT = "https://acct.r2.cloudflarestorage.com/dt-live/main/abc/seg00001.ts?X-Amz-Signature=ff";

    @TempDir
    Path dir;

    private Path file() {
        return dir.resolve("dungeontrain").resolve(LiveRoutePicker.FILE);
    }

    @BeforeEach
    void setUp() {
        LiveRoutes.resetAdvertised(List.of(HETZNER, LIGHTSAIL));
        LiveRoutePicker.reset(file(), null);
    }

    @AfterEach
    void tearDown() {
        LiveRoutes.resetAdvertised(null);
    }

    private static void fail(Lane lane, int times) {
        for (int i = 0; i < times; i++) {
            String url = lane == Lane.VIEW ? LiveRoutePicker.read(CF_PLAYLIST)
                : LiveRoutePicker.upload(new SignedPut(R2_PUT, Map.of(), 0)).url();
            LiveRoutePicker.report(lane, url, false, System.currentTimeMillis());
        }
    }

    @Test
    void staysOnCloudflareWhileItAnswers() {
        assertEquals(CF_PLAYLIST, LiveRoutePicker.read(CF_PLAYLIST));
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE - 1);
        LiveRoutePicker.reportRead(CF_PLAYLIST, true);
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE - 1);
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW), "a success resets the count");
    }

    @Test
    void movesThroughTheRoutesInOrderAndWrapsRound() {
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE);
        assertEquals("https://cn-play.dungeon.training:8443/p/main/abc/live.m3u8", LiveRoutePicker.read(CF_PLAYLIST));
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE);
        assertEquals("lightsail", LiveRoutePicker.currentId(Lane.VIEW));
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE);
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW));
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.UPLOAD), "the lanes are apart");
    }

    @Test
    void failuresFromARouteAlreadyLeftAreIgnored() {
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE);
        for (int i = 0; i < 5; i++) LiveRoutePicker.reportRead(CF_PLAYLIST, false); // the old session still retrying
        assertEquals("hetzner", LiveRoutePicker.currentId(Lane.VIEW));
    }

    @Test
    void theRouteThatServedIsSavedAndUsedNextLaunch() throws IOException {
        fail(Lane.UPLOAD, LiveRoutePicker.FAILURES_TO_MOVE);
        SignedPut routed = LiveRoutePicker.upload(new SignedPut(R2_PUT, Map.of("content-type", "video/MP2T"), 7));
        assertEquals("https://cn-play.dungeon.training:8443/r2/dt-live/main/abc/seg00001.ts?X-Amz-Signature=ff", routed.url());
        assertEquals(Map.of("content-type", "video/MP2T"), routed.headers());
        LiveRoutePicker.reportUpload(routed.url(), true);
        assertTrue(Files.readString(file()).contains("\"upload\":\"hetzner\""));

        LiveRoutePicker.reset(file(), null); // a new launch
        assertEquals("hetzner", LiveRoutePicker.currentId(Lane.UPLOAD));
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW));
    }

    @Test
    void aRouteTheRelayStopsOfferingIsLeftAtOnce() {
        LiveRoutePicker.reset(file(), "hetzner"); // on lightsail
        assertEquals("lightsail", LiveRoutePicker.currentId(Lane.UPLOAD));
        LiveRoutes.resetAdvertised(List.of(HETZNER)); // over its monthly cap: the relay drops it
        // Everything else is blocked in this test, so Cloudflare is all that is left.
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.UPLOAD),
            "never stays on a route the relay no longer offers");
        SignedPut put = new SignedPut(R2_PUT, Map.of(), 0);
        assertFalse(LiveRoutePicker.upload(put).url().startsWith(LIGHTSAIL.base()));
    }

    @Test
    void aLaneThatDidNotServeKeepsItsSavedRoute() throws IOException {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), "{\"view\":\"cloudflare\",\"upload\":\"lightsail\"}");
        LiveRoutePicker.reset(file(), null);
        fail(Lane.VIEW, LiveRoutePicker.FAILURES_TO_MOVE);
        LiveRoutePicker.reportRead(LiveRoutePicker.read(CF_PLAYLIST), true); // watching only, no stream
        String saved = Files.readString(file());
        assertTrue(saved.contains("\"view\":\"hetzner\""), saved);
        assertTrue(saved.contains("\"upload\":\"lightsail\""), saved);
    }

    @Test
    void theRelaysOffSwitchWinsOverTheSavedRoute() throws IOException {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), "{\"view\":\"lightsail\",\"upload\":\"lightsail\"}");
        LiveRoutes.resetAdvertised(List.of());
        LiveRoutePicker.reset(file(), null);
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW));
        assertEquals(CF_PLAYLIST, LiveRoutePicker.read(CF_PLAYLIST));
        fail(Lane.VIEW, 10);
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW), "nowhere else to go");
    }

    @Test
    void aSavedRouteTheRelayDroppedFallsBackToCloudflare() throws IOException {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), "{\"view\":\"lightsail\"}");
        LiveRoutes.resetAdvertised(List.of(HETZNER));
        LiveRoutePicker.reset(file(), null);
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW));
    }

    @Test
    void theDevSwitchLeavesCloudflareOrHetznerOut() {
        LiveRoutePicker.reset(file(), "true");
        assertEquals("hetzner", LiveRoutePicker.currentId(Lane.VIEW));
        LiveRoutePicker.reset(file(), "hetzner");
        assertEquals("lightsail", LiveRoutePicker.currentId(Lane.UPLOAD));
        assertEquals("https://dungeon.training/live-cn/p/main/abc/live.m3u8", LiveRoutePicker.read(CF_PLAYLIST));
    }

    @Test
    void untouchedPutsComeBackAsTheSameObject() {
        SignedPut put = new SignedPut(R2_PUT, Map.of(), 0);
        assertSame(put, LiveRoutePicker.upload(put));
    }

    @Test
    void onlyTransportFailuresAndFallbackGatewayErrorsAreRouteFailures() {
        assertFalse(LiveRoutePicker.routeFailed(new Result(0, null, new CompletionException(new java.io.FileNotFoundException("seg00002.ts not found"))), true));
        assertFalse(LiveRoutePicker.routeFailed(new Result(0, null, new java.nio.file.NoSuchFileException("seg00002.ts")), false));
        assertTrue(LiveRoutePicker.routeFailed(new Result(0, null, new CompletionException(new HttpTimeoutException("t"))), false));
        assertTrue(LiveRoutePicker.routeFailed(new Result(0, null, new java.util.concurrent.TimeoutException("live call timed out")), false));
        assertFalse(LiveRoutePicker.routeFailed(new Result(403, null, null), true), "an answer proves the route");
        assertFalse(LiveRoutePicker.routeFailed(new Result(502, null, null), false), "Cloudflare's own 502 is not reachability");
        assertTrue(LiveRoutePicker.routeFailed(new Result(502, null, null), true), "a fallback that cannot reach the far end");
        assertTrue(LiveRoutePicker.routeFailed(new Result(503, null, null), true), "a fallback switched off (Lightsail's monthly cap)");
        assertFalse(LiveRoutePicker.routeFailed(new Result(503, null, null), false), "Cloudflare's own 503 is not reachability");
        assertFalse(LiveRoutePicker.routeFailed(new Result(0, null, new IllegalArgumentException("refusing")), false));
    }

    private static String uploadUrl() {
        return LiveRoutePicker.upload(new SignedPut(R2_PUT, Map.of(), 0)).url();
    }

    @Test
    void aSpeedTestMovesOnlyUploadsAndGoesBack() {
        assertTrue(LiveRoutePicker.startSpeedTest());
        assertTrue(LiveRoutePicker.speedTesting());
        assertEquals("hetzner", LiveRoutePicker.currentId(Lane.UPLOAD));
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.VIEW));
        assertFalse(LiveRoutePicker.startSpeedTest(), "one at a time");
        LiveRoutePicker.endSpeedTest(false);
        assertFalse(LiveRoutePicker.speedTesting());
        assertEquals(R2_PUT, uploadUrl());
    }

    @Test
    void aRouteKeptForSpeedLastsOneStreamAndIsNeverSaved() throws IOException {
        assertTrue(LiveRoutePicker.startSpeedTest());
        LiveRoutePicker.reportUpload(uploadUrl(), true);
        LiveRoutePicker.endSpeedTest(true);
        assertEquals("hetzner", LiveRoutePicker.currentId(Lane.UPLOAD));
        assertTrue(Files.readString(file()).contains("\"upload\":\"cloudflare\""));
        LiveRoutePicker.newStream();
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.UPLOAD));
    }

    @Test
    void oneFailureOnTheTestedRouteEndsTheTest() {
        assertTrue(LiveRoutePicker.startSpeedTest());
        fail(Lane.UPLOAD, 1);
        assertFalse(LiveRoutePicker.speedTesting());
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.UPLOAD));
    }

    @Test
    void aRouteKeptForSpeedStillMovesOnWhenItFails() {
        assertTrue(LiveRoutePicker.startSpeedTest());
        LiveRoutePicker.endSpeedTest(true);
        fail(Lane.UPLOAD, LiveRoutePicker.FAILURES_TO_MOVE);
        assertEquals("lightsail", LiveRoutePicker.currentId(Lane.UPLOAD));
        LiveRoutePicker.newStream();
        assertEquals("lightsail", LiveRoutePicker.currentId(Lane.UPLOAD), "moved by failures, so it stays");
    }

    @Test
    void nothingToTestWithoutAnUncappedFallbackOrOffCloudflare() {
        LiveRoutes.resetAdvertised(List.of(LIGHTSAIL));
        assertFalse(LiveRoutePicker.canSpeedTest(), "the capped route is never tested");
        LiveRoutes.resetAdvertised(List.of());
        assertFalse(LiveRoutePicker.canSpeedTest());
        LiveRoutes.resetAdvertised(List.of(HETZNER, LIGHTSAIL));
        assertTrue(LiveRoutePicker.canSpeedTest());
        fail(Lane.UPLOAD, LiveRoutePicker.FAILURES_TO_MOVE);
        assertFalse(LiveRoutePicker.canSpeedTest(), "already on a fallback");
    }

    @Test
    void aTestedRouteTheRelayStopsOfferingIsLeftAtOnce() {
        assertTrue(LiveRoutePicker.startSpeedTest());
        LiveRoutes.resetAdvertised(List.of());
        assertEquals(LiveRoutes.CLOUDFLARE, LiveRoutePicker.currentId(Lane.UPLOAD));
        assertFalse(LiveRoutePicker.speedTesting());
    }
}
