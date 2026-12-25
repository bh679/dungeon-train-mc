package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.relay.RelayOwnerProof;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.OwnerProof;
import org.slf4j.Logger;

import java.net.http.HttpRequest;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Adds the player's owner proof ({@link RelayOwnerProof}) to a relay request as it is sent, when this
 * process can give one. Every other case (a dedicated server, another player on a LAN world, an offline
 * account, no network consent, a failed or slow proof) sends the request without one.
 *
 * <p>A proof goes in a POST's body or a GET's headers, never in a URL, and is never stored or logged:
 * callers decorate a copy at send time and keep the original.</p>
 */
public final class RequestProof {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String NAME_HEADER = "X-DT-Proof-Name";
    static final String SERVER_ID_HEADER = "X-DT-Proof-Server-Id";
    /** The relay's reason code for a request it wants a proof with. */
    static final String PROOF_REQUIRED = "proof_required";
    /** How long a request waits for its proof before going without. */
    static final long WAIT_MS = 5_000L;

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern SERVER_ID = Pattern.compile("[A-Za-z0-9._-]{1,512}");

    /** Where proofs come from. Injectable so the senders are testable without a signed-in client. */
    interface Source {
        CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl);

        void refused(String baseUrl, UUID uuid, String serverId);
    }

    private static final Source ACCOUNT = new Source() {
        @Override
        public CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl) {
            return RelayOwnerProof.obtainForAccount(uuid, baseUrl);
        }

        @Override
        public void refused(String baseUrl, UUID uuid, String serverId) {
            RelayOwnerProof.forgetRefused(baseUrl, uuid, serverId);
        }
    };

    private static volatile Source source = ACCOUNT;

    private RequestProof() {}

    /**
     * A proof for {@code uuid} at {@code baseUrl}, or null when there is none within {@link #WAIT_MS}.
     * Non-blocking; never throws or completes exceptionally.
     */
    public static CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl) {
        return obtain(uuid, baseUrl, WAIT_MS);
    }

    static CompletableFuture<OwnerProof> obtain(UUID uuid, String baseUrl, long waitMs) {
        if (uuid == null || baseUrl == null) return CompletableFuture.completedFuture(null);
        try {
            CompletableFuture<OwnerProof> proof = source.obtain(uuid, baseUrl);
            if (proof == null) return CompletableFuture.completedFuture(null);
            // The limit is on this caller's own future: the shared one goes on for whoever asks next.
            return proof.handle((p, t) -> t == null && usable(p) ? p : null)
                .completeOnTimeout(null, waitMs, TimeUnit.MILLISECONDS);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Request proof skipped: {}", t.toString());
            return CompletableFuture.completedFuture(null);
        }
    }

    /** The relay did not take {@code proof}: the next request proves again. Null does nothing. */
    /**
     * As {@link #obtain}, falling back to the server voucher {@code uuid}'s own game handed this server
     * ({@link PlayerVouchers}) when this process cannot prove them itself: a guest on a LAN world, anyone
     * on a dedicated server. Only for the routes the relay takes a voucher on ({@link RelayOutbox#VOUCHER_PATHS}
     * and the hack outcomes).
     */
    public static CompletableFuture<OwnerProof> obtainOrVoucher(UUID uuid, String baseUrl) {
        return obtain(uuid, baseUrl).thenApply(own -> own != null ? own : voucher(uuid, baseUrl));
    }

    private static OwnerProof voucher(UUID uuid, String baseUrl) {
        OwnerProof held = PlayerVouchers.proof(uuid, baseUrl, System.currentTimeMillis());
        return usable(held) ? held : null;
    }

    static void refused(UUID uuid, String baseUrl, OwnerProof proof) {
        if (uuid == null || proof == null) return;
        // A voucher is not this process's to renew: the player's game sends a fresh one by itself.
        if (PlayerVouchers.isVoucher(proof.serverId())) return;
        source.refused(baseUrl, uuid, proof.serverId());
    }

    /** A copy of the JSON object {@code body} with {@code proof: {name, serverId}}; {@code body} itself without one. */
    static String addTo(String body, OwnerProof proof) {
        if (proof == null) return body;
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject() || root.getAsJsonObject().has("proof")) return body;
            JsonObject p = new JsonObject();
            p.addProperty("name", proof.name());
            p.addProperty("serverId", proof.serverId());
            root.getAsJsonObject().add("proof", p);
            return root.toString();
        } catch (RuntimeException e) {
            return body;
        }
    }

    /** {@code request} with the proof headers; unchanged without a proof. */
    public static HttpRequest.Builder addTo(HttpRequest.Builder request, OwnerProof proof) {
        if (proof == null) return request;
        return request.header(NAME_HEADER, proof.name()).header(SERVER_ID_HEADER, proof.serverId());
    }

    /** The player a relay body is about (its {@code uuid}, dashed or not), or null. */
    static UUID uuidOf(String body) {
        try {
            String s = JsonParser.parseString(body).getAsJsonObject().get("uuid").getAsString().replace("-", "");
            if (s.length() != 32) return null;
            return new UUID(Long.parseUnsignedLong(s.substring(0, 16), 16), Long.parseUnsignedLong(s.substring(16), 16));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Whether the relay's answer to a claim is "not without a proof". Never throws. */
    static boolean wantsProof(String answer) {
        try {
            JsonElement root = JsonParser.parseString(answer);
            return root.isJsonObject() && SignedRelayDoc.hasString(root.getAsJsonObject(), "reason", PROOF_REQUIRED);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Only a well-formed proof is sent: anything else could not be a header value, nor be accepted. */
    private static boolean usable(OwnerProof p) {
        return p != null && p.name() != null && p.serverId() != null
            && NAME.matcher(p.name()).matches() && SERVER_ID.matcher(p.serverId()).matches();
    }

    /** Test seam: take proofs from {@code s}; null goes back to the signed-in account. */
    static void useSource(Source s) {
        source = s == null ? ACCOUNT : s;
    }
}
