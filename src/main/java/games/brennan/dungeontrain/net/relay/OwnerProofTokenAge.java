package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.util.StrictBase64;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * How old the client's Minecraft access token is, for the log line when Mojang refuses a join: it tells
 * an expired token (issued ~24 h before) from one a launcher cut short. Reads only the JWT's public
 * {@code iat}/{@code exp} claims. Never returns or logs any part of the token itself.
 */
public final class OwnerProofTokenAge {

    private OwnerProofTokenAge() {}

    /** e.g. "token issued 24.1h ago, expired 6m ago"; "token is not a JWT" when it can't be read. */
    public static String describe(String token, long nowMs) {
        JsonObject claims = claims(token);
        if (claims == null) return "token is not a JWT";
        long iat = seconds(claims, "iat");
        long exp = seconds(claims, "exp");
        long nowS = nowMs / 1000L;
        StringBuilder sb = new StringBuilder("token");
        if (iat > 0) sb.append(" issued ").append(span(nowS - iat)).append(" ago");
        if (exp > 0) {
            if (iat > 0) sb.append(',');
            sb.append(exp > nowS ? " expires in " + span(exp - nowS) : " expired " + span(nowS - exp) + " ago");
        }
        if (iat <= 0 && exp <= 0) sb.append(" has no iat/exp");
        return sb.toString();
    }

    static JsonObject claims(String token) {
        if (token == null) return null;
        String[] parts = token.split("\\.");
        if (parts.length != 3 || parts[1].isEmpty()) return null;
        try {
            byte[] raw = StrictBase64.decode(standardBase64(parts[1]));
            JsonElement e = JsonParser.parseString(new String(raw, StandardCharsets.UTF_8));
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A JWT segment is unpadded URL-safe Base64; StrictBase64 takes only the padded standard form. */
    static String standardBase64(String urlSafe) {
        StringBuilder sb = new StringBuilder(urlSafe.replace('-', '+').replace('_', '/'));
        while (sb.length() % 4 != 0) sb.append('=');
        return sb.toString();
    }

    private static long seconds(JsonObject o, String key) {
        try {
            return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    /** Seconds as "45s", "12m" or "24.1h". */
    static String span(long s) {
        long a = Math.abs(s);
        if (a < 60) return a + "s";
        if (a < 3600) return (a / 60) + "m";
        return String.format(Locale.ROOT, "%.1fh", a / 3600.0);
    }
}
