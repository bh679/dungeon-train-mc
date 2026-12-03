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
 *   <li><b>Unproven</b>: everyone who can never prove (dedicated-server players, LAN guests, offline
 *       accounts). A separate box keyed by the bare uuid, so nobody can reach a proven player's items
 *       by claiming their uuid.</li>
 * </ul>
 *
 * <p>Market: Free Play players ({@link RunIntegrity#isOffRecord}) trade in the {@code freeplay}
 * market, everyone else in {@code ranked}.</p>
 */
public final class MarketAccount {

    /** {@code serverId} is null for an unproven account. */
    public record Account(String uuid32, String name, String serverId, String mode) {
        public boolean proven() {
            return serverId != null;
        }

        /** The relay's account key, as it appears in a signed claim. */
        public String key() {
            return (proven() ? "proven:" : "unproven:") + uuid32;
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
        if (!FMLEnvironment.dist.isClient()) return false;
        MinecraftServer server = player.getServer();
        if (server == null || !server.isSingleplayerOwner(player.getGameProfile())) return false;
        return games.brennan.dungeontrain.client.MarketSignedIn.isSignedInAs(player.getUUID());
    }
}
