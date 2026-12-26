package games.brennan.dungeontrain.loot;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.relay.WorldFirstsClient;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells the relay who is carrying each number 1 vault find, for the Archive Bot's world firsts board.
 * Every {@link #SWEEP_INTERVAL_TICKS} each real player's inventory and Ender Chest are read; a number 1
 * found there is reported when its carrier is not the one this server last reported for that item, so a
 * steady holder is reported once a session and a hand-over at once. Free Play and Test mode never report.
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
                if (player instanceof FakePlayer || RunIntegrity.isOffRecord(player)) continue;
                for (String itemId : numberOnes(player)) {
                    if (!shouldReport(REPORTED.get(itemId), player.getUUID())) continue;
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

    /** The number 1 of {@code itemId} is gone: whoever turns up with it next is reported, even the same player. */
    static void forget(String itemId) {
        REPORTED.remove(itemId);
    }

    /** A carrier is reported unless they are the one already reported for that item. */
    static boolean shouldReport(UUID lastReported, UUID carrier) {
        return !carrier.equals(lastReported);
    }

    /** The ids of the number 1 finds in {@code player}'s inventory and Ender Chest. */
    private static Set<String> numberOnes(ServerPlayer player) {
        Set<String> out = new LinkedHashSet<>();
        collect(player.getInventory(), out);
        collect(player.getEnderChestInventory(), out);
        return out;
    }

    private static void collect(Container container, Set<String> out) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (isNumberOne(stack)) out.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }
    }

    static boolean isNumberOne(ItemStack stack) {
        if (stack.isEmpty()) return false;
        java.util.OptionalInt serial = VaultFinds.serialOf(stack);
        return serial.isPresent() && serial.getAsInt() == 1;
    }
}
