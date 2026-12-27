package games.brennan.dungeontrain.trainperks.builder;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Hands out <b>Bonus Blocks</b> ({@link BonusBlocks}): once a second, each player with the perk who
 * is at least a carriage away from a drifting carriage gets their share of blocks it does not have put in its
 * one Bonus Blocks chest, once per carriage per life. New, returning and other players' carriages all
 * count; one the player made this life by setting an engine down does not ({@link #markMade}).
 * The once is used up when the chest is first touched, so a share nobody reached is not lost when
 * the train is rebuilt ({@link BonusBlocksLedger}).
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BonusBlocksEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PERIOD_TICKS = 20;

    /** Shares put out this session and not yet touched. */
    private static final BonusBlocksLedger<SharedCarriageRegistry.Instance> LEDGER = new BonusBlocksLedger<>();
    /** Each chest as it was last left by a share going in. Server thread only, like {@link #LEDGER}. */
    private static final Map<SharedCarriageRegistry.Instance, Left> LEFT = new HashMap<>();

    /** Where a chest is and what it held, slot by slot. */
    private record Left(BlockPos pos, List<ItemStack> contents) {}

    private BonusBlocksEvents() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % PERIOD_TICKS != 0) return;
        settle(event.getServer());
        Map<ServerLevel, Map<UUID, ManagedShip>> ships = new HashMap<>();
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            int rank = Perks.rank(player, BonusBlocks.ID);
            if (rank <= 0 || !player.isAlive() || player.isSpectator()) continue;
            ServerLevel level = player.serverLevel();
            try {
                tick(player, level, rank, ships.computeIfAbsent(level, BonusBlocksEvents::shipsOf));
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Bonus Blocks skipped a pass for {}", player.getGameProfile().getName(), e);
            }
        }
    }

    /** Last look before the trains are taken down: taking from a chest and quitting at once still counts. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStopping(ServerStoppingEvent event) {
        settle(event.getServer());
    }

    /** As {@link #onServerStopping}, for one player leaving a server; runs before their data is saved. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) settle(player.server);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath()) LEDGER.forgetPlayer(event.getEntity().getUUID());
    }

    /** Shares belong to one world's session. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LEDGER.clear();
        LEFT.clear();
    }

    /** A player breaking the chest is not editing the build it sits in. */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (!BonusBlocksChest.isBonusChest(level.getBlockEntity(pos))) return;
        SharedCarriageRegistry.Instance inst = games.brennan.dungeontrain.train.SharedCarriageLookup.byBlockPos(level, pos);
        if (inst == null) return;
        BonusBlocksContext.expectBreak(inst.subLevelId, pos.getX(), pos.getY(), pos.getZ());
    }

    /** {@code player} made this drifting carriage by setting an engine down: no share from it this life. */
    public static void markMade(ServerPlayer player, SharedCarriageRegistry.Instance inst) {
        markSpent(player, BonusBlocks.carriageKey(inst.nameId(), inst.relayId()));
    }

    private static void markSpent(ServerPlayer player, String key) {
        List<String> spent = player.getData(ModDataAttachments.BONUS_BLOCKS_LIFE.get());
        List<String> updated = BonusBlocks.withSpent(spent, key);
        if (updated != spent) player.setData(ModDataAttachments.BONUS_BLOCKS_LIFE.get(), updated);
    }

    /** Counts the shares in every chest that is no longer as it was left, and forgets carriages that are gone. */
    private static void settle(MinecraftServer server) {
        if (LEFT.isEmpty()) return;
        Set<SharedCarriageRegistry.Instance> live = new HashSet<>(SharedCarriageRegistry.all());
        LEFT.keySet().retainAll(live);
        LEDGER.keepOnly(live::contains);
        LEFT.forEach((inst, left) -> {
            if (isTouched(inst, left)) LEDGER.touch(inst);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (LEDGER.settle(inst, player.getUUID())) {
                    markSpent(player, BonusBlocks.carriageKey(inst.nameId(), inst.relayId()));
                }
            }
        });
    }

    /** Whether the chest is gone or holds anything other than what was put in it; false while it cannot be read. */
    private static boolean isTouched(SharedCarriageRegistry.Instance inst, Left left) {
        if (inst.isCulled() || !isLoaded(inst.level, inst)) return false;
        if (!(inst.level.getBlockEntity(left.pos()) instanceof ChestBlockEntity chest)
                || !BonusBlocksChest.isBonusChest(chest)) return true;
        for (int slot = 0; slot < left.contents().size(); slot++) {
            if (!ItemStack.matches(left.contents().get(slot), chest.getItem(slot))) return true;
        }
        return false;
    }

    private static Left leftNow(ChestBlockEntity chest) {
        List<ItemStack> contents = new ArrayList<>();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) contents.add(chest.getItem(slot).copy());
        return new Left(chest.getBlockPos().immutable(), List.copyOf(contents));
    }

    private static Map<UUID, ManagedShip> shipsOf(ServerLevel level) {
        Map<UUID, ManagedShip> out = new HashMap<>();
        for (Trains.Carriage c : Trains.allCarriages(level)) out.put(c.ship().subLevelId(), c.ship());
        return out;
    }

    private static void tick(ServerPlayer player, ServerLevel level, int rank, Map<UUID, ManagedShip> ships) {
        for (SharedCarriageRegistry.Instance inst : SharedCarriageRegistry.all()) {
            if (inst.level != level || inst.isCulled()) continue;
            String key = BonusBlocks.carriageKey(inst.nameId(), inst.relayId());
            if (key.isEmpty() || LEDGER.isWaiting(inst, player.getUUID())) continue;
            List<String> spent = player.getData(ModDataAttachments.BONUS_BLOCKS_LIFE.get());
            if (BonusBlocks.isSpent(spent, inst.nameId(), inst.relayId())) continue;
            ManagedShip ship = ships.get(inst.subLevelId);
            if (ship == null || !isAway(player, ship, inst) || !isLoaded(level, inst)) continue;
            give(player, level, inst, key, rank);
        }
    }

    /** Outside the carriage and the one beside it, measured along the deck in the carriage's own frame. */
    private static boolean isAway(ServerPlayer player, ManagedShip ship, SharedCarriageRegistry.Instance inst) {
        Vector3d local = ship.worldToShip(new Vector3d(player.getX(), player.getY(), player.getZ()));
        BlockPos o = inst.shipyardOrigin;
        double dx = BonusBlocks.outside(local.x, o.getX(), o.getX() + inst.dims.length());
        double dz = BonusBlocks.outside(local.z, o.getZ(), o.getZ() + inst.dims.width());
        return BonusBlocks.isAway(Math.max(dx, dz), inst.dims.length());
    }

    private static boolean isLoaded(ServerLevel level, SharedCarriageRegistry.Instance inst) {
        BlockPos o = inst.shipyardOrigin;
        return level.isLoaded(o) && level.isLoaded(o.offset(inst.dims.length() - 1, 0, inst.dims.width() - 1));
    }

    /** Adds the player's share; it counts for this life once the chest is touched. */
    private static void give(ServerPlayer player, ServerLevel level, SharedCarriageRegistry.Instance inst,
                             String key, int rank) {
        ChestBlockEntity chest = BonusBlocksChest.find(level, inst);
        if (chest == null) chest = BonusBlocksChest.place(level, inst);
        if (chest == null) return; // no floor free yet: try again on a later pass
        Set<Item> present = itemsIn(level, inst);
        List<Block> kinds = BonusBlocks.pickAbsent(BonusBlocksPool.at(player.getBlockX()),
            b -> present.contains(b.asItem()), BonusBlocks.kinds(rank), BonusBlocks.pickSeed(key, player.getUUID()));
        List<ItemStack> share = share(kinds, rank, player.getRandom());
        int added = BonusBlocksChest.add(chest, share);
        LEDGER.put(inst, player.getUUID());
        LEFT.put(inst, leftNow(chest));
        LOGGER.debug("[DungeonTrain] Bonus Blocks: {} items of {} kinds for {} in drifting carriage {}",
            added, share.size(), player.getGameProfile().getName(), key);
    }

    static List<ItemStack> share(List<Block> kinds, int rank, RandomSource random) {
        int[] range = BonusBlocks.stackRange(rank);
        List<ItemStack> out = new ArrayList<>();
        for (Block kind : kinds) {
            Item item = kind.asItem();
            int count = Math.min(item.getDefaultMaxStackSize(), random.nextIntBetweenInclusive(range[0], range[1]));
            out.add(new ItemStack(item, Math.max(1, count)));
        }
        return List.copyOf(out);
    }

    /** Every item the carriage's blocks are, read as it stands now. */
    private static Set<Item> itemsIn(ServerLevel level, SharedCarriageRegistry.Instance inst) {
        Set<Item> out = new HashSet<>();
        BlockPos o = inst.shipyardOrigin;
        BlockPos far = o.offset(inst.dims.length() - 1, inst.dims.height() - 1, inst.dims.width() - 1);
        for (BlockPos at : BlockPos.betweenClosed(o, far)) out.add(level.getBlockState(at).getBlock().asItem());
        return out;
    }
}
