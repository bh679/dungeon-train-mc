package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.OwnerProof;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A proof travels with a relay request when there is one, and never holds the request up when there isn't. */
class RequestProofTest {

    private static final UUID ALEX = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String BARE = "069a79f444e94726a5befca90e38aaf5";
    private static final String BODY = "{\"uuid\":\"" + BARE + "\",\"id\":\"r1\"}";
    private static final String SECRET = "dtp1.abc-_.DEF";
    private static final OwnerProof PROOF = new OwnerProof("Alex", SECRET);
    private static final String BASE = "https://relay.test";

    /** Hands out whatever future the test sets; notes what was refused. */
    private static final class FakeSource implements RequestProof.Source {
        volatile CompletableFuture<OwnerProof> next = CompletableFuture.completedFuture(PROOF);
        final List<String> asked = new CopyOnWriteArrayList<>();
        final List<String> refused = new CopyOnWriteArrayList<>();

        @Override
        public CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl) {
            asked.add(uuid + "@" + baseUrl);
            return next;
        }

        @Override
        public void refused(String baseUrl, UUID uuid, String serverId) {
            refused.add(serverId);
        }
    }

    private final FakeSource source = new FakeSource();
    private final List<String> sent = new CopyOnWriteArrayList<>();
    /** The bodies that went out inside a /telemetry/batch POST, one per line. */
    private final List<String> batched = new CopyOnWriteArrayList<>();
    private volatile int status = 200;

    @BeforeEach
    void use() {
        RequestProof.useSource(source);
    }

    @AfterEach
    void restore() {
        RequestProof.useSource(null);
    }

    private RelayOutbox outbox(Path file) {
        return new RelayOutbox(() -> file, (url, body) -> {
            sent.add(body);
            return CompletableFuture.completedFuture(status);
        }, (url, ndjson) -> {
            com.google.gson.JsonArray results = new com.google.gson.JsonArray();
            for (String line : ndjson.split("\n")) {
                JsonObject l = JsonParser.parseString(line).getAsJsonObject();
                batched.add(l.get("body").toString());
                JsonObject r = new JsonObject();
                r.addProperty("key", l.get("key").getAsString());
                r.addProperty("status", status);
                results.add(r);
            }
            JsonObject answer = new JsonObject();
            answer.add("results", results);
            return CompletableFuture.completedFuture(new RelayOutbox.RelayResponse(status, answer.toString()));
        }, () -> BASE, System::currentTimeMillis);
    }

    /** Everything that left, on its own or inside a batch. */
    private List<String> allSent() {
        List<String> all = new java.util.ArrayList<>(sent);
        all.addAll(batched);
        return all;
    }

    @Test
    void everyListedPathIsSentWithAProof(@TempDir Path dir) {
        RelayOutbox box = outbox(dir.resolve("o.json"));
        for (String path : RelayOutbox.PROOF_PATHS) box.enqueue(path, BODY);
        assertEquals(RelayOutbox.PROOF_PATHS.size(), allSent().size());
        assertEquals(1, batched.size(), "the run summary goes in the batch, with its proof");
        for (String body : allSent()) {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            assertEquals("r1", o.get("id").getAsString(), "the rest of the body is kept");
            assertEquals("Alex", o.getAsJsonObject("proof").get("name").getAsString());
            assertEquals(SECRET, o.getAsJsonObject("proof").get("serverId").getAsString());
        }
        assertEquals(ALEX + "@" + BASE, source.asked.get(0));
        assertEquals(0, box.pendingCount());
    }

    @Test
    void aServerOffersThePlayersVoucherOnlyOnTheVoucherPaths(@TempDir Path dir) {
        String voucher = "dtv1.eyJ1IjoiMDY5YTc5ZjQifQ.c2lnbmF0dXJlc2lnbmF0dXJl";
        source.next = CompletableFuture.completedFuture(null);   // this process cannot prove Alex itself
        PlayerVouchers.put(ALEX, "Alex", BASE, voucher, System.currentTimeMillis());
        try {
            RelayOutbox box = outbox(dir.resolve("o.json"));
            for (String path : RelayOutbox.PROOF_PATHS) box.enqueue(path, BODY);
            int withVoucher = 0;
            for (String body : allSent()) {
                JsonObject o = JsonParser.parseString(body).getAsJsonObject();
                if (!o.has("proof")) continue;
                assertEquals(voucher, o.getAsJsonObject("proof").get("serverId").getAsString());
                assertEquals("Alex", o.getAsJsonObject("proof").get("name").getAsString());
                withVoucher++;
            }
            assertEquals(RelayOutbox.VOUCHER_PATHS.size(), withVoucher, "restores never see a voucher");
            assertTrue(RelayOutbox.PROOF_PATHS.containsAll(RelayOutbox.VOUCHER_PATHS));
            assertTrue(batched.get(0).contains(voucher), "the run summary in the batch carries it");
            assertNull(RequestProof.obtain(ALEX, BASE).join(), "the plain ask never falls back to a voucher");
            assertEquals(voucher, RequestProof.obtainOrVoucher(ALEX, BASE).join().serverId());
            assertNull(RequestProof.obtainOrVoucher(ALEX, "https://other.test").join(), "another relay gets nothing");
        } finally {
            PlayerVouchers.clearForTests();
        }
    }

    @Test
    void aPlayersOwnProofIsPreferredToTheirVoucher() {
        PlayerVouchers.put(ALEX, "Alex", BASE, "dtv1.eyJ1IjoiMDY5YTc5ZjQifQ.c2lnbmF0dXJlc2lnbmF0dXJl",
                System.currentTimeMillis());
        try {
            assertEquals(SECRET, RequestProof.obtainOrVoucher(ALEX, BASE).join().serverId());
        } finally {
            PlayerVouchers.clearForTests();
        }
    }

    @Test
    void otherPathsNeverAskForOne(@TempDir Path dir) {
        outbox(dir.resolve("o.json")).enqueue("/books/submit", BODY);
        assertEquals(List.of(BODY), sent);
        assertTrue(source.asked.isEmpty());
    }

    @Test
    void theStoredQueueNeverHoldsAProof(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("o.json");
        status = 503;
        RelayOutbox box = outbox(file);
        for (String path : RelayOutbox.PROOF_PATHS) box.enqueue(path, BODY);
        box.flush();
        assertTrue(sent.get(0).contains(SECRET));
        assertEquals(RelayOutbox.PROOF_PATHS.size(), box.pendingCount());
        String stored = Files.readString(file);
        assertFalse(stored.contains(SECRET) || stored.contains("proof"), stored);
    }

    @Test
    void aWatchedPathsHandlerGetsTheBodyWithoutTheProof(@TempDir Path dir) {
        List<String> handled = new CopyOnWriteArrayList<>();
        RelayOutbox box = new RelayOutbox(() -> dir.resolve("o.json"),
            (url, body) -> CompletableFuture.completedFuture(200),
            (url, body) -> CompletableFuture.completedFuture(new RelayOutbox.RelayResponse(200, "{}")),
            (url, body) -> {
                sent.add(body);
                return CompletableFuture.completedFuture(new RelayOutbox.RelayResponse(200, "{}"));
            }, () -> BASE, System::currentTimeMillis);
        box.onResponse("/hacks/report", (request, code, answer) -> handled.add(request));
        box.enqueue("/hacks/report", BODY);
        assertTrue(sent.get(0).contains(SECRET));
        assertEquals(List.of(BODY), handled);
    }

    @Test
    void noProofAFailedOneOrABadOneSendsTheBodyAsItWas(@TempDir Path dir) {
        RelayOutbox box = outbox(dir.resolve("o.json"));
        source.next = CompletableFuture.completedFuture(null);
        box.enqueue("/hacks/report", BODY);
        source.next = CompletableFuture.failedFuture(new IllegalStateException());
        box.enqueue("/hacks/report", BODY);
        source.next = null;
        box.enqueue("/hacks/report", BODY);
        source.next = CompletableFuture.completedFuture(new OwnerProof("Alex", "a\r\nb"));
        box.enqueue("/hacks/report", BODY);
        box.enqueue("/hacks/report", "{\"no\":\"player\"}");
        assertEquals(List.of(BODY, BODY, BODY, BODY, "{\"no\":\"player\"}"), sent);
        assertEquals(0, box.pendingCount());
    }

    @Test
    void theSignedInAccountSourceGivesNoneWithoutAClient(@TempDir Path dir) {
        RequestProof.useSource(null);
        outbox(dir.resolve("o.json")).enqueue("/hacks/report", BODY);
        assertEquals(List.of(BODY), sent);
    }

    @Test
    void aSlowProofStopsHoldingTheRequestAndStaysGoodForTheNextOne() throws Exception {
        CompletableFuture<OwnerProof> slow = new CompletableFuture<>();
        source.next = slow;
        assertNull(RequestProof.obtain(ALEX, BASE, 20).get(5, TimeUnit.SECONDS));
        assertFalse(slow.isDone(), "the shared proof is left running");
        CompletableFuture<OwnerProof> patient = RequestProof.obtain(ALEX, BASE, 5_000);
        slow.complete(PROOF);
        assertSame(PROOF, patient.get(5, TimeUnit.SECONDS));
    }

    @Test
    void anItemWaitingForItsProofIsNotSentTwice(@TempDir Path dir) {
        CompletableFuture<OwnerProof> slow = new CompletableFuture<>();
        source.next = slow;
        RelayOutbox box = outbox(dir.resolve("o.json"));
        box.enqueue("/hacks/report", BODY);
        box.flush();
        assertTrue(sent.isEmpty());
        slow.complete(PROOF);
        assertEquals(1, sent.size());
        assertEquals(0, box.pendingCount());
    }

    @Test
    void aRestoreAnswerTheRelayWantsAProofForIsKeptAndProvedAgain(@TempDir Path dir) {
        status = 403;
        RelayOutbox box = outbox(dir.resolve("o.json"));
        box.enqueue(NapRestoreClient.ACK_PATH, BODY);
        box.enqueue(InventoryRestoreClient.ACK_PATH, BODY);
        assertEquals(2, box.pendingCount());
        assertTrue(source.refused.contains(SECRET));
        status = 200;
        box.flush();
        assertEquals(0, box.pendingCount());
        status = 403;
        box.enqueue("/hacks/report", BODY);
        assertEquals(0, box.pendingCount(), "a 403 anywhere else is still final");
    }

    @Test
    void readsThePlayerAndTheReason() {
        assertEquals(ALEX, RequestProof.uuidOf(BODY));
        assertEquals(ALEX, RequestProof.uuidOf("{\"uuid\":\"" + ALEX + "\"}"));
        assertNull(RequestProof.uuidOf("{\"uuid\":\"nope\"}"));
        assertNull(RequestProof.uuidOf("not json"));
        assertTrue(RequestProof.wantsProof("{\"first\":false,\"reason\":\"proof_required\"}"));
        assertFalse(RequestProof.wantsProof("{\"first\":false,\"reason\":\"claimed\"}"));
        assertFalse(RequestProof.wantsProof("<html>"));
    }

    /** One request as a server saw it. */
    private record Seen(String uri, String name, String serverId, String body) {}

    @Test
    void lookupsUseHeadersAndClaimsTheBodyNeverTheUrl() throws Exception {
        BlockingQueue<Seen> seen = new LinkedBlockingQueue<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            seen.add(new Seen(ex.getRequestURI().toString(), ex.getRequestHeaders().getFirst(RequestProof.NAME_HEADER),
                ex.getRequestHeaders().getFirst(RequestProof.SERVER_ID_HEADER),
                new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            ex.sendResponseHeaders(400, -1);
            ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            NapRestoreClient.fetch(ALEX, base, PROOF, o -> { });
            checkLookup(seen.poll(10, TimeUnit.SECONDS), "/nap-restore/pending?uuid=" + BARE, true);
            NapRestoreClient.fetch(ALEX, base, null, o -> { });
            checkLookup(seen.poll(10, TimeUnit.SECONDS), "/nap-restore/pending?uuid=" + BARE, false);
            InventoryRestoreClient.fetch(ALEX, base, PROOF, o -> { });
            checkLookup(seen.poll(10, TimeUnit.SECONDS), "/restore/pending?uuid=" + BARE + "&ec=1&claim=1&prog=1", true);
            InventoryRestoreClient.fetch(ALEX, base, null, o -> { });
            checkLookup(seen.poll(10, TimeUnit.SECONDS), "/restore/pending?uuid=" + BARE + "&ec=1&claim=1&prog=1", false);

            JsonObject claim = JsonParser.parseString(BODY).getAsJsonObject();
            CompletableFuture<Boolean> nap = new CompletableFuture<>();
            NapRestoreClient.CLAIM.send(claim, () -> base, nap::complete);
            checkClaim(seen.poll(10, TimeUnit.SECONDS), "/nap-restore/claim");
            assertFalse(nap.get(10, TimeUnit.SECONDS));
            CompletableFuture<Boolean> inv = new CompletableFuture<>();
            InventoryRestoreClient.CLAIM.send(claim, () -> base, inv::complete);
            checkClaim(seen.poll(10, TimeUnit.SECONDS), "/restore/claim");
            assertFalse(inv.get(10, TimeUnit.SECONDS));
            assertFalse(claim.has("proof"), "the claim its answer is checked against is untouched");
        } finally {
            server.stop(0);
        }
    }

    private static void checkLookup(Seen s, String uri, boolean proven) {
        assertNotNull(s);
        assertEquals(uri, s.uri());
        assertEquals(proven ? "Alex" : null, s.name());
        assertEquals(proven ? SECRET : null, s.serverId());
    }

    private static void checkClaim(Seen s, String uri) {
        assertNotNull(s);
        assertEquals(uri, s.uri());
        assertTrue(s.body().contains(SECRET));
    }
}
