package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.OwnerProof;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/** What a one-time claim sends, when it is sent again, and that it answers once. */
class SignedRelayClaimTest {

    private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String SENT = "{\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"id\":\"r1\",\"nonce\":\"abc\"}";
    private static final SignedRelayClaim CLAIM = new SignedRelayClaim("test", "/test/claim", "test-claim",
        Duration.ofSeconds(5), List.of(Duration.ZERO, Duration.ofMillis(5)), List.of("id", "nonce"));

    private record Reply(int status, String body) {}

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> refused = new CopyOnWriteArrayList<>();
    private volatile OwnerProof proof;
    private HttpServer server;

    @BeforeEach
    void proofs() {
        RequestProof.useSource(new RequestProof.Source() {
            @Override
            public CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl) {
                assertEquals(PLAYER, uuid);
                return CompletableFuture.completedFuture(proof);
            }

            @Override
            public void refused(String baseUrl, UUID uuid, String serverId) {
                refused.add(serverId);
            }
        });
    }

    @AfterEach
    void tearDown() {
        RequestProof.useSource(null);
        if (server != null) server.stop(0);
    }

    /** Claims against a relay giving {@code replies} in order (the last repeats); every callback it got. */
    private List<Boolean> claim(Reply... replies) throws Exception {
        AtomicInteger next = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            requests.add(ex.getRequestMethod() + " " + ex.getRequestURI() + " "
                + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Reply r = replies[Math.min(next.getAndIncrement(), replies.length - 1)];
            byte[] out = r.body().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(r.status(), out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        BlockingQueue<Boolean> answers = new LinkedBlockingQueue<>();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        CLAIM.send(JsonParser.parseString(SENT).getAsJsonObject(), () -> base, answers::add);
        Boolean first = answers.poll(10, TimeUnit.SECONDS);
        assertNull(answers.poll(100, TimeUnit.MILLISECONDS), "answered once");
        return List.of(first);
    }

    @Test
    void aRefusalIsFinalAndTheBodyGoesOutAsGiven() throws Exception {
        assertEquals(List.of(false), claim(new Reply(200, "{\"ok\":true,\"first\":false,\"reason\":\"claimed\"}")));
        assertEquals(List.of("POST /test/claim " + SENT), requests);
    }

    @Test
    void aPlainClientErrorIsFinal() throws Exception {
        assertEquals(List.of(false), claim(new Reply(404, "{}")));
        assertEquals(1, requests.size());
    }

    @Test
    void aBusyOrBrokenRelayIsAskedAgainWithTheSameNonceThenGivenUpOn() throws Exception {
        assertEquals(List.of(false), claim(new Reply(429, "{}"), new Reply(503, "<html>")));
        String post = "POST /test/claim " + SENT;
        assertEquals(List.of(post, post, post), requests);
    }

    @Test
    void anUnsignedYesIsNotAYes() throws Exception {
        assertEquals(List.of(false), claim(new Reply(200, "{\"ok\":true,\"first\":true}")));
        assertEquals(1, requests.size());
    }

    @Test
    void aProofTheRelayRefusesIsDroppedAndTheClaimSentAgain() throws Exception {
        proof = new OwnerProof("Alex", "dtp1.a");
        claim(new Reply(200, "{\"first\":false,\"reason\":\"proof_required\"}"), new Reply(200, "{\"first\":false}"));
        assertEquals(List.of("dtp1.a"), refused);
        assertEquals(2, requests.size());
        JsonObject body = JsonParser.parseString(requests.get(0).substring("POST /test/claim ".length())).getAsJsonObject();
        assertEquals("dtp1.a", body.getAsJsonObject("proof").get("serverId").getAsString());
    }

    @Test
    void aRelayAddressThatIsNoAddressAnswersNo() throws Exception {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        CLAIM.send(JsonParser.parseString(SENT).getAsJsonObject(), () -> "not a url", answer::complete);
        assertFalse(answer.get(10, TimeUnit.SECONDS));
    }

    @Test
    void theRestoresWaitThreeAndEightSeconds() {
        List<Duration> delays = List.of(Duration.ofSeconds(3), Duration.ofSeconds(8));
        assertEquals(new SignedRelayClaim("restore", "/restore/claim", "restore-claim", Duration.ofSeconds(10), delays,
            List.of("id", "nonce", "world")), InventoryRestoreClient.CLAIM);
        assertEquals(new SignedRelayClaim("nap restore", "/nap-restore/claim", "nap-restore-claim", Duration.ofSeconds(20),
            delays, List.of("id", "nonce")), NapRestoreClient.CLAIM);
        assertEquals(new SignedRelayClaim("room restore", "/room-restore/claim", "room-restore-claim", Duration.ofSeconds(20),
            delays, List.of("id", "nonce")), RoomRestoreClient.CLAIM);
    }
}
