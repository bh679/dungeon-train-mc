package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.net.relay.EchoDropClaimClient.Answer;
import games.brennan.dungeontrain.net.relay.FakeRelay.Act;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Echo drop claims come minutes apart: each opens a connection of its own rather than try the idle one. */
class EchoDropClaimConnectionTest {

    private final AtomicLong clock = new AtomicLong(1_000_000);
    private FakeRelay relay;
    private RelayConnection connection;

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) connection.shutdown();
        if (relay != null) relay.close();
    }

    private void start(boolean keepAlive, Act... acts) throws Exception {
        relay = new FakeRelay(keepAlive, acts);
        connection = new RelayConnection("echo-test", () -> HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(4)).build(), clock::get, new long[] {0, 0});
    }

    private Answer claim() throws Exception {
        CompletableFuture<Answer> answer = new CompletableFuture<>();
        JsonObject body = EchoDropClaimClient.body(UUID.randomUUID(), "k", UUID.randomUUID(), true);
        EchoDropClaimClient.send(connection, "http://127.0.0.1:" + relay.port(), body, answer::complete);
        return answer.get(10, TimeUnit.SECONDS);
    }

    @Test
    void aClaimAfterAPauseOpensAFreshConnection() throws Exception {
        start(true, Act.OK);
        claim();
        clock.addAndGet(120_000);
        claim();
        assertEquals(2, relay.connections());
        assertEquals(2, relay.requests(), "and neither was sent twice");
    }

    @Test
    void aDeadConnectionCostsOneOfTheTwoTriesAndNoMore() throws Exception {
        start(false, Act.HANG_UP);
        assertEquals(Answer.NONE, claim());
        assertEquals(EchoDropClaimClient.TRIES, relay.requests());
    }
}
