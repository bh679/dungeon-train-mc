package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.RestoreSignature;

import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads a relay claim answer, {@code {signed, sig}}, into the lots it hands this world.
 *
 * <p>Items only enter a world from a document the relay signed with its restore key (the same key and
 * check as inventory restores, {@link RestoreSignature}), addressed to this player, this account and
 * this world, and not expired. Everything is read out of {@code signed} itself, never from fields
 * beside it, so nothing unsigned is trusted. A dev build may name a test key with
 * {@code -Ddungeontrain.market.testKey=<base64 X.509>} for a local relay; release jars ignore it.</p>
 */
public final class MarketClaims {

    public static final String KIND = "market-claim";

    /** One lot handed to this world. */
    /** {@code offer}: "won" / "paid" when the lot changed hands through an accepted offer, else null. */
    public record Lot(String id, String token, String blob, @javax.annotation.Nullable String offer) {}

    private MarketClaims() {}

    /**
     * The lots in a claim answer, or empty when it isn't a valid signed claim for
     * {@code accountKey}/{@code worldId} at {@code nowMs}.
     */
    public static Optional<List<Lot>> read(JsonObject reply, String uuid32, String accountKey, String worldId, long nowMs) {
        if (reply == null || !reply.has("signed") || !reply.has("sig")) return Optional.empty();
        if (reply.get("signed").isJsonNull() || reply.get("sig").isJsonNull()) return Optional.empty();
        String signed = reply.get("signed").getAsString();
        String sig = reply.get("sig").getAsString();
        if (!verify(signed, sig)) return Optional.empty();
        return parse(signed, uuid32, accountKey, worldId, nowMs);
    }

    /** The signed document's lots, after the signature is checked. Package-private for tests. */
    static Optional<List<Lot>> parse(String signed, String uuid32, String accountKey, String worldId, long nowMs) {
        try {
            JsonObject o = MarketClient.parse(signed);
            if (o == null || o.get("v").getAsInt() != 1) return Optional.empty();
            if (!KIND.equals(o.get("kind").getAsString())) return Optional.empty();
            if (!uuid32.equals(o.get("uuid").getAsString())) return Optional.empty();
            if (o.get("exp").getAsLong() < nowMs) return Optional.empty();
            JsonObject doc = o.getAsJsonObject("doc");
            if (!accountKey.equals(doc.get("account").getAsString())) return Optional.empty();
            if (!worldId.equals(doc.get("world").getAsString())) return Optional.empty();
            JsonArray lots = doc.getAsJsonArray("lots");
            List<Lot> out = new ArrayList<>();
            for (JsonElement e : lots) {
                JsonObject l = e.getAsJsonObject();
                String offer = l.has("offer") && l.get("offer").isJsonPrimitive() ? l.get("offer").getAsString() : null;
                out.add(new Lot(l.get("id").getAsString(), l.get("token").getAsString(), l.get("blob").getAsString(), offer));
            }
            return Optional.of(List.copyOf(out));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static boolean verify(String signed, String sig) {
        if (RestoreSignature.verify(RestoreSignature.relayKey(), signed, sig)) return true;
        if (!DungeonTrain.isDevBuild()) return false;
        String test = System.getProperty("dungeontrain.market.testKey");
        if (test == null || test.isBlank()) return false;
        PublicKey key = RestoreSignature.decode(test.trim());
        return RestoreSignature.verify(key, signed, sig);
    }
}
