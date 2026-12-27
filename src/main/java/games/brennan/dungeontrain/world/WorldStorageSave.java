package games.brennan.dungeontrain.world;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.mixin.ChunkMapSaveInvoker;
import games.brennan.dungeontrain.ship.Shipyard;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.tribute.TributeChestMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.level.ChunkPos;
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

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Puts the blocks players have used on disk together with the player.
 *
 * <p>What outlives the world (Ender, Dungeon and Tribute Chests, the market) is saved in step with the
 * player's inventory, but the chests of the world itself waited for the next autosave. Take an item out of
 * one, stash it, force-close the game: the reopened world still had it in the chest as well. So every save of
 * a player that something outside the world depends on ({@code MarketSave}, {@code OwnerSave}) runs
 * {@link #now} first.</p>
 *
 * <p>Tracked: every block a player clicked that can hold something, and <b>every block of any kind they broke
 * or placed</b>, since it was last written, saved with its chunk. Nothing used means nothing is done. Items
 * lying on the ground and on mobs are not covered.</p>
 *
 * <p>A screen can go on changing its block with no click to mark it, so the block of a screen that is still
 * open is looked at again by every save, and written when its chunk has something new
 * ({@link OpenBlockScreens}).</p>
 *
 * <p><b>Plain blocks are tracked on purpose: do not narrow break and place to storage blocks to save work.</b>
 * A plain block and the item it is broken into or placed from are the same thing, once in the world and once
 * with the player, so the two must reach disk together. {@code WorldStorageSaveTest} holds this.</p>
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
    /** The blocks each open screen belongs to: the screen can still change them after a save. */
    static final OpenBlockScreens SCREENS = new OpenBlockScreens();

    private WorldStorageSave() {}

    // ---- what the savers call ----------------------------------------------------------------------

    /** Write every block used since it was last written. False when one did not reach disk. */
    public static boolean now(MinecraftServer server) {
        if (USED.isEmpty() && SCREENS.isEmpty()) return true;
        Set<GlobalPos> due = due(uuid -> menuOf(server, uuid), pos -> changed(server, pos));
        if (due.isEmpty()) return true;
        long start = System.nanoTime();
        boolean ok = true;
        for (ServerLevel level : server.getAllLevels()) {
            List<BlockPos> here = due.stream().filter(p -> p.dimension() == level.dimension()).map(GlobalPos::pos).toList();
            if (!here.isEmpty()) ok &= write(level, here);
        }
        if (ok) written(due);
        long ms = (System.nanoTime() - start) / 1_000_000L;
        if (ms >= SLOW_MS) LOGGER.info("[DungeonTrain] Storage save: {} used block(s) written in {} ms", due.size(), ms);
        return ok;
    }

    /**
     * What a save running now writes: every used block, and the block of each open screen whose chunk
     * {@code changed} since it was written. {@code showing} answers the screen a player has open.
     */
    static Set<GlobalPos> due(Function<UUID, AbstractContainerMenu> showing, Predicate<GlobalPos> changed) {
        Set<GlobalPos> due = new HashSet<>(USED);
        due.addAll(SCREENS.due(showing, changed));
        return Set.copyOf(due);
    }

    /** {@code due} reached disk. The block of an open screen is looked at again by the next save. */
    static void written(Set<GlobalPos> due) {
        USED.removeAll(due);
        SCREENS.waited(due);
    }

    @Nullable
    private static AbstractContainerMenu menuOf(MinecraftServer server, UUID id) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        return player == null ? null : player.containerMenu;
    }

    /** Whether a chunk {@code pos} is saved with holds something that is not written yet. */
    private static boolean changed(MinecraftServer server, GlobalPos pos) {
        ServerLevel level = server.getLevel(pos.dimension());
        if (level == null) return false;
        for (ChunkPos at : chunksOf(List.of(pos.pos()))) {
            // One no longer loaded was written as it left.
            LevelChunk chunk = level.getChunkSource().getChunkNow(at.x, at.z);
            if (chunk != null && chunk.isUnsaved()) return true;
        }
        return false;
    }

    /** A chunk write was queued, by this class or by the game's own saves ({@code mixin.ChunkMapSaveQueuedMixin}). */
    public static void chunkQueued(ServerLevel level, ChunkPos chunk) {
        if (!SCREENS.isEmpty()) SCREENS.chunkQueued(level.dimension(), chunk);
    }

    private static boolean write(ServerLevel level, List<BlockPos> used) {
        try {
            Shipyard ships = Shipyards.of(level);
            List<BlockPos> ground = used.stream().filter(pos -> !ships.isInShip(pos)).toList();
            return ground.isEmpty() || writeChunks(level, ground);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write used blocks in {}", level.dimension().location(), e);
            return false;
        }
    }

    private static boolean writeChunks(ServerLevel level, List<BlockPos> blocks) {
        ChunkMap map = level.getChunkSource().chunkMap;
        boolean ok = true;
        // One no longer loaded was written as it left.
        for (ChunkPos pos : chunksOf(blocks)) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) continue;
            boolean unsaved = chunk.isUnsaved();
            boolean queued = ((ChunkMapSaveInvoker) map).dungeontrain$save(chunk);
            if (failed(unsaved, queued)) {
                // Vanilla took the mark off before it failed: put it back, or nothing tries again.
                chunk.setUnsaved(true);
                LOGGER.warn("[DungeonTrain] Couldn't save chunk {} in {}", pos, level.dimension().location());
                ok = false;
            }
        }
        // The save only queues: wait until the bytes have left the game.
        if (map.chunkScanner() instanceof IOWorker worker) worker.synchronize(false).join();
        return ok;
    }

    /** Vanilla's save answers false for a chunk with nothing to write and for one it could not write. Pure. */
    static boolean failed(boolean wasUnsaved, boolean queued) {
        return wasUnsaved && !queued;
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

    /** The blocks the next save writes whatever their chunk looks like. */
    static Set<GlobalPos> tracked() {
        return Set.copyOf(USED);
    }

    /** The blocks {@code player}'s open screen belongs to. */
    static Set<GlobalPos> watched(UUID player) {
        return SCREENS.tiedTo(player);
    }

    // ---- what players do ---------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getLevel().getBlockEntity(event.getPos()) == null) return;
        GlobalPos pos = GlobalPos.of(event.getLevel().dimension(), event.getPos().immutable());
        clicked(player.getUUID(), pos);
    }

    static void clicked(UUID player, GlobalPos pos) {
        SCREENS.clicked(player, pos);
        USED.add(pos);
    }

    @SubscribeEvent
    public static void onMenuOpened(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        AbstractContainerMenu menu = event.getContainer();
        opened(player.getUUID(), menu, keepsItemsElsewhere(menu, player.getEnderChestInventory()));
    }

    static void opened(UUID player, AbstractContainerMenu menu, boolean keepsItemsElsewhere) {
        SCREENS.opened(player, menu, keepsItemsElsewhere ? ScreenBlocks.NONE : ScreenBlocks.of(menu));
    }

    /**
     * Whether {@code menu} shows a chest kept outside the world (a Dungeon Chest or its stash, a Tribute
     * Chest, the Ender Chest) or a trader's goods: no block behind it holds anything, so none need be
     * watched. The broker's window saves at every trade. Any other screen is taken to change its block; wrongly
     * watched costs a look, wrongly left out an item.
     */
    static boolean keepsItemsElsewhere(AbstractContainerMenu menu, Container enderChest) {
        if (menu instanceof DungeonChestMenu || menu instanceof TributeChestMenu) return true;
        if (menu instanceof MerchantMenu || menu instanceof ConsignmentMenu) return true;
        // Not "every slot": other mods add slots of their own to a chest screen (a backpack's).
        return menu.slots.stream().anyMatch(slot -> slot.container == enderChest);
    }

    /** What was moved since the screen opened, or since a save while it was open. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMenuClosed(PlayerContainerEvent.Close event) {
        closed(event.getEntity().getUUID());
    }

    /** The screen closed: its blocks are written once more, then no longer watched. */
    static void closed(UUID player) {
        USED.addAll(SCREENS.closed(player));
    }

    /** Any block, not only storage: see the class comment. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBroken(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer) used(event.getLevel(), event.getPos());
    }

    /** Any block, not only storage: see the class comment. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer) used(event.getLevel(), event.getPos());
    }

    private static void used(LevelAccessor level, BlockPos pos) {
        if (level instanceof ServerLevel server) USED.add(GlobalPos.of(server.dimension(), pos.immutable()));
    }

    /** Ahead of the saves a logout runs, so they take the block along. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        USED.addAll(SCREENS.left(event.getEntity().getUUID()));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        USED.clear();
        SCREENS.clear();
    }
}
