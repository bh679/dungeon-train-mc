package games.brennan.dungeontrain.builder.relay;

import games.brennan.dungeontrain.editor.EditorAuthority;
import games.brennan.dungeontrain.net.relay.RelayTarget;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A build's recorded versions, for whoever is asking: the version arrows in the editor's preview and
 * the reload that swaps a local copy for one of them both read the relay's history through here.
 *
 * <p>Two ways in. A machine holding the admin URL (a dev build of the operator's) reads anybody's
 * build, as it always has. Everybody else reads their OWN builds, authorised by the build's owner
 * secret: this world's saved one, else recovered from the relay with an owner proof
 * ({@link BuilderRelayUpload#secretFor}). A build the player cannot show a secret for has no history
 * to them, which the callers already draw as "no versions".</p>
 */
public final class BuilderRelayHistory {

    /** Which relay route answers a history ask. */
    enum Route { ADMIN, OWNER, NONE }

    /** Secrets already looked up, so paging a build's versions costs one lookup, not one per press. */
    private static final Map<String, String> SECRETS = new ConcurrentHashMap<>();
    private static final int MAX_SECRETS = 256;

    /** Builds a player could show no secret for, and until when not to ask again: other people's builds. */
    private static final Map<String, Long> MISSES = new ConcurrentHashMap<>();
    static final long MISS_MS = 5L * 60L * 1000L;

    private BuilderRelayHistory() {}

    /**
     * The rule: the admin route where this machine has one; else the owner route on this build's own
     * relay; and nothing for the other pool, whose secrets this world does not hold.
     */
    static Route routeOf(boolean hasAdmin, boolean live) {
        if (hasAdmin) return Route.ADMIN;
        return live ? Route.NONE : Route.OWNER;
    }

    /** Every seq the history of {@code relayId} holds, oldest first; null or empty when there is none to show. */
    public static CompletableFuture<List<Integer>> index(ServerPlayer player, ServerLevel level, int relayId,
                                                         boolean live) {
        return switch (route(player, live)) {
            case ADMIN -> SharedCarriageClient.historyIndex(relayId, live);
            case OWNER -> secret(player, level, relayId).thenCompose(secret -> secret.isEmpty()
                ? CompletableFuture.completedFuture((List<Integer>) null)
                : SharedCarriageClient.ownerHistoryIndex(relayId, secret));
            case NONE -> CompletableFuture.completedFuture(null);
        };
    }

    /** The build as it stood at {@code seq}, or null when it cannot be had. */
    public static CompletableFuture<SharedCarriageClient.HistoryFrame> frame(ServerPlayer player, ServerLevel level,
                                                                            int relayId, int seq, boolean live) {
        return switch (route(player, live)) {
            case ADMIN -> SharedCarriageClient.historyFrame(relayId, seq, live);
            case OWNER -> secret(player, level, relayId).thenCompose(secret -> secret.isEmpty()
                ? CompletableFuture.completedFuture((SharedCarriageClient.HistoryFrame) null)
                : SharedCarriageClient.ownerHistoryFrame(relayId, seq, secret));
            case NONE -> CompletableFuture.completedFuture(null);
        };
    }

    /** The admin URL is the install's, so only its host or an operator reads through it. */
    private static Route route(ServerPlayer player, boolean live) {
        return routeOf(!RelayTarget.adminSearchBase().isEmpty() && EditorAuthority.canManage(player), live);
    }

    /** The owner secret of {@code relayId} for this player, or "" when they cannot show one. */
    private static CompletableFuture<String> secret(ServerPlayer player, ServerLevel level, int relayId) {
        String key = player.getUUID() + "|" + relayId;
        String known = SECRETS.get(key);
        if (known != null) return CompletableFuture.completedFuture(known);
        Long missedUntil = MISSES.get(key);
        if (missedUntil != null && System.currentTimeMillis() < missedUntil) {
            return CompletableFuture.completedFuture("");
        }
        return BuilderRelayUpload.secretFor(player, level, relayId).thenApply(lookup -> {
            String secret = lookup == null || lookup.secret() == null ? "" : lookup.secret();
            // A found secret is kept; "not yours" only for a while, because a proof can arrive later.
            if (secret.isEmpty()) {
                if (MISSES.size() >= MAX_SECRETS) MISSES.clear();
                MISSES.put(key, System.currentTimeMillis() + MISS_MS);
            } else {
                if (SECRETS.size() >= MAX_SECRETS) SECRETS.clear();
                SECRETS.put(key, secret);
                MISSES.remove(key);
            }
            return secret;
        }).exceptionally(t -> "");
    }
}
