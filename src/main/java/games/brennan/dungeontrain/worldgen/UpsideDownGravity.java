package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyard;
import games.brennan.dungeontrain.ship.Shipyards;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.joml.primitives.AABBdc;

import org.joml.Vector3d;

import java.util.function.IntPredicate;

/**
 * Gravity rules for the upside-down band. Shared by the block-tick mixins
 * ({@code FallingBlockUpsideDownMixin}, {@code BrushableBlockUpsideDownMixin}) and the entity mixin
 * ({@code FallingBlockEntityUpsideDownMixin}) so the three can never disagree about which way is down.
 *
 * <ul>
 *   <li><b>Frozen</b> ({@link #isFrozen}): a chunk that has generated but whose deferred mirror hasn't
 *       applied yet ({@code NEEDS_UPSIDE_DOWN_MIRROR}) is live and ticking, so worldgen's persisted
 *       sand/gravel ticks would drop blocks through the <em>un-flipped</em> terrain. Gravity is off there
 *       until the flip lands.</li>
 *   <li><b>Reversed</b> ({@link #isReversedBlock} / {@link #isReversedEntity}): inside the band and its
 *       entry lead-in — the same zone the client renders flipped — gravity points +Y, so gravity blocks
 *       fall up onto the reflected ceiling.</li>
 * </ul>
 */
public final class UpsideDownGravity {

    /**
     * Gravity ticks swallowed while their chunk waited for the mirror, keyed by chunk — exactly the blocks
     * vanilla would have dropped. {@code UpsideDownMirror.armFallUp} replays each at its <em>mirrored</em>
     * position once the flip lands. Server-thread only; in-memory (a chunk that unloads first just loses
     * them, and its blocks stay put — vanilla's own behaviour for an un-ticked gravity block).
     */
    private static final Long2ObjectOpenHashMap<LongOpenHashSet> FROZEN = new Long2ObjectOpenHashMap<>();

    /**
     * Client-side band test (world-X → in band or entry lead-in). Installed by {@code DungeonTrainClient}
     * at client setup so this common class never touches client-only classes; a dedicated server keeps
     * the {@code false} default and only ever takes the server branch.
     */
    private static volatile IntPredicate clientBand = x -> false;

    private UpsideDownGravity() {}

    /** Remember a gravity tick swallowed at {@code pos} while its chunk is frozen. */
    public static void recordFrozen(BlockPos pos) {
        FROZEN.computeIfAbsent(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4), k -> new LongOpenHashSet())
            .add(pos.asLong());
    }

    /** Take (and forget) every tick recorded for a chunk; empty when none. */
    public static LongOpenHashSet drainFrozen(long chunkKey) {
        LongOpenHashSet set = FROZEN.remove(chunkKey);
        return set != null ? set : new LongOpenHashSet();
    }

    /** Forget a chunk's recorded ticks (unload). */
    public static void forgetFrozen(long chunkKey) {
        FROZEN.remove(chunkKey);
    }

    /** Forget everything (overworld unload), so no tick leaks into the next world. */
    public static void clearFrozen() {
        FROZEN.clear();
    }

    public static void setClientBand(IntPredicate band) {
        clientBand = band;
    }

    /** The cell a gravity block rests on: above it when gravity is reversed, below it otherwise. */
    public static BlockPos supportPos(BlockPos pos, boolean reversed) {
        return reversed ? pos.above() : pos.below();
    }

    /**
     * True iff a gravity block at {@code pos} falls up: overworld, band or entry lead-in, and not a
     * Sable ship voxel (plot coordinates wrap into the band — the same trap {@code UpsideDownRenderFlip}
     * guards on the client).
     */
    public static boolean isReversedBlock(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        if (!UpsideDownBand.isInBandOrEntryLead(level, pos.getX())) return false;
        return !Shipyards.of(level).isInShip(pos);
    }

    /**
     * True iff {@code pos} is a voxel of a Sable ship (a carriage) that is itself inside the band or its
     * entry lead-in right now. The voxel's own coordinates are plot coordinates, so the test uses where
     * the ship puts it in the world. Gravity blocks there follow {@link #shipBlockFalls}.
     */
    public static boolean isReversedShipBlock(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        if (UpsideDownBand.startX(level) == UpsideDownBand.OFF) return false;
        ManagedShip ship = Shipyards.of(level).findAt(pos);
        if (ship == null) return false;
        Vector3d world = ship.shipToWorld(new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        return UpsideDownBand.isInBandOrEntryLead(level, (int) Math.floor(world.x));
    }

    /**
     * The carriage cell a rising block lands in when it hit a carriage ceiling, or {@code null} when
     * {@code current} is already right (a carriage cell, or a landing on world blocks).
     *
     * @param worldPos the falling entity's position, in world space
     * @param current  the landing cell the tick has so far
     */
    public static BlockPos ceilingLandingCell(ServerLevel level, Vec3 worldPos, BlockPos current) {
        Shipyard shipyard = Shipyards.of(level);
        if (shipyard.findAt(current) != null) return null;
        if (!level.getBlockState(current.above()).isAir()) return null;
        for (ManagedShip ship : shipyard.findAll()) {
            AABBdc box = ship.worldAABB();
            if (worldPos.x < box.minX() - 1 || worldPos.x > box.maxX() + 1
                || worldPos.y < box.minY() - 1 || worldPos.y > box.maxY() + 1
                || worldPos.z < box.minZ() - 1 || worldPos.z > box.maxZ() + 1) continue;
            Vector3d local = ship.worldToShip(new Vector3d(worldPos.x, worldPos.y, worldPos.z));
            BlockPos cell = BlockPos.containing(local.x, local.y, local.z);
            if (level.getBlockState(cell).isAir() && !level.getBlockState(cell.above()).isAir()) return cell;
        }
        return null;
    }

    /**
     * Whether a gravity block on a carriage in the flipped zone starts to fall (it then rises, see
     * {@code FallingBlockEntityUpsideDownMixin}).
     *
     * <ul>
     *   <li>One a player just placed falls up whenever the cell above is free.</li>
     *   <li>Any other block needs both cells free. A block resting on something (a room's sand floor)
     *       stays, and so does one resting against the cell above, which would otherwise drop, rise and
     *       land in the same place for ever.</li>
     * </ul>
     */
    public static boolean shipBlockFalls(boolean playerPlaced, boolean belowFree, boolean aboveFree) {
        return aboveFree && (playerPlaced || belowFree);
    }

    /**
     * True iff a falling-block entity at world-X {@code x} falls up. Evaluated on both sides so the
     * client animates the rise the server simulates. Entities are world-space (never plot-space), so no
     * ship guard is needed.
     */
    public static boolean isReversedEntity(Level level, int x) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        if (level instanceof ServerLevel server) return UpsideDownBand.isInBandOrEntryLead(server, x);
        return level.isClientSide() && clientBand.test(x);
    }

    /**
     * True iff gravity is suspended at {@code pos} because its chunk is still waiting for the deferred
     * upside-down mirror. The marker is only ever set on band / lead-in / exit-fade chunks, so its
     * presence alone is the gate.
     */
    public static boolean isFrozen(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        if (UpsideDownBand.startX(level) == UpsideDownBand.OFF) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.hasData(ModDataAttachments.NEEDS_UPSIDE_DOWN_MIRROR.get());
    }
}
