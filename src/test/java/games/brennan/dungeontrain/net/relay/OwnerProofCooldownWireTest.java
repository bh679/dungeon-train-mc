package games.brennan.dungeontrain.net.relay;

import com.sun.net.httpserver.HttpServer;
import games.brennan.dungeontrain.net.relay.OwnerProofCooldown.Outcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The real relay challenge call through the brake, against a stub relay that counts what reaches it:
 * after Mojang refuses once, a storm of callers sends the relay nothing more until the brake lifts.
 */
class OwnerProofCooldownWireTest {

    private HttpServer relay;
    private final AtomicInteger challenges = new AtomicInteger();
    private String baseUrl;

    @BeforeEach
    void startRelay() throws Exception {
        relay = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        relay.createContext("/carriages/owner-proof", ex -> {
            challenges.incrementAndGet();
            byte[] body = ("{\"ok\":true,\"serverId\":\"00000000" + "b".repeat(32) + "\",\"ttlMs\":120000}")
                .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        relay.start();
        baseUrl = "http://127.0.0.1:" + relay.getAddress().getPort();
    }

    @AfterEach
    void stopRelay() {
        relay.stop(0);
    }

    @Test
    void aRefusedJoinStopsTheChallengeStorm() throws Exception {
        AtomicLong now = new AtomicLong(5_000_000L);
        OwnerProofCooldown cooldown = new OwnerProofCooldown(now::get);
        AtomicInteger joins = new AtomicInteger();
        String uuid = UUID.randomUUID().toString();

        String first = cooldown.prove(() -> SharedCarriageClient.ownerProofChallenge(uuid, baseUrl), id -> {
            joins.incrementAndGet();
            return Outcome.REFUSED;
        }).get(20, TimeUnit.SECONDS);
        assertEquals("", first);
        assertEquals(1, challenges.get());

        // ~13 minutes of the old storm (two callers every 3 s), squeezed into the first 2-minute hold.
        for (int i = 0; i < 80; i++) {
            now.addAndGet(1_000L);
            assertEquals("", cooldown.prove(() -> SharedCarriageClient.ownerProofChallenge(uuid, baseUrl), id -> {
                joins.incrementAndGet();
                return Outcome.REFUSED;
            }).get(20, TimeUnit.SECONDS));
        }
        assertEquals(1, challenges.get(), "nothing reached the relay while held back");
        assertEquals(1, joins.get(), "nothing reached Mojang while held back");

        now.addAndGet(OwnerProofCooldown.REFUSED_WAITS_MS[0]);
        assertEquals("", cooldown.prove(() -> SharedCarriageClient.ownerProofChallenge(uuid, baseUrl),
            id -> Outcome.REFUSED).get(20, TimeUnit.SECONDS));
        assertEquals(2, challenges.get(), "one check after the hold, then held again");
    }
}
