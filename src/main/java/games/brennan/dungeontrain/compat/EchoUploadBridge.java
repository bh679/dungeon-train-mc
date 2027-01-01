package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.compat.EchoUploadHooks;
import games.brennan.discordpresence.config.DiscordPresenceConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.RequestProof;
import games.brennan.playermob.compat.ReincarnationCaptureGate;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Fills DiscordPresence's {@link EchoUploadHooks} (0.78.0+): the upload DiscordPresence makes for a death
 * gets the dying player's own proof, asked for as it is sent, and the life's active seconds.
 *
 * <p>The proof is the one a run summary about the same player carries ({@link RequestProof#obtainOrVoucher}):
 * this game's signed-in account for its own player, otherwise the voucher that player's game handed
 * this server. It is looked up by the upload's own player, never by who hosts. Never stored or logged.</p>
 */
public final class EchoUploadBridge {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TICKS_PER_SECOND = 20;

    private EchoUploadBridge() {}

    /** Throws a {@link LinkageError} on a DiscordPresence older than 0.78.0; the caller catches it. */
    static void install() {
        EchoUploadHooks.installProofSource(player ->
            proofFor(player, DungeonTrain.relayBaseUrl(), DiscordPresenceConfig.getRelayBaseUrl()));
    }

    /**
     * The proof for {@code player}'s upload to {@code uploadBase}, or a future of null. A proof is for
     * one relay: none is given when the upload goes anywhere but {@code proofBase}, the relay this
     * build proves to.
     */
    public static CompletableFuture<EchoUploadHooks.Proof> proofFor(UUID player, String proofBase, String uploadBase) {
        if (player == null || proofBase == null || proofBase.isBlank() || !proofBase.equals(uploadBase)) {
            return CompletableFuture.completedFuture(null);
        }
        return RequestProof.obtainOrVoucher(player, proofBase)
            .thenApply(p -> p == null ? null : new EchoUploadHooks.Proof(p.name(), p.serverId()));
    }

    /**
     * Tell DiscordPresence how long the life that just ended ran: the same active time the run summary
     * reports. Call from the death handler, after PlayerMob wrote this death's record. Does nothing when
     * no record was written for this death, or on a DiscordPresence or PlayerMob too old to ask.
     */
    public static void noteDeath(ServerPlayer player, long trainTimeTicks) {
        try {
            String key = deathKey(player);
            if (key == null) return;
            EchoUploadHooks.noteLifeLength(key, player.getUUID(), runSec(trainTimeTicks));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("[DungeonTrain] Life length not passed on: {}", e.getClass().getSimpleName());
        }
    }

    /** Whole active seconds, as {@code RunSummaryReporter} sends them. */
    static long runSec(long trainTimeTicks) {
        return Math.max(0L, trainTimeTicks / TICKS_PER_SECOND);
    }

    /** PlayerMob's key for the record this death just wrote, or null when it wrote none. */
    private static String deathKey(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || !ReincarnationCaptureGate.shouldCapture(player)) return null;
        List<GlobalLifeStore.DeathRecord> records = GlobalLifeStore.get(server).recordsForPlayer(player.getUUID());
        return records.isEmpty() ? null : Long.toString(records.get(records.size() - 1).id());
    }
}
