package games.brennan.dungeontrain.portal;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The live portal corridors, published each tick by
 * {@code games.brennan.dungeontrain.event.PortalCarriageEvents} and read by {@link PortalEditMirror}.
 *
 * <p>Exists so a block change can be resolved to a corridor without re-deriving the train's geometry.
 * The mirror is called from inside Sable's per-block-change hook, on the hot path of every block
 * change in any sub-level, so it has to answer "is this in a portal corridor?" with a map lookup and
 * a bounds check rather than by walking groups and ship AABBs.</p>
 *
 * <p>Two coordinate spaces, deliberately kept apart in the type: a carriage's blocks live in its
 * sub-level plot at shipyard coordinates, while its twin's are ordinary world blocks.</p>
 */
public final class PortalPairIndex {

    /**
     * One live corridor pairing.
     *
     * <p>Holds the {@link LevelPlot} for identity matching (the Sable hook already has it in hand for
     * the changed chunk) and the {@link ManagedShip} for coordinate work.</p>
     *
     * <p><b>Every plot↔world conversion goes through the ship's own transform, one point at a time.</b>
     * An earlier version precomputed the corridor's plot origin once and did plain subtraction, which
     * silently assumed the plot's axes run the same way as the world's. When a ship's pose flips an
     * axis that assumption reflects every mirrored edit onto the opposite side of the corridor — a
     * block broken on the left wall vanishing from the right. Asking the ship to convert each point
     * costs a few multiplications and cannot be wrong about orientation.</p>
     *
     * @param carriageIndex this corridor's index along the track — the same key the entry is
     *                      published under. Carried in the record as well so a caller holding only
     *                      an entry can name the corridor: {@link PortalSever} is reached from the
     *                      block-change hook, which has a position and nothing else, and severing is
     *                      recorded per carriage index
     * @param plot          the carriage's sub-level plot, where its blocks actually live
     * @param ship          the carriage, for {@code worldToShip} / {@code shipToWorld}
     * @param carriageWorld the corridor's origin in WORLD space, read live from the ship's AABB
     * @param twinOrigin    the twin corridor's origin in world space
     * @param dims          carriage dims, which bound both corridors
     * @param kind          this pair's corridor shape, which together with {@code dims} is what
     *                      actually bounds them — see {@link PortalCorridorSize}
     * @param frames        the same pairing as a frame mapping, for code that needs to convert
     *                      <i>positions</i> between the copies rather than block cells — see
     *                      {@link PortalPuppetAttack}, which measures an attacker's reach to a target
     *                      in the other corridor and can only do that through the mirror
     */
    public record Entry(int carriageIndex, LevelPlot plot, ManagedShip ship, Vec3 carriageWorld,
                        BlockPos twinOrigin, CarriageDims dims, PortalCorridorKind kind,
                        PortalFrames frames) {

        /** Local cell of a shipyard position, or {@code null} if it falls outside the corridor. */
        public int[] localOfPlot(int x, int y, int z) {
            Vector3d world = ship.shipToWorld(new Vector3d(x + 0.5, y + 0.5, z + 0.5));
            return localOf(
                Mth.floor(world.x - carriageWorld.x),
                Mth.floor(world.y - carriageWorld.y),
                Mth.floor(world.z - carriageWorld.z));
        }

        /** Local cell of a world position, or {@code null} if it falls outside the twin. */
        public int[] localOfTwin(BlockPos pos) {
            return localOf(pos.getX() - twinOrigin.getX(), pos.getY() - twinOrigin.getY(),
                pos.getZ() - twinOrigin.getZ());
        }

        private int[] localOf(int dx, int dy, int dz) {
            // The corridor's length, not the carriage's — a corridor runs past its own slot into the
            // cart (PortalCorridorSize), and bounding this at dims.length() would call the last few
            // blocks of every corridor "outside", so nothing standing there would be mirrored.
            if (dx < 0 || dy < 0 || dz < 0
                || dx >= PortalCorridorSize.corridorLength(dims, kind)
                || dy >= dims.height() || dz >= dims.width()) {
                return null;
            }
            return new int[] {dx, dy, dz};
        }

        /** The shipyard position of a local cell, via the ship's transform rather than an assumed axis. */
        public BlockPos plotPosOf(int[] local) {
            return PortalPairIndex.plotPosOf(ship, carriageWorld, local);
        }

        public BlockPos twinPosOf(int[] local) {
            return twinOrigin.offset(local[0], local[1], local[2]);
        }
    }

    /**
     * The shipyard position of a corridor-local cell, for a corridor whose origin in world space is
     * {@code carriageWorld} and whose blocks live in {@code ship}'s plot.
     *
     * <p>The static form of {@link Entry#plotPosOf}, for a caller that has no published entry to
     * hand — a corridor whose swap was refused before a pairing ever existed still has a plate to
     * open ({@code PortalSever.openCentreWall}). Not bounds-checked, deliberately: the centre-wall
     * cells it is asked about sit outside the corridor's own box (see
     * {@link PortalCentreWall#doorwayCellsFromCorridor}).</p>
     */
    public static BlockPos plotPosOf(ManagedShip ship, Vec3 carriageWorld, int[] local) {
        Vector3d ship3 = ship.worldToShip(new Vector3d(
            carriageWorld.x + local[0] + 0.5,
            carriageWorld.y + local[1] + 0.5,
            carriageWorld.z + local[2] + 0.5));
        return BlockPos.containing(ship3.x, ship3.y, ship3.z);
    }

    /** Carriage index → its live pairing. Written on the server thread, read from the Sable hook. */
    private static final Map<Integer, Entry> ENTRIES = new ConcurrentHashMap<>();

    /**
     * The sweep generation each entry was last published in. An entry holds the carriage's
     * {@link LevelPlot} — every chunk of the carriage — so one that stops being republished must
     * leave, or every portal carriage the train ever passed stays on the heap.
     */
    private static final Map<Integer, Long> PUBLISHED_IN = new ConcurrentHashMap<>();
    private static long generation;

    private PortalPairIndex() {}

    public static void publish(int carriageIndex, Entry entry) {
        ENTRIES.put(carriageIndex, entry);
        PUBLISHED_IN.put(carriageIndex, generation);
    }

    /**
     * Close the current publishing generation: drop every entry that was not republished since the
     * previous sweep, then open the next one. The tick walk republishes each live corridor every
     * tick, so an entry missing from a whole generation belongs to a carriage that is no longer
     * being walked — culled, or rolled away from. Returns how many were dropped.
     */
    public static int sweep() {
        long current = generation;
        int dropped = 0;
        for (Map.Entry<Integer, Long> stamp : PUBLISHED_IN.entrySet()) {
            if (stamp.getValue() != current) {
                ENTRIES.remove(stamp.getKey());
                PUBLISHED_IN.remove(stamp.getKey());
                dropped++;
            }
        }
        generation++;
        return dropped;
    }

    public static void forget(int carriageIndex) {
        ENTRIES.remove(carriageIndex);
        PUBLISHED_IN.remove(carriageIndex);
    }

    public static void clear() {
        ENTRIES.clear();
        PUBLISHED_IN.clear();
    }

    /** How many pairings are published — diagnostics and tests. */
    public static int size() {
        return ENTRIES.size();
    }

    public static boolean isEmpty() {
        return ENTRIES.isEmpty();
    }

    /** The live pairing of the corridor at this carriage index, or {@code null}. */
    public static Entry get(int carriageIndex) {
        return ENTRIES.get(carriageIndex);
    }

    /** Every live pairing, for callers that have to test a position against all of them. */
    public static Iterable<Entry> all() {
        return ENTRIES.values();
    }

    /** The corridor containing this shipyard position in the given plot, or {@code null}. */
    public static Entry findByPlotPos(LevelPlot plot, int x, int y, int z) {
        for (Entry entry : ENTRIES.values()) {
            if (entry.plot() != plot) continue;
            if (entry.localOfPlot(x, y, z) != null) return entry;
        }
        return null;
    }

    /** The twin corridor containing this world position, or {@code null}. */
    public static Entry findByTwinPos(BlockPos pos) {
        for (Entry entry : ENTRIES.values()) {
            if (entry.localOfTwin(pos) != null) return entry;
        }
        return null;
    }

    /**
     * Is this position a cell of a live corridor — either copy?
     *
     * <p>The two lookups above each know one coordinate space; this asks both from a single
     * {@link BlockPos}, which is what an event handler has. A carriage's blocks are at shipyard
     * coordinates <i>within this same level</i>, so the position alone cannot say which space it is
     * in: the plot is resolved from the position's chunk the way {@code SableBlockChangeGuardMixin}
     * does, and a null plot means an ordinary world chunk, which is the twin's case.</p>
     *
     * <p>Callers sit on block-placement paths, so the empty check comes first: a world with no live
     * portal pays one field read.</p>
     */
    public static boolean isCorridorCell(ServerLevel level, BlockPos pos) {
        if (ENTRIES.isEmpty()) return false;
        if (findByTwinPos(pos) != null) return true;

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return false;
        ChunkPos cpos = new ChunkPos(pos);
        if (container.getChunkHolder(cpos) == null) return false;
        LevelPlot plot = container.getPlot(cpos);
        if (plot == null) return false;

        return findByPlotPos(plot, pos.getX(), pos.getY(), pos.getZ()) != null;
    }
}
