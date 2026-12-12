package games.brennan.dungeontrain.backup;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * Adds an owner proof to a player backup on its way to the relay, when this process can give one.
 *
 * <p>The relay keeps proven backups apart from unproven ones, so nobody uploading under another
 * player's uuid can push that player's real copies out. Only the physical client holds the Mojang
 * session, so a proof is possible only when the backup is this client's own signed-in account (single
 * player, or the host of a LAN world): the same handshake My Builds uses ({@code RelayOwnerProof},
 * relay side {@code owner-proof.js}). Dedicated servers, other players on a LAN world, offline accounts
 * and any failure send the backup unproven, exactly as before.</p>
 *
 * <p>A proof is reused for a little under the relay's 10-minute proven window, so a session of
 * Ender Chest backups costs one Mojang round trip, not one each.</p>
 */
public final class BackupProof {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final long CACHE_MS = 9L * 60L * 1000L;

    private record Cached(SharedCarriageClient.OwnerProof proof, long expiresAt) {}

    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();

    private BackupProof() {}

    /**
     * {@code body} with {@code proof: {name, serverId}} added when this client can prove its uuid to
     * the relay at {@code baseUrl}; otherwise {@code body} unchanged. Blocking (a relay and a Mojang
     * round trip): the spool calls it on its send thread. Never throws.
     */
    public static String withProof(String body, String baseUrl) {
        if (!FMLEnvironment.dist.isClient()) return body;
        return withProof(body, baseUrl, System.currentTimeMillis(),
            (uuid32, base) -> games.brennan.dungeontrain.client.BackupProofClient.prove(uuid32, base));
    }

    /** As {@link #withProof(String, String)} with the proving step injected, for tests. */
    static String withProof(String body, String baseUrl, long nowMs,
                            BiFunction<String, String, SharedCarriageClient.OwnerProof> prove) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return body;
            JsonObject o = root.getAsJsonObject();
            if (o.has("proof") || !o.has("uuid")) return body;
            String uuid32 = o.get("uuid").getAsString().replace("-", "").toLowerCase(java.util.Locale.ROOT);
            String key = baseUrl + "|" + uuid32;
            Cached hit = CACHE.get(key);
            SharedCarriageClient.OwnerProof proof = hit != null && hit.expiresAt() > nowMs ? hit.proof() : null;
            if (proof == null) {
                proof = prove.apply(uuid32, baseUrl);
                if (proof == null) return body;
                CACHE.put(key, new Cached(proof, nowMs + CACHE_MS));
            }
            JsonObject p = new JsonObject();
            p.addProperty("name", proof.name());
            p.addProperty("serverId", proof.serverId());
            o.add("proof", p);
            return o.toString();
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Player backup proof skipped: {}", e.toString());
            return body;
        }
    }

    /** Test hook. */
    static void clearCache() {
        CACHE.clear();
    }
}
