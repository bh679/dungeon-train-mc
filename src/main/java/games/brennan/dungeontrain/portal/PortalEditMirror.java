package games.brennan.dungeontrain.portal;

import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps a portal corridor and its twin block-for-block identical while players build in them.
 *
 * <p>They start identical — both stamped from the same source — but drift the moment anyone edits
 * one: a torch placed in the carriage leaves the twin bare, so crossing the midpoint would show it
 * appear or vanish. Every edit to either side is therefore copied to the other.</p>
 *
 * <p>Two feeds arrive here, because the two sides live in different places. A carriage's blocks are
 * in a Sable sub-level plot, so its changes come from Sable's own per-block-change hook in shipyard
 * coordinates ({@code mixin/SableBlockChangeGuardMixin}) — which has the side benefit of catching
 * redstone, pistons and explosions, not just player actions. A twin's blocks are ordinary world
 * blocks, so its changes come from the usual place/break events.</p>
 *
 * <p><b>Re-entrancy is the trap.</b> Mirroring a carriage edit writes into the plot, which fires the
 * Sable hook again, which would mirror it straight back — forever. {@link #MIRRORING} suppresses the
 * reflected change, the same thread-local idiom {@code WorldgenForceGuard} uses on that very hook.
 * The twin side needs no equivalent because it writes through {@link SilentBlockOps}, whose raw
 * {@code setBlock} never re-triggers place/break subscribers — the same trick
 * {@code EditorMirrorLiveHandler} relies on.</p>
 *
 * <p>Block <i>state</i> only. A chest mirrors as a chest, not as its contents.</p>
 */
public final class PortalEditMirror {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** True on this thread while a mirrored write is in flight, so the echo is ignored. */
    private static final ThreadLocal<Boolean> MIRRORING = ThreadLocal.withInitial(() -> false);

    private PortalEditMirror() {}

    public static boolean isMirroring() {
        return MIRRORING.get();
    }

    /**
     * A block changed inside a carriage's sub-level plot: copy it to the twin.
     *
     * <p>Called from Sable's hook on the hot path of every sub-level block change, so it bails on a
     * map lookup when no portals are live.</p>
     */
    public static void onCarriageBlockChanged(ServerLevel level, LevelPlot plot,
                                              int x, int y, int z, BlockState newState) {
        if (MIRRORING.get() || PortalPairIndex.isEmpty()) return;

        PortalPairIndex.Entry entry = PortalPairIndex.findByPlotPos(plot, x, y, z);
        if (entry == null) return;

        int[] local = entry.localOfPlot(x, y, z);
        if (local == null) return;

        BlockPos target = entry.twinPosOf(local);

        // Before the mirror, not after: severing wants both the cell that was broken and the twin
        // cell it maps to, and the write below is about to make the two identical again.
        PortalSever.onCarriageBlockChanged(level, entry, local, newState, target);

        MIRRORING.set(true);
        try {
            // setBlockSilent, not the section-local write: the twin's blocks are ordinary world
            // blocks that nothing subsequently relights or re-syncs, and a section-local write skips
            // both the light engine and the client update — the mirrored change would be invisible.
            // Air goes through clearBlockSilent, which drops the block entity with it; setting an air
            // state over a chest would otherwise leave the container behind. Both calls, and the
            // split between them, follow EditorMirror.
            if (newState.isAir()) {
                SilentBlockOps.clearBlockSilent(level, target);
            } else {
                SilentBlockOps.setBlockSilent(level, target, newState);
            }
        } finally {
            MIRRORING.set(false);
        }
    }

    /**
     * A block changed inside a twin corridor: copy it into the carriage's plot.
     *
     * @return true if the change was mirrored, for logging
     */
    public static boolean onTwinBlockChanged(ServerLevel level, BlockPos pos, BlockState newState) {
        if (MIRRORING.get() || PortalPairIndex.isEmpty()) return false;

        PortalPairIndex.Entry entry = PortalPairIndex.findByTwinPos(pos);
        if (entry == null) return false;

        int[] local = entry.localOfTwin(pos);
        if (local == null) return false;

        BlockPos target = mirrorTwinCell(level, entry, local, pos, newState);

        LOGGER.info("[DungeonTrain] Portal edit mirrored twin→carriage: {} at local ({},{},{}) → shipyard {}",
            newState.isAir() ? "cleared" : newState.getBlock().getName().getString(),
            local[0], local[1], local[2], target);
        return true;
    }

    /**
     * An explosion is about to clear {@code blown} in the world: clear every twin-corridor cell among
     * them from the carriage as well.
     *
     * <p>Explosions fire no break event, so without this a blast inside a pocket room — a TNT room
     * above all — holed the twin and left the carriage whole, and the breach never severed the pair.
     * Logs once per blast rather than per cell: a chain of TNT can clear hundreds.</p>
     *
     * @param blown the positions the explosion will destroy, as {@code ExplosionEvent.Detonate} lists
     *              them; cells that are already air are skipped
     * @return how many corridor cells were mirrored
     */
    public static int onTwinExploded(ServerLevel level, List<BlockPos> blown) {
        if (MIRRORING.get() || PortalPairIndex.isEmpty()) return 0;

        BlockState air = Blocks.AIR.defaultBlockState();
        Set<Integer> corridors = new HashSet<>();
        int mirrored = 0;
        for (BlockPos pos : blown) {
            PortalPairIndex.Entry entry = PortalPairIndex.findByTwinPos(pos);
            if (entry == null || level.getBlockState(pos).isAir()) continue;
            int[] local = entry.localOfTwin(pos);
            if (local == null) continue;
            mirrorTwinCell(level, entry, local, pos, air);
            corridors.add(entry.carriageIndex());
            mirrored++;
        }

        if (mirrored > 0) {
            LOGGER.info("[DungeonTrain] Portal explosion mirrored twin→carriage: {} cell(s) cleared across {} corridor(s) {}",
                mirrored, corridors.size(), corridors);
        }
        return mirrored;
    }

    /**
     * An explosion is about to clear {@code blown} in the world: break the blocks of the middle
     * carriage that match what it breaks of a room.
     *
     * <p>The middle carriage has no twin, so {@link #onTwinExploded} never reaches it, and a room
     * blown to pieces used to leave it standing whole between two wrecked ends. Which block
     * of the room each of its blocks answers to is {@link PortalMiddleBlast}'s business.</p>
     *
     * <p>Nothing is dropped, because the room's own blocks already drop where they were blown up.
     * It never severs the pair either: the middle is sealed space, and a hole in it contradicts
     * nothing a player in either corridor can see.</p>
     *
     * @param blown the positions the explosion will destroy, as for {@link #onTwinExploded}
     * @return how many blocks of middle carriages were broken
     */
    public static int onRoomExploded(ServerLevel level, List<BlockPos> blown) {
        if (blown.isEmpty() || PortalPairIndex.isEmpty()) return 0;

        CarriageDims dims = PortalPairIndex.all().iterator().next().dims();
        BoundingBox area = BoundingBox.encapsulatingPositions(blown).orElse(null);
        if (area == null) return 0;

        Map<Integer, BoundingBox> rooms = PortalCarriageEvents.baseRoomsTouching(dims, area);
        if (rooms.isEmpty()) return 0;

        Set<BlockPos> cells = new HashSet<>(blown);
        int broken = 0;
        for (Map.Entry<Integer, BoundingBox> room : rooms.entrySet()) {
            int here = breakMiddle(level, room.getKey(), room.getValue(), cells);
            if (here > 0) {
                LOGGER.info("[DungeonTrain] Portal explosion broke {} block(s) of pair {}'s middle carriage",
                    here, room.getKey());
            }
            broken += here;
        }
        return broken;
    }

    /** Break the middle-carriage blocks of one pair whose matching room block is solid and blown up. */
    private static int breakMiddle(ServerLevel level, int pairKey, BoundingBox room, Set<BlockPos> blown) {
        PortalPairIndex.Entry end = PortalPairIndex.get(pairKey + PortalCarriageSelection.SLOT_ENTRY);
        if (end == null) end = PortalPairIndex.get(pairKey + PortalCarriageSelection.SLOT_EXIT);
        if (end == null) return 0;

        CarriageDims dims = end.dims();
        int length = PortalCorridorSize.centreWallWidth(dims, end.kind());
        int shift = PortalCentreWall.minX(dims, end.kind())
            + PortalCentreWall.shiftFromCorridor(dims, end.kind(), end.frames().role());

        int broken = 0;
        BlockPos.MutableBlockPos source = new BlockPos.MutableBlockPos();
        for (int x = 0; x < length; x++) {
            int roomX = room.minX() + PortalMiddleBlast.roomCellFor(x, length, room.getXSpan());
            for (int y = 0; y < dims.height(); y++) {
                int roomY = room.minY() + PortalMiddleBlast.roomCellFor(y, dims.height(), room.getYSpan());
                for (int z = 0; z < dims.width(); z++) {
                    int roomZ = room.minZ() + PortalMiddleBlast.roomCellFor(z, dims.width(), room.getZSpan());
                    source.set(roomX, roomY, roomZ);
                    if (!blown.contains(source) || level.getBlockState(source).isAir()) continue;

                    BlockPos target = end.plotPosOf(new int[] {x + shift, y, z});
                    if (level.getBlockState(target).isAir()) continue;
                    SilentBlockOps.clearBlockSilent(level, target);
                    broken++;
                }
            }
        }
        return broken;
    }

    /** Sever-check then copy one twin cell into the carriage's plot; returns the shipyard target. */
    private static BlockPos mirrorTwinCell(ServerLevel level, PortalPairIndex.Entry entry, int[] local,
                                           BlockPos pos, BlockState newState) {

        // Before the mirror, as on the carriage side: a side wall broken from the room severs too.
        PortalSever.onTwinBlockChanged(level, entry, local, newState, pos);

        BlockPos target = entry.plotPosOf(local);

        MIRRORING.set(true);
        try {
            // Write at SHIPYARD coordinates through the ordinary level path, which is how
            // CarriageContentsPlacer puts blocks into a plot: Sable's LevelChunkMixin redirects
            // getLightEngine() to the plot's own engine and syncs the sub-level to clients.
            //
            // Poking LevelChunk.setBlockState directly — the first attempt — changed the block
            // server-side but told no client, because vanilla's client update comes from
            // Level.setBlock rather than the chunk. The edit was there and invisible.
            if (newState.isAir()) {
                SilentBlockOps.clearBlockSilent(level, target);
            } else {
                SilentBlockOps.setBlockSilent(level, target, newState);
            }
        } finally {
            MIRRORING.set(false);
        }
        return target;
    }

    /** The plot chunk owning a shipyard position, mirroring {@code CarriageBlockSnapshot.chunkAt}. */
    private static LevelChunk chunkAt(LevelPlot plot, BlockPos shipLocal) {
        long key = ChunkPos.asLong(shipLocal.getX() >> 4, shipLocal.getZ() >> 4);
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk != null && chunk.getPos().toLong() == key) return chunk;
        }
        return null;
    }
}
