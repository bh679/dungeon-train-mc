package games.brennan.dungeontrain.trader.broker;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Game-bus behaviour around brokers: name tags are refused (they keep their own name), and the news cue,
 * where a trader holds up, in their crossed arms, the item waiting for a player at the market (the oldest
 * thing in their Collect box, else an item from the newest offer on their listings) while that player is
 * within {@link #CUE_RADIUS} blocks. Quiet, and seen by everyone nearby; a trader near two such players
 * holds up the nearer one's. Nothing the market is still checking is ever held up.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BrokerEvents {

    /** Blocks from a broker at which a player with news is called over. */
    public static final double CUE_RADIUS = 16.0;
    /** Ticks between news checks. */
    private static final int CUE_INTERVAL = 20;

    /** Traders currently holding up someone's item, so they can be let go when that stops. */
    private static final Map<BrokerEntity, Boolean> HOLDING = new WeakHashMap<>();
    private static final Logger LOGGER = LogUtils.getLogger();

    private BrokerEvents() {}

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof BrokerEntity && event.getItemStack().is(Items.NAME_TAG)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % CUE_INTERVAL != 0) return;
        holdWaitingItems(event.getServer().getPlayerList().getPlayers());
    }

    /**
     * A trader removed for good: killed, discarded with their carriage, or left their carriage too long
     * ({@link BrokerEntity#isLeaving}). Every seller whose visit they hold has their undecided offers sent
     * back ({@code MarketService.traderGone}). Unloading isn't removal. Nor is the contents sweep, which
     * discards the mobs of a carriage nobody is near and puts them back, same id, when someone is: that is
     * told to the market as a sweep ({@code MarketEvents.brokerSwept}), and only a sweep the trader can't come
     * back from ends their visits.
     */
    @SubscribeEvent
    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof BrokerEntity broker) || !(event.getLevel() instanceof ServerLevel level)) return;
        Entity.RemovalReason reason = broker.getRemovalReason();
        if (reason == null || !reason.shouldDestroy()) return;
        if (reason == Entity.RemovalReason.DISCARDED && !broker.isLeaving()) {
            UUID carriage = carriageOf(broker);
            boolean swept = carriage == null || sweptInto(level, carriage, broker.getUUID());
            if (swept) {
                LOGGER.info("[DungeonTrain] Riding Trader {} swept (carriage {})", broker.getUUID(), carriage);
                games.brennan.dungeontrain.market.MarketEvents.brokerSwept(broker.getUUID(),
                    level.dimension().location().toString(), carriage);
                return;
            }
        }
        LOGGER.info("[DungeonTrain] Riding Trader {} gone ({}{})", broker.getUUID(), reason, broker.isLeaving() ? ", left carriage" : "");
        games.brennan.dungeontrain.market.MarketService.traderGone(level.getServer(), broker.getUUID());
    }

    /** The carriage carrying the trader now, else the one last seen carrying them, else null. */
    @Nullable
    private static UUID carriageOf(BrokerEntity broker) {
        dev.ryanhcode.sable.sublevel.SubLevel now = games.brennan.dungeontrain.ship.sable.SableEntityCarry.carrier(broker);
        if (now != null) return now.getUniqueId();
        return broker.lastCarrierId();
    }

    /** Whether the contents sweep just saved {@code trader} into that carriage's snapshot. */
    private static boolean sweptInto(ServerLevel level, UUID carriage, UUID trader) {
        games.brennan.dungeontrain.train.ContentsEntitySnapshot snapshot =
            games.brennan.dungeontrain.train.ContentsSnapshotStore.read(level, carriage);
        if (snapshot == null) return false;
        for (net.minecraft.nbt.CompoundTag e : snapshot.entities()) {
            if (e.hasUUID("UUID") && trader.equals(e.getUUID("UUID"))) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        HOLDING.clear();
    }

    /**
     * One pass: each player with something waiting picks the nearest trader within {@link #CUE_RADIUS};
     * a trader picked by several holds up the nearest player's item. Traders no longer picked let go.
     * A player looking at a trader's window doesn't count (the window shows what's waiting).
     */
    static void holdWaitingItems(List<ServerPlayer> players) {
        Map<BrokerEntity, ServerPlayer> chosen = new HashMap<>();
        Map<BrokerEntity, Double> chosenDist = new HashMap<>();
        Map<ServerPlayer, ItemStack> items = new HashMap<>();
        for (ServerPlayer player : players) {
            if (player.isSpectator() || !(player.level() instanceof ServerLevel level)) continue;
            if (player.containerMenu instanceof games.brennan.dungeontrain.trader.consign.ConsignmentMenu) continue;
            ItemStack waiting = ConsignmentScreens.waitingItemFor(player.getUUID());
            if (waiting.isEmpty()) continue;
            BrokerEntity nearest = null;
            double best = Double.MAX_VALUE;
            for (BrokerEntity broker : level.getEntitiesOfClass(BrokerEntity.class,
                    player.getBoundingBox().inflate(CUE_RADIUS), BrokerEntity::isAlive)) {
                double d = broker.distanceToSqr(player);
                if (d < best) {
                    best = d;
                    nearest = broker;
                }
            }
            if (nearest == null) continue;
            Double other = chosenDist.get(nearest);
            if (other != null && other <= best) continue;
            chosen.put(nearest, player);
            chosenDist.put(nearest, best);
            items.put(player, waiting);
        }
        for (BrokerEntity broker : List.copyOf(HOLDING.keySet())) {
            if (!chosen.containsKey(broker)) {
                broker.release();
                HOLDING.remove(broker);
            }
        }
        chosen.forEach((broker, player) -> {
            broker.holdFor(player.getUUID(), items.get(player));
            HOLDING.put(broker, Boolean.TRUE);
        });
    }
}
