package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A call whose connection dies under it ("HTTP/1.1 header parser received no bytes", the relay having
 * closed an idle keep-alive socket) is sent once more on a fresh connection. A local socket server plays
 * the relay: its first connection reads the request and hangs up without a byte, as the dead socket does.
 */
class MarketClientDeadSocketTest {

    /** What the fake relay does with each connection, in order; the last repeats. */
    enum Act { HANG_UP, OK, FAIL_500 }

    private FakeRelay relay;
    private MarketClient client;
    private final AtomicLong clock = new AtomicLong(1_000_000);

    @AfterEach
    void tearDown() throws IOException {
        if (client != null) client.shutdown();
        if (relay != null) relay.close();
    }

    private MarketClient start(Path dir, Act... acts) throws IOException {
        return start(dir, false, acts);
    }

    /** A client on a test clock, retrying at once (no blip wait). {@code keepAlive}: OK connections stay open. */
    private MarketClient start(Path dir, boolean keepAlive, Act... acts) throws IOException {
        relay = new FakeRelay(keepAlive, acts);
        client = new MarketClient(() -> "http://127.0.0.1:" + relay.port(), MarketLedger.load(dir),
            clock::get, new long[] {0, 0});
        return client;
    }

    @Test
    void callsCloseTogetherShareOneConnection(@TempDir Path dir) throws Exception {
        MarketClient c = start(dir, true, Act.OK);
        assertTrue(c.read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS).ok());
        clock.addAndGet(MarketClient.IDLE_REFRESH_MS - 1_000);
        assertTrue(c.read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS).ok());
        assertEquals(1, relay.connections(), "reused while the relay still holds it open");
        assertEquals(2, relay.requests());
    }

    @Test
    void aCallAfterAPauseOpensAFreshConnectionInsteadOfTheIdleOne(@TempDir Path dir) throws Exception {
        MarketClient c = start(dir, true, Act.OK);
        assertTrue(c.read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS).ok());
        clock.addAndGet(5_000); // past the relay's keep-alive: its end of the socket is gone
        assertTrue(c.read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS).ok());
        assertEquals(2, relay.connections(), "the idle socket was never reused");
        assertEquals(2, relay.requests(), "and nothing was sent twice");
    }

    @Test
    void aBlipLongerThanOneRetryIsRiddenOut(@TempDir Path dir) throws Exception {
        MarketClient.Reply r = start(dir, Act.HANG_UP, Act.HANG_UP, Act.OK).read("/market/box", new JsonObject())
            .get(20, TimeUnit.SECONDS);
        assertTrue(r.ok(), "answered on the third connection");
        assertEquals(3, relay.connections());
    }

    @Test
    void aRelayThatNeverAnswersGetsThreeTriesNoMore(@TempDir Path dir) throws Exception {
        MarketClient.Reply r = start(dir, Act.HANG_UP).read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS);
        assertEquals(0, r.status());
        assertEquals(3, relay.connections());
    }

    @Test
    void everyMutationTryTakesANewCounterAndKeepsTheKey(@TempDir Path dir) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("idem", "k1");
        assertTrue(start(dir, Act.HANG_UP, Act.HANG_UP, Act.OK).mutate("/market/list", body).get(20, TimeUnit.SECONDS).ok());
        List<JsonObject> sent = relay.bodies();
        assertEquals(3, sent.size());
        assertEquals(3, sent.stream().map(b -> b.getAsJsonObject("world").get("counter").getAsLong()).distinct().count());
        assertTrue(sent.stream().allMatch(b -> "k1".equals(b.get("idem").getAsString())));
    }

    @Test
    void aReadOnADeadConnectionIsSentAgainAndAnswers(@TempDir Path dir) throws Exception {
        MarketClient.Reply r = start(dir, Act.HANG_UP, Act.OK).read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS);
        assertTrue(r.ok(), "answered on the second connection");
        assertEquals(2, relay.connections());
    }

    @Test
    void aMutationIsSentAgainWithTheSameKeyAndANewCounter(@TempDir Path dir) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("idem", "abc123");
        MarketClient.Reply r = start(dir, Act.HANG_UP, Act.OK).mutate("/market/list", body).get(20, TimeUnit.SECONDS);
        assertTrue(r.ok());
        assertEquals(2, relay.bodies().size());
        JsonObject first = relay.bodies().get(0);
        JsonObject second = relay.bodies().get(1);
        assertEquals("abc123", first.get("idem").getAsString());
        assertEquals("abc123", second.get("idem").getAsString());
        assertNotEquals(first.getAsJsonObject("world").get("counter").getAsLong(),
            second.getAsJsonObject("world").get("counter").getAsLong(), "every send takes a new counter");
    }

    @Test
    void aMutationWithoutAKeyIsNotSentTwice(@TempDir Path dir) throws Exception {
        MarketClient.Reply r = start(dir, Act.HANG_UP, Act.OK).mutate("/market/list", new JsonObject()).get(20, TimeUnit.SECONDS);
        assertEquals(0, r.status(), "no key, so no blind resend: left to the caller's own retry");
        assertEquals(1, relay.connections());
    }

    @Test
    void aRelayAnswerIsNeverResent(@TempDir Path dir) throws Exception {
        MarketClient.Reply r = start(dir, Act.FAIL_500).read("/market/box", new JsonObject()).get(20, TimeUnit.SECONDS);
        assertEquals(500, r.status());
        assertEquals(1, relay.connections());
    }

    @Test
    void onlyADeadConnectionCountsNotATimeout() {
        assertTrue(MarketClient.isDeadSocket(new IOException("HTTP/1.1 header parser received no bytes")));
        assertTrue(MarketClient.isDeadSocket(new CompletionException(new IOException("Connection reset"))));
        assertFalse(MarketClient.isDeadSocket(new HttpTimeoutException("request timed out")));
        assertFalse(MarketClient.isDeadSocket(new HttpConnectTimeoutException("connect timed out")));
        assertFalse(MarketClient.isDeadSocket(new IllegalStateException("x")));
        assertFalse(MarketClient.isDeadSocket(null));
    }

    /**
     * An HTTP/1.1 server on loopback. Each connection gets the next {@link Act} (the last repeats). With
     * {@code keepAlive}, an OK connection stays open for more requests, as the relay's does.
     */
    private static final class FakeRelay implements AutoCloseable {
        private final ServerSocket server;
        private final boolean keepAlive;
        private final Act[] acts;
        private final AtomicInteger connections = new AtomicInteger();
        private final AtomicInteger requests = new AtomicInteger();
        private final List<JsonObject> bodies = new CopyOnWriteArrayList<>();

        FakeRelay(boolean keepAlive, Act... acts) throws IOException {
            this.keepAlive = keepAlive;
            this.acts = acts;
            this.server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(this::accept, "fake-relay");
            t.setDaemon(true);
            t.start();
        }

        int port() {
            return server.getLocalPort();
        }

        int connections() {
            return connections.get();
        }

        int requests() {
            return requests.get();
        }

        List<JsonObject> bodies() {
            return bodies;
        }

        private void accept() {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Act act = acts[Math.min(connections.getAndIncrement(), acts.length - 1)];
                    Thread t = new Thread(() -> serve(s, act), "fake-relay-conn");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    // closed by the test
                }
            }
        }

        private void serve(Socket s, Act act) {
            try (s) {
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                OutputStream o = s.getOutputStream();
                do {
                    JsonObject body = readBody(in);
                    if (body == null) return; // the client closed the connection
                    requests.incrementAndGet();
                    bodies.add(body);
                    if (act == Act.HANG_UP) return; // closed with no reply: the dead keep-alive socket
                    String json = act == Act.OK ? "{\"ok\":true}" : "{\"error\":\"boom\"}";
                    String status = act == Act.OK ? "200 OK" : "500 Internal Server Error";
                    byte[] out = json.getBytes(StandardCharsets.UTF_8);
                    o.write(("HTTP/1.1 " + status + "\r\nContent-Type: application/json\r\nContent-Length: " + out.length
                        + (keepAlive ? "" : "\r\nConnection: close") + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    o.write(out);
                    o.flush();
                } while (keepAlive && act == Act.OK);
            } catch (IOException e) {
                // the client went away
            }
        }

        /** The next request's JSON body, or null at the end of the stream. */
        private static JsonObject readBody(BufferedReader in) throws IOException {
            int length = 0;
            String line = in.readLine();
            if (line == null) return null;
            while (line != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
                line = in.readLine();
            }
            char[] buf = new char[length];
            int read = 0;
            while (read < length) {
                int r = in.read(buf, read, length - read);
                if (r < 0) break;
                read += r;
            }
            return JsonParser.parseString(new String(buf, 0, read)).getAsJsonObject();
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }
}
