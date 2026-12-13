package games.brennan.dungeontrain.net.relay;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The token-age log line reads the JWT's public times and never the token. */
class OwnerProofTokenAgeTest {

    private static final long NOW_S = 2_000_000_000L;

    private static String jwt(String claims) {
        Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
        return b.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) + "."
            + b.encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".c2lnbmF0dXJl";
    }

    @Test
    void anExpiredTokenSaysHowLongAgo() {
        long iat = NOW_S - (24 * 3600 + 6 * 60);
        String t = jwt("{\"iat\":" + iat + ",\"exp\":" + (iat + 86400) + ",\"xuid\":\"secret-ish\"}");
        String d = OwnerProofTokenAge.describe(t, NOW_S * 1000L);
        assertEquals("token issued 24.1h ago, expired 6m ago", d);
        assertFalse(d.contains("secret-ish"));
    }

    @Test
    void aLiveTokenSaysHowLongIsLeft() {
        String t = jwt("{\"iat\":" + (NOW_S - 90) + ",\"exp\":" + (NOW_S + 7200) + "}");
        assertEquals("token issued 1m ago, expires in 2.0h", OwnerProofTokenAge.describe(t, NOW_S * 1000L));
    }

    @Test
    void unreadableTokensSaySo() {
        assertEquals("token is not a JWT", OwnerProofTokenAge.describe(null, 0));
        assertEquals("token is not a JWT", OwnerProofTokenAge.describe("opaque-token", 0));
        assertEquals("token is not a JWT", OwnerProofTokenAge.describe("a.!!!.c", 0));
        assertEquals("token is not a JWT", OwnerProofTokenAge.describe("a." + Base64.getUrlEncoder().encodeToString("[1]".getBytes()) + ".c", 0));
        assertEquals("token has no iat/exp", OwnerProofTokenAge.describe(jwt("{\"sub\":\"x\"}"), 0));
    }
}
