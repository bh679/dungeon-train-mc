package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Result;
import games.brennan.dungeontrain.net.relay.FakeRelay.Act;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Live feed's relay calls against a pooled keep-alive socket the relay already closed ("HTTP/1.1 header
 * parser received no bytes"). A local socket server plays the relay: a HANG_UP connection reads the request
 * and closes without a byte, as the dead socket does.
 */
class LiveFeedClientDeadSocketTest {

    private FakeRelay relay;
    private RelayConnection connection;
    private final AtomicLong clock = new AtomicLong(1_000_000);

    @AfterEach
    void tearDown() throws IOException {
        if (connection != null) connection.shutdown();
        if (relay != null) relay.close();
    }

    /** A connection on a test clock, retrying at once (no blip wait). {@code keepAlive}: OK connections stay open. */
    private String start(boolean keepAlive, Act... acts) throws IOException {
        relay = new FakeRelay(keepAlive, acts);
        connection = new RelayConnection("Live-test", () -> HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build(),
            clock::get, new long[] {0, 0});
        return "http://127.0.0.1:" + relay.port();
    }

    private Result get(String base) throws Exception {
        return LiveFeedClient.getUrl(connection, base + "/live/status").get(20, TimeUnit.SECONDS);
    }

    private Result post(String base, String path) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("token", "t");
        return LiveFeedClient.post(connection, base, path, body).get(20, TimeUnit.SECONDS);
    }

    /** The JDK itself resends a GET once on a new connection; ours adds the tries after that. */
    @Test
    void aStatusPollOnADeadConnectionIsSentAgainAndAnswers() throws Exception {
        Result r = get(start(false, Act.HANG_UP, Act.HANG_UP, Act.HANG_UP, Act.OK));
        assertTrue(r.ok(), "answered on the fourth connection, past the JDK's own one resend");
        assertEquals(4, relay.connections());
    }

    @Test
    void aResendablePostIsSentAgain() throws Exception {
        Result r = post(start(false, Act.HANG_UP, Act.OK), "/live/presign");
        assertTrue(r.ok());
        assertEquals(2, relay.requests());
    }

    @Test
    void aChatLineIsNeverSentTwice() throws Exception {
        Result r = post(start(false, Act.HANG_UP, Act.OK), "/live/chat/send");
        assertEquals(0, r.status(), "no blind resend: a second line would post twice");
        assertEquals(1, relay.requests());
    }

    @Test
    void aOneShotPostNeverRidesTheSharedConnection() throws Exception {
        String base = start(true, Act.OK);
        assertTrue(get(base).ok());
        assertTrue(post(base, "/live/claim").ok());
        assertEquals(2, relay.connections(), "the claim opened its own connection");
    }

    @Test
    void callsCloseTogetherShareOneConnection() throws Exception {
        String base = start(true, Act.OK);
        assertTrue(get(base).ok());
        clock.addAndGet(RelayConnection.IDLE_REFRESH_MS - 1_000);
        assertTrue(get(base).ok());
        assertEquals(1, relay.connections(), "reused while the relay still holds it open");
        assertEquals(2, relay.requests());
    }

    @Test
    void aCallAfterAPauseOpensAFreshConnectionInsteadOfTheIdleOne() throws Exception {
        String base = start(true, Act.OK);
        assertTrue(get(base).ok());
        clock.addAndGet(5_000); // past the relay's keep-alive: its end of the socket is gone
        assertTrue(post(base, "/live/stop").ok());
        assertEquals(2, relay.connections(), "the idle socket was never reused");
        assertEquals(2, relay.requests(), "and nothing was sent twice");
    }

    @Test
    void aRelayThatNeverAnswersGetsThreeTriesNoMore() throws Exception {
        Result r = post(start(false, Act.HANG_UP), "/live/presign");
        assertEquals(0, r.status());
        assertEquals(3, relay.connections());
    }

    @Test
    void theLastTryWaitsOutABlip() throws Exception {
        relay = new FakeRelay(false, Act.HANG_UP, Act.HANG_UP, Act.OK);
        connection = new RelayConnection("Live-test", () -> HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build(),
            clock::get, new long[] {0, 300});
        long t0 = System.nanoTime();
        Result r = post("http://127.0.0.1:" + relay.port(), "/live/presign");
        long waitedMs = (System.nanoTime() - t0) / 1_000_000L;
        assertTrue(r.ok(), "answered on the third connection");
        assertEquals(3, relay.connections());
        assertTrue(waitedMs >= 300, "the last try waited the blip delay, waited " + waitedMs + " ms");
    }

    @Test
    void aRelayAnswerIsNeverResent() throws Exception {
        Result r = post(start(false, Act.FAIL_500), "/live/presign");
        assertEquals(500, r.status());
        assertEquals(1, relay.connections());
    }

    @Test
    void theResendableRoutesAreTheCheckedOnes() {
        for (String unsafe : List.of("/live/chat/send", "/live/chat/moment", "/live/claim", "/live/gift",
                "/live/gift/offer", "/live/gift/claim", "/live/chat/report", "/live/chat/streamer-delete")) {
            assertFalse(LiveFeedClient.RESENDABLE_POSTS.contains(unsafe), unsafe);
        }
    }

    @Test
    void onlyADeadConnectionCountsNotATimeout() {
        assertTrue(RelayConnection.isDeadSocket(new IOException("HTTP/1.1 header parser received no bytes")));
        assertTrue(RelayConnection.isDeadSocket(new CompletionException(new IOException("Connection reset"))));
        assertFalse(RelayConnection.isDeadSocket(new HttpTimeoutException("request timed out")));
        assertFalse(RelayConnection.isDeadSocket(new HttpConnectTimeoutException("connect timed out")));
        assertFalse(RelayConnection.isDeadSocket(new IllegalStateException("x")));
        assertFalse(RelayConnection.isDeadSocket(null));
    }
}
