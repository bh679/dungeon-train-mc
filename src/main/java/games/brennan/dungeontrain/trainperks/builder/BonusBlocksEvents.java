package games.brennan.dungeontrain.trainperks.builder;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.DisabledModContent;
import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.train.engine.DriftEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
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
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hands out <b>Bonus Blocks</b> ({@link BonusBlocks}): once a second, each player with the perk who
 * is at least a carriage away from a drifting carriage gets their share of its blocks put in its one
 * Bonus Blocks chest, once per carriage per life. New, returning and other players' carriages all
 * count; one the player made this life by setting an engine down does not ({@link #markMade}).
 * The once is used up when the chest is first touched, so a share nobody reached is not lost when
 * the train is rebuilt ({@link BonusBlocksLedger}).
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BonusBlocksEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PERIOD_TICKS = 20;
    /** Every kind a carriage could hand out, most counted first, by {@link BonusBlocks#carriageKey}; kept for the session. */
    private static final Map<String, List<Block>> PALETTES = new ConcurrentHashMap<>();
    private static final int PALETTE_KEEP = 128;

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

    /** A palette belongs to one world's session; the next world reads its carriages afresh. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PALETTES.clear();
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
        List<Block> palette = PALETTES.computeIfAbsent(key, k -> palette(level, inst));
        if (palette.isEmpty()) {
            markSpent(player, key); // nothing here it could ever hand out
            return;
        }
        ChestBlockEntity chest = BonusBlocksChest.find(level, inst);
        if (chest == null) chest = BonusBlocksChest.place(level, inst);
        if (chest == null) return; // no floor free yet: try again on a later pass
        List<ItemStack> share = share(palette, rank, player.getRandom());
        int added = BonusBlocksChest.add(chest, share);
        LEDGER.put(inst, player.getUUID());
        LEFT.put(inst, leftNow(chest));
        LOGGER.debug("[DungeonTrain] Bonus Blocks: {} items of {} kinds for {} in drifting carriage {}",
            added, share.size(), player.getGameProfile().getName(), key);
    }

    static List<ItemStack> share(List<Block> palette, int rank, RandomSource random) {
        int[] range = BonusBlocks.stackRange(rank);
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < Math.min(BonusBlocks.kinds(rank), palette.size()); i++) {
            Item item = palette.get(i).asItem();
            int count = Math.min(item.getDefaultMaxStackSize(), random.nextIntBetweenInclusive(range[0], range[1]));
            out.add(new ItemStack(item, Math.max(1, count)));
        }
        return List.copyOf(out);
    }

    /** The carriage's blocks by count, most first, leaving out what is never handed out. */
    private static List<Block> palette(ServerLevel level, SharedCarriageRegistry.Instance inst) {
        Map<Block, Integer> counts = new HashMap<>();
        BlockPos origin = inst.shipyardOrigin;
        for (int dx = 0; dx < inst.dims.length(); dx++) {
            for (int dy = 0; dy < inst.dims.height(); dy++) {
                for (int dz = 0; dz < inst.dims.width(); dz++) {
                    BlockState state = level.getBlockState(origin.offset(dx, dy, dz));
                    if (handsOut(state, level, origin.offset(dx, dy, dz))) counts.merge(state.getBlock(), 1, Integer::sum);
                }
            }
        }
        return BonusBlocks.topKinds(counts, PALETTE_KEEP, b -> BuiltInRegistries.BLOCK.getKey(b).toString());
    }

    private static boolean handsOut(BlockState state, ServerLevel level, BlockPos pos) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return false;
        if (state.getDestroySpeed(level, pos) < 0) return false; // bedrock, barriers, command blocks
        if (CarriageBlockSnapshot.isPlayerOnly(state) || state.is(BlockTags.RAILS)) return false;
        if (ContainerContentsRoller.isContainerState(state) || ContainerContentsRoller.isDecoratedPot(state)
            || ContainerContentsRoller.isBrushable(state) || VaultLoot.isVault(state) || TvBlocks.isTelevision(state)) {
            return false;
        }
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (DriftEngine.ENGINE_ID.equals(blockId.toString())) return false;
        Item item = state.getBlock().asItem();
        if (item == Items.AIR || DisabledModContent.isDisabledItem(item)) return false;
        return TradeEverythingBridge.valueSixteenths(new ItemStack(item)) <= BonusBlocks.MAX_VALUE_SIXTEENTHS;
    }
}
