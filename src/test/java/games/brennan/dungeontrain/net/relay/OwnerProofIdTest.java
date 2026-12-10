package games.brennan.dungeontrain.net.relay;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import static org.junit.jupiter.api.Assertions.*;

final class OwnerProofIdTest {

    /** A server login id, built the way the vanilla client and server build it. */
    private static String vanillaHash(byte[] digest) {
        return new BigInteger(digest).toString(16);
    }

    private static byte[] sha1(String s) throws Exception {
        return MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void acceptsTheRelayShape() {
        assertTrue(OwnerProofId.acceptable("00000000" + "0123456789abcdef0123456789abcdef"));
        assertTrue(OwnerProofId.acceptable("00000000" + "ffffffffffffffffffffffffffffffff"));
    }

    @Test
    void refusesEverythingElse() {
        assertFalse(OwnerProofId.acceptable(null));
        assertFalse(OwnerProofId.acceptable(""));
        assertFalse(OwnerProofId.acceptable("4ed1f46bbe04bc756bcb17c0c7ce3e4632f06a48"), "plain 40 hex");
        assertFalse(OwnerProofId.acceptable("-7c9d5b0044c130109a5d7b5fb5c317c02b4e28c1"), "negative hash");
        assertFalse(OwnerProofId.acceptable("00000000" + "0123456789ABCDEF0123456789ABCDEF"), "uppercase");
        assertFalse(OwnerProofId.acceptable("00000000" + "0123456789abcdef0123456789abcde"), "39 chars");
        assertFalse(OwnerProofId.acceptable("00000000" + "0123456789abcdef0123456789abcdef0"), "41 chars");
        assertFalse(OwnerProofId.acceptable("00000000" + "0123456789abcdef0123456789abcdeg"), "non-hex");
        assertFalse(OwnerProofId.acceptable(" 00000000" + "0123456789abcdef0123456789abcde"), "whitespace");
        assertFalse(OwnerProofId.acceptable("00000000" + "0123456789abcdef0123456789abcdef\n"), "newline");
        assertFalse(OwnerProofId.acceptable("0000000" + "10123456789abcdef0123456789abcdef"), "seven zeros");
    }

    @Test
    void vanillaHashHelperMatchesKnownExamples() throws Exception {
        assertEquals("4ed1f46bbe04bc756bcb17c0c7ce3e4632f06a48", vanillaHash(sha1("Notch")));
        assertEquals("-7c9d5b0044c130109a5d7b5fb5c317c02b4e28c1", vanillaHash(sha1("jeb_")));
        assertEquals("88e16a1019277b15d58faf0541e11910eb756f6", vanillaHash(sha1("simon")));
    }

    @Test
    void noRealServerIdIsEverAccepted() {
        SecureRandom rnd = new SecureRandom();
        byte[] digest = new byte[20];
        for (int i = 0; i < 10_000; i++) {
            rnd.nextBytes(digest);
            assertFalse(OwnerProofId.acceptable(vanillaHash(digest)));
        }
        // The worst case for a leading-zero shape: a digest that is almost all zeros still prints without them.
        byte[] tiny = new byte[20];
        tiny[19] = 1;
        assertEquals("1", vanillaHash(tiny));
        assertFalse(OwnerProofId.acceptable(vanillaHash(tiny)));
    }
}
