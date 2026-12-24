package games.brennan.dungeontrain.net.relay;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerVouchersTest {

    private static final UUID ALEX = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private static final UUID STEVE = UUID.fromString("fedcba98-7654-3210-fedc-ba9876543210");
    private static final String RELAY = "https://relay.test/cap";
    private static final String VOUCHER = "dtv1.eyJ1IjoiMDEyMzQ1NjcifQ.c2lnbmF0dXJlc2lnbmF0dXJl";
    private static final long T0 = 1_800_000_000_000L;

    @AfterEach
    void clear() {
        PlayerVouchers.clearForTests();
    }

    @Test
    void aHeldVoucherIsOfferedAsThatPlayersProof() {
        PlayerVouchers.put(ALEX, "Alex", RELAY, VOUCHER, T0);
        SharedCarriageClient.OwnerProof proof = PlayerVouchers.proof(ALEX, RELAY, T0 + 1000);
        assertNotNull(proof);
        assertEquals("Alex", proof.name());
        assertEquals(VOUCHER, proof.serverId());
        assertNull(PlayerVouchers.proof(STEVE, RELAY, T0), "nobody else's");
    }

    @Test
    void itIsOfferedOnlyToTheRelayItIsForAndOnlyForItsHour() {
        PlayerVouchers.put(ALEX, "Alex", RELAY, VOUCHER, T0);
        assertNull(PlayerVouchers.proof(ALEX, "https://other.test/cap", T0), "another relay never sees it");
        assertNotNull(PlayerVouchers.proof(ALEX, RELAY, T0 + PlayerVouchers.KEEP_MS));
        assertNull(PlayerVouchers.proof(ALEX, RELAY, T0 + PlayerVouchers.KEEP_MS + 1));
        assertNull(PlayerVouchers.proof(ALEX, RELAY, T0), "gone once it has lapsed");
    }

    @Test
    void onlyVoucherShapedTextIsKept() {
        for (String bad : new String[] {null, "", "dtp1.eyJ1IjoiMDEyMzQ1NjcifQ.c2lnbmF0dXJlc2lnbmF0dXJl",
                "00000000aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "dtv1.x.y", "dtv1.has space.c2lnbmF0dXJlc2lnbmF0dXJl",
                "dtv1." + "a".repeat(600) + ".c2lnbmF0dXJlc2lnbmF0dXJl"}) {
            assertFalse(PlayerVouchers.acceptable(bad), String.valueOf(bad));
            PlayerVouchers.put(ALEX, "Alex", RELAY, bad, T0);
            assertNull(PlayerVouchers.proof(ALEX, RELAY, T0));
        }
        assertTrue(PlayerVouchers.acceptable(VOUCHER));
        PlayerVouchers.put(ALEX, "not a name!", RELAY, VOUCHER, T0);
        assertNull(PlayerVouchers.proof(ALEX, RELAY, T0), "a name the relay could not match");
    }

    @Test
    void aNewerVoucherReplacesTheOlder() {
        String newer = "dtv1.eyJ1IjoiOTk5OTk5OTkifQ.bmV3ZXJzaWduYXR1cmVuZXdlcg";
        PlayerVouchers.put(ALEX, "Alex", RELAY, VOUCHER, T0);
        PlayerVouchers.put(ALEX, "Alex", RELAY, newer, T0 + 5);
        assertEquals(newer, PlayerVouchers.proof(ALEX, RELAY, T0 + 10).serverId());
        assertTrue(PlayerVouchers.isVoucher(newer));
        assertFalse(PlayerVouchers.isVoucher("dtp1.abc.def"));
    }
}
