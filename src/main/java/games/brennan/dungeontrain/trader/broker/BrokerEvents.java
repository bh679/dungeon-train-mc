package games.brennan.dungeontrain.trader.broker;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Game-bus behaviour around brokers: name tags are refused (they keep their own name), and the news cue,
 * where a trader rings a bell, their pack rustles and hops, once for a player who has news
 * waiting (a sale, offers to decide, items to collect) when that player comes within
 * {@link #CUE_RADIUS} blocks.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BrokerEvents {

    /** Blocks from a broker at which a player with news is called over. */
    public static final double CUE_RADIUS = 16.0;
    /** Ticks between news checks. */
    private static final int CUE_INTERVAL = 20;
    /** Cues remembered before the set is cleared, so it cannot grow without bound. */
    private static final int MAX_REMEMBERED_CUES = 4096;

    /** {@code broker UUID + player UUID} pairs already cued: at most once per broker per player. */
    private static final Set<String> CUED = new HashSet<>();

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
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            cueIfNews(player);
        }
    }

    /**
     * A trader despawned (removed for good: discarded with its carriage, or killed), not just unloaded: every
     * seller whose visit it holds has their undecided offers sent back ({@code MarketService.traderGone}).
     */
    @SubscribeEvent
    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof BrokerEntity broker) || !(event.getLevel() instanceof ServerLevel level)) return;
        Entity.RemovalReason reason = broker.getRemovalReason();
        if (reason == null || !reason.shouldDestroy()) return;
        games.brennan.dungeontrain.market.MarketService.traderGone(level.getServer(), broker.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        CUED.clear();
    }

    private static void cueIfNews(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        List<BrokerEntity> near = level.getEntitiesOfClass(BrokerEntity.class,
            player.getBoundingBox().inflate(CUE_RADIUS), BrokerEntity::isAlive);
        if (near.isEmpty()) return;
        UUID playerId = player.getUUID();
        BrokerEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (BrokerEntity broker : near) {
            if (CUED.contains(key(broker, playerId))) continue;
            double d = broker.distanceToSqr(player);
            if (d < best) {
                best = d;
                nearest = broker;
            }
        }
        if (nearest == null || !ConsignmentScreens.hasNewsFor(playerId)) return;
        if (CUED.size() >= MAX_REMEMBERED_CUES) CUED.clear();
        CUED.add(key(nearest, playerId));
        nearest.excite();
        level.playSound(null, nearest.blockPosition(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.NEUTRAL, 1.0f, 1.0f);
        level.playSound(null, nearest.blockPosition(), SoundEvents.BUNDLE_INSERT, SoundSource.NEUTRAL, 1.0f, 1.0f);
    }

    private static String key(BrokerEntity broker, UUID player) {
        return broker.getUUID() + "/" + player;
    }
}
