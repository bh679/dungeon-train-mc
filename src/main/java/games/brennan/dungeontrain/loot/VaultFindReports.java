package games.brennan.dungeontrain.loot;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.UploadConsent;
import games.brennan.dungeontrain.loot.VaultFindReportQueue.Report;
import games.brennan.dungeontrain.net.relay.WorldFirstsClient;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tells the relay what happened to number 1 vault finds, for the Archive Bot's item histories: what
 * {@link VaultFindMoves} and {@link VaultFindFates} notice is saved with the world
 * ({@link VaultFindReportQueue}) and sent until the relay answers. The relay works out which reports make
 * a line, so one too many does no harm.
 *
 * <p>Cosmetic and no-throw: a failure leaves the board on the holder it had.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VaultFindReports {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SEND_INTERVAL_TICKS = 20;
    /** Wait before a report the relay did not take is sent again. */
    static final long RETRY_MS = 60_000L;

    /** Reports being sent, and when each one waiting was last tried. */
    private static final Set<UUID> IN_FLIGHT = new HashSet<>();
    private static final Map<UUID, Long> TRIED = new HashMap<>();

    private VaultFindReports() {}

    /** Whether an HTTP answer settles a report. An older relay's 404 does not: it may be updated yet. */
    static boolean settles(int status) {
        if (status / 100 == 2) return true;
        return status / 100 == 4 && status != 404 && status != 408 && status != 429;
    }

    static boolean due(long now, @Nullable Long triedAt) {
        return triedAt == null || now - triedAt >= RETRY_MS;
    }

    /**
     * Whether what {@code player} does with a number 1 may be told: their run is on record, they allow it,
     * and they are not on a tribute room visit, where they hold copies of what they died with.
     */
    static boolean allowed(ServerPlayer player) {
        return allowedInRoom(player) && !TributeRoomVisitSessions.isVisiting(player.getUUID());
    }

    /** {@link #allowed} during a tribute room visit, for what the visit leaves in the room. */
    static boolean allowedInRoom(ServerPlayer player) {
        return !(player instanceof FakePlayer) && UploadConsent.telemetry(player) && !RunIntegrity.isOffRecord(player);
    }

    /** {@code kind} happened to {@code stack}, by or to {@code player}. Nothing for anything but a number 1. */
    static void add(ServerPlayer player, ItemStack stack, VaultFindEvent kind) {
        if (allowed(player)) add(player.getServer(), VaultFindTag.of(stack).orElse(null), kind, player.getUUID(), player.getGameProfile().getName());
    }

    /** {@code who} is null when nobody is known to have done it; the relay then names the last holder. */
    static void add(@Nullable MinecraftServer server, @Nullable VaultFindTag.Find find, VaultFindEvent kind,
                    @Nullable UUID who, String name) {
        try {
            if (server == null || find == null || RunIntegrity.isOffRecordWorld()) return;
            if (!DungeonTrainConfig.isWorldInfoToRelay() || !UploadConsent.machine(server)) return;
            VaultFindHolders.moved(find.itemId(), who, kind);
            VaultFindReportQueue.get(server).add(new Report(UUID.randomUUID(), find.itemId(), find.claim(), kind, who, name,
                System.currentTimeMillis()));
            LOGGER.info("[DungeonTrain] vault find {} #1 {} by {}", find.itemId(), kind.wire(), who == null ? "its last holder" : name);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find report failed: {}", t.toString());
        }
    }

    // ---------------- telling the relay ----------------

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SEND_INTERVAL_TICKS != 0) return;
        try {
            if (!DungeonTrainConfig.isWorldInfoToRelay() || !UploadConsent.machine(server)) return;
            long now = System.currentTimeMillis();
            for (Report report : VaultFindReportQueue.get(server).waiting()) {
                if (!due(now, TRIED.get(report.id())) || !IN_FLIGHT.add(report.id())) continue;
                TRIED.put(report.id(), now);
                WorldFirstsClient.reportEvent(report, now, status -> server.execute(() -> onAnswer(server, report.id(), status)));
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find report send failed: {}", t.toString());
        }
    }

    private static void onAnswer(MinecraftServer server, UUID id, int status) {
        IN_FLIGHT.remove(id);
        if (!settles(status)) return;
        TRIED.remove(id);
        VaultFindReportQueue.get(server).remove(id);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        IN_FLIGHT.clear();
        TRIED.clear();
    }
}
