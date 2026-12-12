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

    @AfterEach
    void tearDown() throws IOException {
        if (client != null) client.shutdown();
        if (relay != null) relay.close();
    }

    private MarketClient start(Path dir, Act... acts) throws IOException {
        relay = new FakeRelay(acts);
        client = new MarketClient(() -> "http://127.0.0.1:" + relay.port(), MarketLedger.load(dir));
        return client;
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

    /** A one-request-per-connection HTTP/1.1 server on loopback. */
    private static final class FakeRelay implements AutoCloseable {
        private final ServerSocket server;
        private final Act[] acts;
        private final AtomicInteger connections = new AtomicInteger();
        private final List<JsonObject> bodies = new CopyOnWriteArrayList<>();
        private final Thread thread;

        FakeRelay(Act... acts) throws IOException {
            this.acts = acts;
            this.server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            this.thread = new Thread(this::serve, "fake-relay");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        int port() {
            return server.getLocalPort();
        }

        int connections() {
            return connections.get();
        }

        List<JsonObject> bodies() {
            return bodies;
        }

        private void serve() {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    int n = connections.getAndIncrement();
                    Act act = acts[Math.min(n, acts.length - 1)];
                    bodies.add(readBody(s));
                    if (act == Act.HANG_UP) continue; // closed with no reply: the dead keep-alive socket
                    String json = act == Act.OK ? "{\"ok\":true}" : "{\"error\":\"boom\"}";
                    String status = act == Act.OK ? "200 OK" : "500 Internal Server Error";
                    byte[] out = json.getBytes(StandardCharsets.UTF_8);
                    OutputStream o = s.getOutputStream();
                    o.write(("HTTP/1.1 " + status + "\r\nContent-Type: application/json\r\nContent-Length: " + out.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    o.write(out);
                    o.flush();
                } catch (IOException e) {
                    // closed by the test, or a client that went away
                }
            }
        }

        private static JsonObject readBody(Socket s) throws IOException {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            int length = 0;
            String line;
            while ((line = in.readLine()) != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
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
