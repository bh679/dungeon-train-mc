package games.brennan.dungeontrain.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The kept answer changes only when the relay really gives one. */
class CachedRelayAnswerTest {

    private final CachedRelayAnswer<Integer> answer =
        new CachedRelayAnswer<>("test", 0, body -> body.isEmpty() ? null : Integer.valueOf(body));
    private volatile int status = 200;
    private volatile String body = "";
    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
            if (out.length > 0) ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private int after(int status, String body) throws Exception {
        this.status = status;
        this.body = body;
        answer.fetch("http://127.0.0.1:" + server.getAddress().getPort() + "/x").get(10, TimeUnit.SECONDS);
        return answer.get();
    }

    @Test
    void onlyARealAnswerReplacesTheLastOne() throws Exception {
        assertEquals(0, answer.get());
        assertEquals(7, after(200, "7"));
        assertEquals(7, after(500, "8"), "a failure keeps it");
        assertEquals(7, after(200, ""), "no answer in the body keeps it");
        assertEquals(7, after(200, "<html>"), "an unreadable body keeps it");
        answer.fetch("not a url").get(1, TimeUnit.SECONDS);
        assertEquals(7, answer.get());
        assertEquals(9, after(200, "9"));
    }
}
