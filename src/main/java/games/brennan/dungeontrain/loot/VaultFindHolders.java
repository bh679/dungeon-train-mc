package games.brennan.dungeontrain.loot;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.relay.WorldFirstsClient;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells the relay who is carrying each number 1 vault find, for the Archive Bot's world firsts board.
 * Every {@link #SWEEP_INTERVAL_TICKS} each real player's inventory and Ender Chest are read; a number 1
 * found there is reported when its carrier is not the one this server last reported for that item, so a
 * steady holder is reported once a session. How it changed hands is {@link VaultFindMoves}' to notice; this
 * finds what that missed. Who may be named is {@link VaultFindReports#allowed}.
 *
 * <p>Cosmetic and no-throw: a failure leaves the board on the holder it had.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VaultFindHolders {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int SWEEP_INTERVAL_TICKS = 200;

    /** Item id → the carrier this server last reported. */
    private static final Map<String, UUID> REPORTED = new ConcurrentHashMap<>();

    private VaultFindHolders() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SWEEP_INTERVAL_TICKS != 0) return;
        try {
            if (!DungeonTrainConfig.isWorldInfoToRelay()) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.isDeadOrDying() || !VaultFindReports.allowed(player)) continue;
                for (VaultFindTag.Find find : carried(player)) {
                    String itemId = find.itemId();
                    if (!isNews(itemId, player.getUUID())) continue;
                    REPORTED.put(itemId, player.getUUID());
                    WorldFirstsClient.reportHolder(player.getUUID(), player.getGameProfile().getName(), itemId);
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find holder sweep failed: {}", t.toString());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        REPORTED.clear();
    }

    /**
     * {@code kind} was just reported for {@code itemId}: with {@code who} now, or, when it left them or is gone,
     * with nobody, so whoever turns up with it next is reported, even the same player.
     */
    static void moved(String itemId, @Nullable UUID who, VaultFindEvent kind) {
        boolean carried = who != null && switch (kind) {
            case HELD, BOUGHT, DRIFT_GIFT, KILLED, GIFT, PICKED -> true;
            default -> false;
        };
        if (carried) REPORTED.put(itemId, who);
        else REPORTED.remove(itemId);
    }

    /** Whether {@code carrier} having {@code itemId} is something the relay has not been told. */
    static boolean isNews(String itemId, UUID carrier) {
        return shouldReport(REPORTED.get(itemId), carrier);
    }

    /** A carrier is reported unless they are the one already reported for that item. */
    static boolean shouldReport(UUID lastReported, UUID carrier) {
        return !carrier.equals(lastReported);
    }

    /** The number 1 finds in {@code player}'s inventory, on their cursor and in their Ender Chest. */
    static Set<VaultFindTag.Find> carried(ServerPlayer player) {
        Set<VaultFindTag.Find> out = new LinkedHashSet<>();
        collect(player.getInventory(), out);
        collect(player.getEnderChestInventory(), out);
        VaultFindTag.of(player.containerMenu.getCarried()).ifPresent(out::add);
        return out;
    }

    private static void collect(Container container, Set<VaultFindTag.Find> out) {
        for (int i = 0; i < container.getContainerSize(); i++) VaultFindTag.of(container.getItem(i)).ifPresent(out::add);
    }
}
