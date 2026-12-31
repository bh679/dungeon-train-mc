package games.brennan.dungeontrain.net.relay;

import games.brennan.discordpresence.compat.EchoUploadHooks;
import games.brennan.dungeontrain.compat.EchoUploadBridge;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.OwnerProof;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The proof handed to DiscordPresence for an upload about a player is that player's own, by the rule a
 * run summary follows: this game's account for its own player, else the voucher that player's game
 * handed this server.
 */
class EchoUploadProofSourceTest {

    private static final UUID HOST = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final UUID GUEST = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID STRANGER = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private static final String BASE = "https://relay.test";
    private static final String HOST_PASS = "dtp1.host-_.PASS";
    private static final String GUEST_VOUCHER = "dtv1.eyJ1IjoiMTExMTExMTEifQ.c2lnbmF0dXJlc2lnbmF0dXJl";

    private final List<UUID> asked = new CopyOnWriteArrayList<>();

    @BeforeEach
    void use() {
        // This process is the host's game: it can prove the host and nobody else.
        RequestProof.useSource(new RequestProof.Source() {
            @Override
            public CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl) {
                asked.add(uuid);
                return CompletableFuture.completedFuture(HOST.equals(uuid) ? new OwnerProof("Host", HOST_PASS) : null);
            }

            @Override
            public void refused(String baseUrl, UUID uuid, String serverId) {}
        });
        PlayerVouchers.put(GUEST, "Guest", BASE, GUEST_VOUCHER, System.currentTimeMillis());
    }

    @AfterEach
    void restore() {
        RequestProof.useSource(null);
        PlayerVouchers.clearForTests();
        EchoUploadHooks.installProofSource(null);
    }

    @Test
    void eachPlayerOnAPartyServerGetsTheirOwnProof() {
        EchoUploadHooks.Proof host = EchoUploadBridge.proofFor(HOST, BASE, BASE).join();
        EchoUploadHooks.Proof guest = EchoUploadBridge.proofFor(GUEST, BASE, BASE).join();

        assertEquals("Host", host.name());
        assertEquals(HOST_PASS, host.serverId());
        assertEquals("Guest", guest.name());
        assertEquals(GUEST_VOUCHER, guest.serverId());
        assertEquals(List.of(HOST, GUEST), asked, "asked by the upload's own player");
    }

    @Test
    void aPlayerNobodyCanProveGetsNone() {
        assertNull(EchoUploadBridge.proofFor(STRANGER, BASE, BASE).join());
        assertNull(EchoUploadBridge.proofFor(null, BASE, BASE).join());
    }

    @Test
    void aProofIsNeverGivenForAnUploadToAnotherRelay() {
        assertNull(EchoUploadBridge.proofFor(HOST, BASE, "https://other.test").join());
        assertNull(EchoUploadBridge.proofFor(GUEST, BASE, "").join());
        assertNull(EchoUploadBridge.proofFor(HOST, "", "").join());
        assertTrue(asked.isEmpty(), "and none is asked for");
    }

    @Test
    void theHookSeesTheSameProofThroughTheSeam() {
        EchoUploadHooks.installProofSource(player -> EchoUploadBridge.proofFor(player, BASE, BASE));
        assertEquals(GUEST_VOUCHER, EchoUploadHooks.proofFor(GUEST).join().serverId());
        assertEquals(HOST_PASS, EchoUploadHooks.proofFor(HOST).join().serverId());
        assertNull(EchoUploadHooks.proofFor(STRANGER).join());
    }
}
