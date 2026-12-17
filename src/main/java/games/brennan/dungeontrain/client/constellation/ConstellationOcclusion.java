package games.brennan.dungeontrain.client.constellation;

import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.client.multiplayer.ClientLevel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Which blocks stand between the eye and a star of the constellation patch. Those blocks are hidden
 * whole: the patch shows through every pixel of them. Every other block draws as normal, even inside
 * the patch. A block is either in the way or not, never partway.
 *
 * <p>Rays run from the eye toward each drawn star (its centre and four points round its rim) for
 * {@link #REACH} blocks, or until they have gone through the skin of the first solid they meet
 * ({@link #goesOn}), through the main world and, carried into each nearby carriage's plot by the inverse
 * of its pose, through Sable carriages. A carriage block is kept in plot space and drawn later with the
 * carriage's render pose, so it stays on the moving train.</p>
 *
 * <p>Refreshed every {@link #INTERVAL_TICKS} ticks into an immutable list, the rays spread over those ticks
 * ({@link #tick}). Client thread only.</p>
 */
final class ConstellationOcclusion {

    /** How far along each ray blocks count. The patch is at sky distance; past this, nothing. */
    static final double REACH = 64.0;
    static final int INTERVAL_TICKS = 3;

    /** One hidden block: {@code subLevel} null for the main world, else that carriage's plot. */
    record Hidden(UUID subLevel, long pos) {}

    /** The widest a hidden block may push the patch's solid core, in radii. */
    static final float MAX_REACH = 2.4f;

    private static volatile List<Hidden> hidden = List.of();
    /** How far from the patch's centre, in radii, the hidden blocks reach: 0 with none. */
    private static volatile float reach;

    private ConstellationOcclusion() {}

    static List<Hidden> hidden() {
        return hidden;
    }

    static float reach() {
        return reach;
    }

    static void clear() {
        hidden = List.of();
        reach = 0f;
        slice = 0;
        cycle = null;
    }

    /** The directions this refresh casts, taken on its first tick; null between refreshes. */
    private static List<Vector3f> cycle;
    /** Which third of {@link #cycle} the next tick casts. */
    private static int slice;
    /** What this refresh has found so far: the world's blocks, then the carriages'. */
    private static Set<Hidden> worldFound, carriageFound;

    /**
     * Once a client tick while the patch is open. Each refresh takes {@link #INTERVAL_TICKS} ticks: the
     * first fetches the directions, each tick casts its share of them, and the last publishes everything
     * found at once, so the hidden set changes every {@link #INTERVAL_TICKS} ticks as before, never
     * partly. {@code body}: the player's box; blocks it is inside (a slab at head height, grass round the
     * feet) are not hidden and do not stop a ray.
     */
    static void tick(ClientLevel level, Vec3 eye, Supplier<List<Vector3f>> directions, AABB body) {
        if (cycle == null) {
            cycle = directions.get();
            worldFound = new LinkedHashSet<>();
            carriageFound = new LinkedHashSet<>();
        }
        int[] range = sliceOf(cycle.size(), slice, INTERVAL_TICKS);
        castAll(level, eye, cycle.subList(range[0], range[1]), body, worldFound, carriageFound);
        if (++slice < INTERVAL_TICKS) return;
        Set<Hidden> out = new LinkedHashSet<>(worldFound);
        out.addAll(carriageFound);
        hidden = List.copyOf(out);
        reach = reachOf(level, eye, hidden);
        slice = 0;
        cycle = null;
    }

    /** Indices {@code [from, to)} of slice {@code i} of {@code count} over {@code n} items: they tile {@code [0, n)}. */
    static int[] sliceOf(int n, int i, int count) {
        return new int[] {n * i / count, n * (i + 1) / count};
    }

    /** Casts {@code directions} from {@code eye} through the world and every nearby carriage. */
    static void castAll(ClientLevel level, Vec3 eye, List<Vector3f> directions, AABB body, Set<Hidden> world,
                        Set<Hidden> carriage) {
        if (directions.isEmpty()) return;
        WorldGrid grid = new WorldGrid(level);
        int[] bounds = grid.bounds(eye);
        if (bounds != null) { // else nothing within reach but air
            Ray ray = new Ray(body, grid, bounds, pos -> world.add(new Hidden(null, pos)));
            for (Vector3f d : directions) {
                // as Vec3.add: the end is eye + d * REACH, each axis summed the same way
                ray.cast(eye.x, eye.y, eye.z, eye.x + d.x * REACH, eye.y + d.y * REACH, eye.z + d.z * REACH);
            }
        }
        carriages(level, eye, directions, body, carriage);
    }

    /**
     * The farthest any corner of a hidden block lands from the patch's centre, in radii, seen from the
     * eye: the patch's solid core grows to this so every hidden block is covered before the rim fades.
     */
    private static float reachOf(ClientLevel level, Vec3 eye, List<Hidden> blocks) {
        if (blocks.isEmpty()) return 0f;
        Map<UUID, Pose3dc> poses = new HashMap<>();
        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container != null) {
            for (ClientSubLevel sub : container.getAllSubLevels()) {
                Pose3dc pose = sub.logicalPose();
                if (pose != null) poses.put(sub.getUniqueId(), pose);
            }
        }
        float max = 0f;
        Vector3d corner = new Vector3d();
        Vector3d world = new Vector3d();
        Vector3f dir = new Vector3f();
        for (Hidden h : blocks) {
            Pose3dc pose = h.subLevel() == null ? null : poses.get(h.subLevel());
            if (h.subLevel() != null && pose == null) continue;
            int bx = BlockPos.getX(h.pos()), by = BlockPos.getY(h.pos()), bz = BlockPos.getZ(h.pos());
            for (int c = 0; c < 8; c++) {
                corner.set(bx + (c & 1), by + ((c >> 1) & 1), bz + ((c >> 2) & 1));
                if (pose != null) pose.transformPosition(corner, world);
                else world.set(corner);
                dir.set((float) (world.x - eye.x), (float) (world.y - eye.y), (float) (world.z - eye.z));
                if (dir.lengthSquared() < 1.0e-6f) return MAX_REACH;
                float[] hit = ConstellationGeometry.hit(dir.normalize());
                float r = hit == null ? MAX_REACH : (float) Math.sqrt(hit[0] * hit[0] + hit[1] * hit[1]);
                if (r > max) max = r;
                if (max >= MAX_REACH) return MAX_REACH;
            }
        }
        return max;
    }

    private static void carriages(ClientLevel level, Vec3 eye, List<Vector3f> directions, AABB body, Set<Hidden> out) {
        ClientSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        AABB near = new AABB(eye, eye).inflate(REACH);
        Vector3d end = new Vector3d();
        for (ClientSubLevel sub : container.getAllSubLevels()) {
            BoundingBox3dc box = sub.boundingBox();
            if (box == null || !box.intersects(near)) continue;
            Pose3dc pose = sub.logicalPose();
            LevelPlot plot = sub.getPlot();
            if (pose == null || plot == null) continue;
            PlotGrid grid = new PlotGrid(plot);
            int[] bounds = grid.bounds();
            if (bounds == null) continue; // no blocks: nothing to hide
            Vector3d a = pose.transformPositionInverse(new Vector3d(eye.x, eye.y, eye.z));
            UUID id = sub.getUniqueId();
            Ray ray = new Ray(toPlot(pose, body), grid, bounds, pos -> out.add(new Hidden(id, pos)));
            for (Vector3f d : directions) {
                // the ray's end, carried into the plot (the same call on the same numbers as each ray once had)
                end.set(eye.x + d.x * REACH, eye.y + d.y * REACH, eye.z + d.z * REACH);
                pose.transformPositionInverse(end);
                ray.cast(a.x, a.y, a.z, end.x, end.y, end.z);
            }
        }
    }

    /** A cell holds no chunk (carriage plots only): the ray goes on, nothing there. */
    static final int UNLOADED = -1;
    /** The cell's block is in the way ({@link #blocks}). */
    static final int BLOCKS = 1;
    /** The cell's block is a full opaque cube ({@link #opaque}). */
    static final int OPAQUE = 2;

    /** What a ray meets at each cell: {@link #UNLOADED}, or {@link #BLOCKS} / {@link #OPAQUE} bits (0: air). */
    interface Grid extends Cells {
        int flags(int x, int y, int z);

        @Override
        default boolean opaqueAt(int x, int y, int z) {
            int f = flags(x, y, z);
            return f > 0 && (f & OPAQUE) != 0;
        }
    }

    /** One hidden cell, packed as {@link BlockPos#asLong}. */
    @FunctionalInterface
    interface Hit {
        void at(long pos);
    }

    /**
     * One ray {@code from -> to} through {@code grid}: each cell in the way goes to {@code hit}, the walk
     * following {@link #goesOn}. {@code bounds} ({@code minX, minY, minZ, maxX, maxY, maxZ}, cells,
     * inclusive), when given, holds every non-air cell of the grid: a ray that misses it is not walked,
     * and one that leaves it stops there. Neither changes what is hit: outside the bounds every cell is
     * air or unloaded, the ray has met no solid before entering (so it goes on, hiding nothing), and the
     * cells of a straight walk move one way per axis, so once out it never comes back in.
     */
    static void cast(Vec3 from, Vec3 to, AABB body, Grid grid, int[] bounds, Hit hit) {
        new Ray(body, grid, bounds, hit).cast(from.x, from.y, from.z, to.x, to.y, to.z);
    }

    /**
     * {@link #cast} for many rays through one grid, reusing its own state from ray to ray: thousands of
     * rays a refresh, so nothing is allocated per ray.
     */
    static final class Ray implements Visit {
        private final AABB body;
        private final Grid grid;
        private final int[] bounds;
        private final Hit hit;
        private final boolean[] inSolid = new boolean[1];
        private boolean entered;
        private final int[] cell = new int[3], last = new int[3];
        private final double[] span = new double[2];

        Ray(AABB body, Grid grid, int[] bounds, Hit hit) {
            this.body = body;
            this.grid = grid;
            this.bounds = bounds;
            this.hit = hit;
        }

        void cast(double fx, double fy, double fz, double tx, double ty, double tz) {
            if (bounds != null && !touches(fx, fy, fz, tx, ty, tz, bounds, span)) return;
            inSolid[0] = false;
            entered = false;
            walk(fx, fy, fz, tx, ty, tz, cell, last, this);
        }

        @Override
        public boolean at(int[] c) {
            if (bounds != null) {
                if (!within(c, bounds)) return !entered;
                entered = true;
            }
            int f = grid.flags(c[0], c[1], c[2]);
            if (f == UNLOADED) return true;
            if (f == 0 && !inSolid[0]) return true; // open air before any solid: on, as goesOn would say
            if (inside(body, c)) return true; // the player is in it: not in the way
            if ((f & BLOCKS) != 0) hit.at(BlockPos.asLong(c[0], c[1], c[2]));
            return goesOn((f & OPAQUE) != 0, c, grid, inSolid);
        }
    }

    private static boolean within(int[] c, int[] b) {
        return c[0] >= b[0] && c[0] <= b[3] && c[1] >= b[1] && c[1] <= b[4] && c[2] >= b[2] && c[2] <= b[5];
    }

    /** Does the segment pass within a block of {@code bounds}? (Slab test; the margin covers rounding.) */
    static boolean touches(Vec3 from, Vec3 to, int[] b) {
        return touches(from.x, from.y, from.z, to.x, to.y, to.z, b, new double[2]);
    }

    /** {@link #touches(Vec3, Vec3, int[])} on bare coordinates, {@code span} the caller's scratch pair. */
    static boolean touches(double fx, double fy, double fz, double tx, double ty, double tz, int[] b, double[] span) {
        span[0] = 0.0;
        span[1] = 1.0;
        return slab(fx, tx - fx, b[0], b[3], span) && slab(fy, ty - fy, b[1], b[4], span)
            && slab(fz, tz - fz, b[2], b[5], span);
    }

    private static boolean slab(double o, double d, int min, int max, double[] span) {
        double lo = min - 1.0, hi = max + 2.0;
        if (Math.abs(d) < 1.0e-12) return o >= lo && o <= hi;
        double ta = (lo - o) / d, tb = (hi - o) / d;
        if (ta > tb) { double t = ta; ta = tb; tb = t; }
        span[0] = Math.max(span[0], ta);
        span[1] = Math.min(span[1], tb);
        return span[0] <= span[1];
    }

    /** {@link #BLOCKS} / {@link #OPAQUE} bits of {@code state} at {@code pos}. */
    private static int flagsOf(BlockState state, net.minecraft.world.level.BlockGetter getter, BlockPos pos) {
        if (state.isAir()) return 0;
        return (blocks(state, getter, pos) ? BLOCKS : 0) | (opaque(state, getter, pos) ? OPAQUE : 0);
    }

    /** {@code chunk}'s state at a cell, 0-bits fast for an all-air section; as {@link LevelChunk#getBlockState}. */
    private static BlockState stateIn(LevelChunk chunk, int x, int y, int z) {
        int index = chunk.getSectionIndex(y);
        LevelChunkSection[] sections = chunk.getSections();
        if (index < 0 || index >= sections.length) return null;
        LevelChunkSection section = sections[index];
        if (section == null || section.hasOnlyAir()) return null;
        return section.getBlockState(x & 15, y & 15, z & 15);
    }

    /**
     * The main world, cell by cell, as {@code level.getBlockState} sees it, but with the chunk kept
     * between cells and an all-air section answered without a lookup.
     */
    private static final class WorldGrid implements Grid {
        private final ClientLevel level;
        private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
        private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        private long lastKey = Long.MIN_VALUE;
        private LevelChunk last;

        WorldGrid(ClientLevel level) {
            this.level = level;
        }

        @Override
        public int flags(int x, int y, int z) {
            if (level.isOutsideBuildHeight(y)) return 0; // void air
            long key = ChunkPos.asLong(x >> 4, z >> 4);
            if (key != lastKey) {
                LevelChunk chunk = chunks.get(key);
                if (chunk == null) {
                    chunk = level.getChunk(x >> 4, z >> 4);
                    chunks.put(key, chunk);
                }
                last = chunk;
                lastKey = key;
            }
            if (last instanceof EmptyLevelChunk) return 0; // not loaded: void air
            BlockState state = stateIn(last, x, y, z);
            return state == null ? 0 : flagsOf(state, level, probe.set(x, y, z));
        }

        /**
         * Every cell a ray from {@code eye} can reach, cut off above at the top of the highest section
         * holding a block: everything above is air. Null with no block within reach at all.
         */
        int[] bounds(Vec3 eye) {
            int r = (int) Math.ceil(REACH) + 2;
            int cx0 = floor(eye.x - r) >> 4, cx1 = floor(eye.x + r) >> 4;
            int cz0 = floor(eye.z - r) >> 4, cz1 = floor(eye.z + r) >> 4;
            int top = Integer.MIN_VALUE;
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int cz = cz0; cz <= cz1; cz++) {
                    LevelChunk chunk = level.getChunk(cx, cz);
                    if (chunk instanceof EmptyLevelChunk) continue;
                    chunks.put(ChunkPos.asLong(cx, cz), chunk);
                    LevelChunkSection[] sections = chunk.getSections();
                    for (int i = sections.length - 1; i >= 0; i--) {
                        if (sections[i] == null || sections[i].hasOnlyAir()) continue;
                        top = Math.max(top, SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i)) + 15);
                        break;
                    }
                }
            }
            if (top == Integer.MIN_VALUE) return null;
            return new int[] {cx0 << 4, level.getMinBuildHeight(), cz0 << 4, (cx1 << 4) + 15, top, (cz1 << 4) + 15};
        }
    }

    /** A carriage's plot, cell by cell: its loaded chunks only, the rest {@link #UNLOADED}. */
    private static final class PlotGrid implements Grid {
        private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
        private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        private long lastKey = Long.MIN_VALUE;
        private LevelChunk last;

        PlotGrid(LevelPlot plot) {
            for (PlotChunkHolder holder : plot.getLoadedChunks()) {
                LevelChunk chunk = holder.getChunk();
                if (chunk != null) chunks.put(chunk.getPos().toLong(), chunk);
            }
        }

        @Override
        public int flags(int x, int y, int z) {
            long key = ChunkPos.asLong(x >> 4, z >> 4);
            if (key != lastKey) {
                last = chunks.get(key);
                lastKey = key;
            }
            if (last == null) return UNLOADED;
            BlockState state = stateIn(last, x, y, z);
            return state == null ? 0 : flagsOf(state, last, probe.set(x, y, z));
        }

        /** Cells of every section holding a block, or null with none. */
        int[] bounds() {
            int[] b = null;
            for (LevelChunk chunk : chunks.values()) {
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    if (sections[i] == null || sections[i].hasOnlyAir()) continue;
                    int x = chunk.getPos().getMinBlockX(), z = chunk.getPos().getMinBlockZ();
                    int y = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                    if (b == null) b = new int[] {x, y, z, x + 15, y + 15, z + 15};
                    else b = new int[] {Math.min(b[0], x), Math.min(b[1], y), Math.min(b[2], z),
                        Math.max(b[3], x + 15), Math.max(b[4], y + 15), Math.max(b[5], z + 15)};
                }
            }
            return b;
        }
    }

    /** Does {@code body} overlap the block cell {@code c}? */
    static boolean inside(AABB body, int[] c) {
        return body != null && body.maxX > c[0] && body.minX < c[0] + 1 && body.maxY > c[1] && body.minY < c[1] + 1
            && body.maxZ > c[2] && body.minZ < c[2] + 1;
    }

    /** {@code body} carried into a carriage's plot: the bounds of its eight corners (carriages don't roll). */
    private static AABB toPlot(Pose3dc pose, AABB body) {
        if (body == null) return null;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        Vector3d p = new Vector3d();
        for (int c = 0; c < 8; c++) {
            p.set((c & 1) == 0 ? body.minX : body.maxX, (c & 2) == 0 ? body.minY : body.maxY,
                (c & 4) == 0 ? body.minZ : body.maxZ);
            pose.transformPositionInverse(p);
            minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x);
            minY = Math.min(minY, p.y); maxY = Math.max(maxY, p.y);
            minZ = Math.min(minZ, p.z); maxZ = Math.max(maxZ, p.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Anything with a shape counts: solid blocks, glass, leaves, slabs. Not air, fluids or the patch's own blocks. */
    private static boolean blocks(BlockState state, net.minecraft.world.level.BlockGetter getter, BlockPos pos) {
        if (state.isAir() || games.brennan.dungeontrain.perks.block.ConstellationBlocks.isLive(state)) return false;
        return !state.getShape(getter, pos).isEmpty();
    }

    /**
     * A full opaque cube: nothing behind it shows through. Glass, leaves, slabs and the patch's own
     * blocks are not.
     */
    static boolean opaque(BlockState state, net.minecraft.world.level.BlockGetter getter, BlockPos pos) {
        return !games.brennan.dungeontrain.perks.block.ConstellationBlocks.isLive(state) && state.isSolidRender(getter, pos);
    }

    /** Whether the cell at {@code (x, y, z)} is {@link #opaque}. */
    @FunctionalInterface
    interface Cells {
        boolean opaqueAt(int x, int y, int z);
    }

    /**
     * Does a ray go on past {@code cell}? Always, up to its first full opaque block. From there, only
     * along the solid's outer skin: it stops at the first cell that is open (it has come out of the
     * solid, and what lies past is behind it) or buried on all six sides (it has gone into the solid,
     * where nothing shows). Skin blocks it passes on the way can still show beside the block it went in
     * by, so they are hidden too; nothing deeper is walked. {@code inSolid}: one per ray, set once the
     * ray reaches its first full opaque block.
     */
    static boolean goesOn(boolean opaque, int[] cell, Cells cells, boolean[] inSolid) {
        if (!inSolid[0]) {
            inSolid[0] = opaque;
            return true;
        }
        return opaque && !buried(cell, cells);
    }

    /** Are all six cells round {@code c} {@link #opaque}? */
    static boolean buried(int[] c, Cells cells) {
        int x = c[0], y = c[1], z = c[2];
        return cells.opaqueAt(x + 1, y, z) && cells.opaqueAt(x - 1, y, z) && cells.opaqueAt(x, y + 1, z)
            && cells.opaqueAt(x, y - 1, z) && cells.opaqueAt(x, y, z + 1) && cells.opaqueAt(x, y, z - 1);
    }

    /**
     * Every block cell the segment {@code from -> to} passes through, in order (Amanatides and Woo's
     * voxel walk), until the visitor says stop. The visitor gets {@code {x, y, z}} (the array is
     * reused) and returns whether to carry on.
     */
    static void walk(Vec3 from, Vec3 to, Visit visit) {
        walk(from.x, from.y, from.z, to.x, to.y, to.z, new int[3], new int[3], visit);
    }

    /** {@link #walk(Vec3, Vec3, Visit)} on bare coordinates, with the caller's {@code cell} and {@code last} arrays. */
    static void walk(double fx, double fy, double fz, double tx, double ty, double tz, int[] cell, int[] last,
                     Visit visit) {
        cell[0] = floor(fx);
        cell[1] = floor(fy);
        cell[2] = floor(fz);
        last[0] = floor(tx);
        last[1] = floor(ty);
        last[2] = floor(tz);
        double dx = tx - fx, dy = ty - fy, dz = tz - fz;
        int sx = (int) Math.signum(dx), sy = (int) Math.signum(dy), sz = (int) Math.signum(dz);
        double tdx = dx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
        double tdy = dy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
        double tdz = dz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
        double tmx = dx == 0 ? Double.MAX_VALUE : tdx * (sx > 0 ? cell[0] + 1 - fx : fx - cell[0]);
        double tmy = dy == 0 ? Double.MAX_VALUE : tdy * (sy > 0 ? cell[1] + 1 - fy : fy - cell[1]);
        double tmz = dz == 0 ? Double.MAX_VALUE : tdz * (sz > 0 ? cell[2] + 1 - fz : fz - cell[2]);
        int guard = 4 * (int) Math.ceil(Math.abs(dx) + Math.abs(dy) + Math.abs(dz)) + 4;
        while (guard-- > 0) {
            if (!visit.at(cell)) return;
            if (cell[0] == last[0] && cell[1] == last[1] && cell[2] == last[2]) return;
            if (tmx < tmy && tmx < tmz) {
                if (tmx > 1) return;
                cell[0] += sx;
                tmx += tdx;
            } else if (tmy < tmz) {
                if (tmy > 1) return;
                cell[1] += sy;
                tmy += tdy;
            } else {
                if (tmz > 1) return;
                cell[2] += sz;
                tmz += tdz;
            }
        }
    }

    /** One cell of a walk: return false to stop the walk there. */
    @FunctionalInterface
    interface Visit {
        boolean at(int[] cell);
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    /** Unit tests: the walk as a list. */
    static List<int[]> cells(Vec3 from, Vec3 to) {
        List<int[]> out = new ArrayList<>();
        walk(from, to, c -> {
            out.add(c.clone());
            return true;
        });
        return out;
    }
}
