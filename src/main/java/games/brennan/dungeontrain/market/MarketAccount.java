package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.builder.relay.RelayOwnerProof;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Which market account a player trades as, and in which market.
 *
 * <ul>
 *   <li><b>Proven</b>: the signed-in host of a singleplayer (or LAN-hosting) world. Mojang can vouch
 *       for them, so they MUST prove it every time; if the proof fails the market is unavailable
 *       rather than quietly switching them to their unproven twin.</li>
 *   <li><b>Unproven</b>: everyone who can never prove (dedicated-server players, LAN guests,
 *       offline-mode uuids, even under a launcher that reports a Microsoft sign-in). A separate box
 *       keyed by the bare uuid, so nobody can reach a proven player's items by claiming their uuid.</li>
 * </ul>
 *
 * <p>Market: Free Play players ({@link RunIntegrity#isOffRecord}) trade in the {@code freeplay}
 * market, everyone else in {@code ranked}.</p>
 */
public final class MarketAccount {

    /** {@code serverId} is null for an unproven account. */
    public record Account(String uuid32, String name, String serverId, String mode) {
        /** This account in the {@code freeplay} market: for a request made there before its world was Ranked again. */
        Account freePlay() {
            return new Account(uuid32, name, serverId, "freeplay");
        }

        public boolean proven() {
            return serverId != null;
        }

        /** The relay's account key, as it appears in a signed claim. */
        public String key() {
            return keyOf(uuid32, proven());
        }

        /**
         * {@code uuid, name, mode[, serverId | secret]}: the identity part of every request body. An
         * unproven account sends the secret its player's client gave this server ({@link MarketKeys}),
         * when there is one.
         */
        public JsonObject body() {
            JsonObject o = new JsonObject();
            o.addProperty("uuid", uuid32);
            o.addProperty("name", name);
            o.addProperty("mode", mode);
            if (serverId != null) o.addProperty("serverId", serverId);
            else MarketKeys.get(uuid32).ifPresent(k -> o.addProperty("secret", k));
            return o;
        }
    }

    private MarketAccount() {}

    /** A uuid's account key, signed in ({@code proven}) or not. Pure. */
    static String keyOf(String uuid32, boolean proven) {
        return (proven ? "proven:" : "unproven:") + uuid32;
    }

    /**
     * The key of the account {@link #resolve} gives this player, known at once: the proof itself may still
     * have to be fetched, but whether one is needed is not in doubt. Server thread.
     */
    static String keyFor(ServerPlayer player) {
        return keyOf(player.getUUID().toString().replace("-", ""), mustProve(player));
    }

    /** Resolve on the server thread; completes off it. Empty = market unavailable right now. */
    public static CompletableFuture<Optional<Account>> resolve(ServerPlayer player, String baseUrl) {
        UUID uuid = player.getUUID();
        String uuid32 = uuid.toString().replace("-", "");
        String name = player.getGameProfile().getName();
        String mode = RunIntegrity.isOffRecord(player) ? "freeplay" : "ranked";
        if (!mustProve(player)) {
            return CompletableFuture.completedFuture(Optional.of(new Account(uuid32, name, null, mode)));
        }
        return RelayOwnerProof.obtain(player, baseUrl).thenApply(proof -> proof == null
            ? Optional.<Account>empty()
            : Optional.of(new Account(uuid32, proof.name(), proof.serverId(), mode)));
    }

    /** The signed-in host on their own client: Mojang can vouch, so a proof is required. */
    static boolean mustProve(ServerPlayer player) {
        UUID uuid = player.getUUID();
        if (isOfflineUuid(uuid) || !FMLEnvironment.dist.isClient()) return false;
        MinecraftServer server = player.getServer();
        if (server == null || !server.isSingleplayerOwner(player.getGameProfile())) return false;
        return mustProve(true, true,
            games.brennan.dungeontrain.client.MarketSignedIn.isSignedInAs(uuid), uuid);
    }

    /**
     * The decision itself, split from the live lookups so it can be tested. An offline-mode uuid never
     * proves: Mojang can't vouch for it, even when a third-party launcher reports a Microsoft sign-in.
     */
    static boolean mustProve(boolean physicalClient, boolean singleplayerOwner, boolean signedInMsa, UUID uuid) {
        if (isOfflineUuid(uuid)) return false;
        return physicalClient && singleplayerOwner && signedInMsa;
    }

    /**
     * The refusal for a {@link #resolve} that came back empty. Only a player who must prove can get
     * none, and {@link #mustProve} already confirmed their client is signed in as them, so it is never
     * "sign in": either the account couldn't be confirmed ({@code accountUnconfirmed}: Mojang refused or
     * failed the join, or {@code OwnerProofCooldown} is holding attempts back) or the relay didn't answer
     * the challenge, which is a real outage.
     */
    static String missingAccountError(boolean mustProve, boolean accountUnconfirmed) {
        if (!mustProve) return "not_signed_in";
        return accountUnconfirmed ? "not_proven" : "unreachable";
    }

    /** {@link #missingAccountError(boolean, boolean)} with this client's own proof state. */
    static String missingAccountError(boolean mustProve) {
        return missingAccountError(mustProve,
            games.brennan.dungeontrain.net.relay.OwnerProofCooldown.shared().accountUnconfirmed());
    }

    /**
     * Version 3 (name-based) uuids are what offline mode gives a player. Mojang accounts are always
     * version 4, so this never moves a provable account to the unproven box.
     */
    static boolean isOfflineUuid(UUID uuid) {
        return uuid != null && uuid.version() == 3;
    }
}
