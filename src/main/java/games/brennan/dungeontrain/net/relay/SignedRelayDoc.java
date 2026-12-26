package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.DungeonTrain;

import java.security.PublicKey;
import java.util.Optional;

/**
 * Reads a relay answer of the form {@code {signed, sig}} into the document it signs.
 *
 * <p>{@code signed} is {@code {v:1, kind, uuid, exp, doc}} as a string, signed with the relay's restore
 * key ({@link RestoreSignature}; relay side {@code restore-signing.js signDoc}). The document is read
 * out of {@code signed} itself, never from fields beside it, and only when the signature checks, the
 * kind is the one asked for (so one kind can't be replayed as another), it is addressed to this player
 * and not expired. A dev build may also accept a test key, {@code -Ddungeontrain.relay.testKey=<base64
 * X.509>}, for a local relay; release jars ignore it.</p>
 */
public final class SignedRelayDoc {

    static final String TEST_KEY_PROPERTY = "dungeontrain.relay.testKey";

    private SignedRelayDoc() {}

    /** The signed {@code doc} in {@code reply}, checked against the relay's key (and a dev test key). */
    public static Optional<JsonObject> read(JsonObject reply, String kind, String uuid32, long nowMs) {
        Optional<JsonObject> real = read(reply, kind, uuid32, nowMs, RestoreSignature.relayKey());
        if (real.isPresent() || !DungeonTrain.isDevBuild()) return real;
        String test = System.getProperty(TEST_KEY_PROPERTY);
        if (test == null || test.isBlank()) return real;
        return read(reply, kind, uuid32, nowMs, RestoreSignature.decode(test.trim()));
    }

    /** {@link #read(JsonObject, String, String, long)}, or with {@code key} when one is given (tests). */
    public static Optional<JsonObject> readWith(JsonObject reply, String kind, String uuid32, long nowMs, PublicKey key) {
        return key == null ? read(reply, kind, uuid32, nowMs) : read(reply, kind, uuid32, nowMs, key);
    }

    /** As {@link #read(JsonObject, String, String, long)} with an explicit key. Never throws. */
    static Optional<JsonObject> read(JsonObject reply, String kind, String uuid32, long nowMs, PublicKey key) {
        try {
            if (reply == null || key == null || kind == null || uuid32 == null) return Optional.empty();
            JsonElement s = reply.get("signed");
            JsonElement sig = reply.get("sig");
            if (s == null || sig == null || !s.isJsonPrimitive() || !sig.isJsonPrimitive()) return Optional.empty();
            String signed = s.getAsString();
            if (!RestoreSignature.verify(key, signed, sig.getAsString())) return Optional.empty();
            JsonElement root = JsonParser.parseString(signed);
            if (!root.isJsonObject()) return Optional.empty();
            JsonObject o = root.getAsJsonObject();
            if (o.get("v").getAsInt() != 1) return Optional.empty();
            if (!kind.equals(o.get("kind").getAsString())) return Optional.empty();
            if (!uuid32.equals(o.get("uuid").getAsString())) return Optional.empty();
            if (o.get("exp").getAsLong() < nowMs) return Optional.empty();
            JsonElement doc = o.get("doc");
            return doc != null && doc.isJsonObject() ? Optional.of(doc.getAsJsonObject()) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Whether {@code doc} has a string {@code field} equal to {@code expected}. */
    static boolean hasString(JsonObject doc, String field, String expected) {
        JsonElement e = doc.get(field);
        return expected != null && e != null && e.isJsonPrimitive() && expected.equals(e.getAsString());
    }
}
