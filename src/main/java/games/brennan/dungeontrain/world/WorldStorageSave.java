package games.brennan.dungeontrain.world;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.ChunkMapSaveInvoker;
import games.brennan.dungeontrain.ship.Shipyard;
import games.brennan.dungeontrain.ship.Shipyards;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Puts the storage blocks players have used on disk together with the player.
 *
 * <p>What outlives the world (Ender, Dungeon and Tribute Chests, the market) is saved in step with the
 * player's inventory, but the chests of the world itself waited for the next autosave. Take an item out of
 * one, stash it, force-close the game: the reopened world still had it in the chest as well. So every save of
 * a player that something outside the world depends on ({@code MarketSave}, {@code OwnerSave}) runs
 * {@link #now} first.</p>
 *
 * <p>Tracked: every block with a block entity (what can hold something) that a player clicked, broke or
 * placed since it was last written, saved with its chunk. Nothing used means nothing is done. Plain blocks,
 * and items lying on the ground and on mobs, are not covered.</p>
 *
 * <p>Chests on the train need none of this and are left out: a train never comes back. However a world was
 * closed, opening it deletes the old carriages ({@code ship.sable.DriverlessCarriageReaper}) and builds a new
 * train, so what was in them can't be there a second time.</p>
 *
 * <p>Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class WorldStorageSave {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Saves slower than this are logged. */
    private static final long SLOW_MS = 50;

    /** The blocks changed since they were last written, any player's. */
    private static final Set<GlobalPos> USED = new HashSet<>();
    /** The storage block each player clicked last: its screen can still change it after a save. */
    private static final Map<UUID, GlobalPos> LAST_CLICKED = new HashMap<>();

    private WorldStorageSave() {}

    // ---- what the savers call ----------------------------------------------------------------------

    /** Write every storage block used since it was last written. False when one did not reach disk. */
    public static boolean now(MinecraftServer server) {
        if (USED.isEmpty()) return true;
        long start = System.nanoTime();
        Set<GlobalPos> due = Set.copyOf(USED);
        boolean ok = true;
        for (ServerLevel level : server.getAllLevels()) {
            List<BlockPos> here = due.stream().filter(p -> p.dimension() == level.dimension()).map(GlobalPos::pos).toList();
            if (!here.isEmpty()) ok &= write(level, here);
        }
        if (ok) USED.removeAll(due);
        long ms = (System.nanoTime() - start) / 1_000_000L;
        if (ms >= SLOW_MS) LOGGER.info("[DungeonTrain] Storage save: {} used block(s) written in {} ms", due.size(), ms);
        return ok;
    }

    private static boolean write(ServerLevel level, List<BlockPos> used) {
        try {
            Shipyard ships = Shipyards.of(level);
            List<BlockPos> ground = used.stream().filter(pos -> !ships.isInShip(pos)).toList();
            if (!ground.isEmpty()) writeChunks(level, ground);
            return true;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write used storage blocks in {}", level.dimension().location(), e);
            return false;
        }
    }

    private static void writeChunks(ServerLevel level, List<BlockPos> blocks) {
        ChunkMap map = level.getChunkSource().chunkMap;
        // One no longer loaded was written as it left.
        for (ChunkPos pos : chunksOf(blocks)) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk != null) ((ChunkMapSaveInvoker) map).dungeontrain$save(chunk);
        }
        // The save only queues: wait until the bytes have left the game.
        if (map.chunkScanner() instanceof IOWorker worker) worker.synchronize(false).join();
    }

    /** The chunks {@code blocks} are in, and those a double chest's other half may be in. Pure. */
    static Set<ChunkPos> chunksOf(List<BlockPos> blocks) {
        Set<ChunkPos> out = new HashSet<>();
        for (BlockPos pos : blocks) {
            out.add(new ChunkPos(pos));
            for (Direction side : Direction.Plane.HORIZONTAL) out.add(new ChunkPos(pos.relative(side)));
        }
        return out;
    }

    // ---- what players do ---------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!canHold(event.getLevel(), event.getPos())) return;
        GlobalPos pos = GlobalPos.of(event.getLevel().dimension(), event.getPos().immutable());
        LAST_CLICKED.put(player.getUUID(), pos);
        USED.add(pos);
    }

    /** What was moved since the screen opened, or since a save while it was open. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMenuClosed(PlayerContainerEvent.Close event) {
        GlobalPos pos = LAST_CLICKED.get(event.getEntity().getUUID());
        if (pos != null) USED.add(pos);
    }

    /** Fires before the block goes, so a broken chest still has its block entity. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBroken(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer) used(event.getLevel(), event.getPos());
    }

    /** Fires once the block is there, so a placed chest already has its block entity. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer) used(event.getLevel(), event.getPos());
    }

    private static void used(LevelAccessor level, BlockPos pos) {
        if (level instanceof ServerLevel server) track(USED, server, server.dimension(), pos);
    }

    /** Adds {@code pos} to {@code used} when its block, there right now, can hold something. */
    static void track(Set<GlobalPos> used, BlockGetter level, ResourceKey<Level> dimension, BlockPos pos) {
        if (canHold(level, pos)) used.add(GlobalPos.of(dimension, pos.immutable()));
    }

    /** Whether the block at {@code pos} can hold something. A plain block has nothing to save. */
    private static boolean canHold(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) != null;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_CLICKED.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        USED.clear();
        LAST_CLICKED.clear();
    }
}
