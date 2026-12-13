package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketAccountTest {

    /** What an offline-mode server (and many third-party launchers) give the player "tianyuan". */
    private static final UUID OFFLINE =
        UUID.nameUUIDFromBytes("OfflinePlayer:tianyuan".getBytes(StandardCharsets.UTF_8));
    /** A Mojang/Microsoft account uuid: always version 4. */
    private static final UUID MOJANG = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

    @Test
    void offlineUuidIsVersionThree() {
        assertEquals(3, OFFLINE.version());
        assertEquals(4, MOJANG.version());
        assertTrue(MarketAccount.isOfflineUuid(OFFLINE));
        assertFalse(MarketAccount.isOfflineUuid(MOJANG));
        assertFalse(MarketAccount.isOfflineUuid(null));
    }

    @Test
    void offlineUuidTradesUnprovenEvenWhenTheLauncherReportsMicrosoft() {
        assertFalse(MarketAccount.mustProve(true, true, true, OFFLINE));
    }

    @Test
    void signedInMojangHostMustProve() {
        assertTrue(MarketAccount.mustProve(true, true, true, MOJANG));
    }

    @Test
    void mojangUuidWithoutEveryConditionStaysUnproven() {
        assertFalse(MarketAccount.mustProve(false, true, true, MOJANG), "dedicated server");
        assertFalse(MarketAccount.mustProve(true, false, true, MOJANG), "LAN guest");
        assertFalse(MarketAccount.mustProve(true, true, false, MOJANG), "not signed in to Microsoft");
    }

    @Test
    void aFailedProofIsTryAgainNotSignIn() {
        // Only a signed-in host must prove, so a missing proof is never "sign in".
        assertEquals("not_proven", MarketAccount.missingAccountError(true, true), "Mojang refused or held back");
        assertEquals("unreachable", MarketAccount.missingAccountError(true, false), "the relay didn't answer");
        assertEquals("not_signed_in", MarketAccount.missingAccountError(false, true));
        assertEquals("not_signed_in", MarketAccount.missingAccountError(false, false));
    }
}
