package games.brennan.dungeontrain.portal.chunkframe;

import games.brennan.dungeontrain.editor.VariantDoc;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dressing a dimensional carriage room in its frame ({@link ChunkFrame}).
 *
 * <p>One rule for both regions: <b>a frame's blocks are written, its air is not</b>. In the shell
 * that leaves the lock skin (the skybox) wherever the author left the frame open, so no frame can
 * open a way out into the basement; inside the room it leaves the sampled terrain, so a frame can be
 * a colonnade with a hillside between the columns, or fill the room as deep as the author likes.</p>
 *
 * <p>The pair's corridors and plugs are skipped ({@code corridorMask} without the seal planes), so
 * the frame is stamped whole and each corridor keeps its own blocks where it passes through — the
 * doorway is cut wherever the corridor lands. The doorway's two cells are re-opened afterwards by
 * {@code PortalChunkDimension.openDoorway}, as for an unframed room.</p>
 */
public final class ChunkFramePlacer {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Salt so a room's frame roll is not any other roll taken on the same pair. */
    private static final long FRAME_SALT = 0x5DEECE66DL;

    /** Rooms already warned about, so an unloadable frame is said once, not on every write. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private ChunkFramePlacer() {}

    /** Forget the per-session warnings — a new world may have the missing frames. */
    /** A frame's gate as selection reads it: its Stage's when it links one, else its own. */
    static games.brennan.dungeontrain.template.TemplateGate effectiveGate(ChunkFrameMeta meta) {
        return meta.stageId() == null ? meta.gate()
            : games.brennan.dungeontrain.editor.StageStore.effectiveGate(meta.gate(), meta.stageId());
    }

    public static void clear() {
        WARNED.clear();
        PLANNED.clear();
        FORCED.clear();
        SALTS.clear();
    }

    /** The frame a pair's room is dressed in: its template and its variant sidecar. */
    public record Picked(String name, ChunkFrameTemplate template, VariantDoc variants) {}

    /**
     * Frames forced onto particular pairs — what Test the Carriage uses to show one frame on a
     * chunk dimension it picked, whatever the frames' own selection says. Pair-keyed, cleared with
     * the world.
     */
    private static final java.util.Map<Integer, String> FORCED = new ConcurrentHashMap<>();

    /** Dress pair {@code pairKey} in {@code frameName} (or its normal pick when null). */
    public static void force(int pairKey, String frameName) {
        if (frameName == null) FORCED.remove(pairKey); else FORCED.put(pairKey, frameName);
    }

    /** The frame forced onto {@code pairKey}, or null — what tells a reseed it is in a frame test. */
    public static String forced(int pairKey) {
        return FORCED.get(pairKey);
    }

    /**
     * Test the Carriage's reseed of the frame alone: a salt folded into the pair's frame roll, kept
     * apart from the room's own so the frame and the room it dresses can be re-rolled separately.
     * Absent (zero) is the roll every pair makes in play.
     */
    private static final java.util.Map<Integer, Integer> SALTS = new ConcurrentHashMap<>();

    /** Set {@code pairKey}'s frame salt; zero drops it back to the unsalted roll. */
    public static void salt(int pairKey, int salt) {
        if (salt == 0) SALTS.remove(pairKey); else SALTS.put(pairKey, salt);
    }

    /**
     * The index {@code roomName}'s frame at {@code pairKey} rolls on — its pick among frames and its
     * block variants. Unsalted it is the room's own base variant index, a pure function of the pair.
     */
    public static int rollIndex(String roomName, int pairKey) {
        Integer salt = SALTS.get(pairKey);
        return salt == null
            ? java.util.Objects.hash(roomName.hashCode(), pairKey)
            : java.util.Objects.hash(roomName.hashCode(), pairKey, salt);
    }

    /**
     * {@code roomName}'s frame for pair {@code pairKey}, or empty when no frame dresses it.
     *
     * <p>The candidates are every frame that fits the room ({@link ChunkFrame#sizeForRoom}) and whose
     * {@link ChunkFrameMeta} names this room (or every room),
     * picked by their weights on {@code rollIndex} — the room's variant index, fixed for a live pair
     * so a room keeps its frame every time it is re-stamped, and salted by a test's reseed.</p>
     */
    public static Optional<Picked> frameFor(ServerLevel level, String roomName, int pairKey, int rollIndex) {
        return frameFor(level, roomName, pairKey, rollIndex, null);
    }

    /**
     * {@link #frameFor} among the frames whose spawn gate admits {@code gateCtx} (null: every frame).
     * A frame already chosen for this pair at plan time ({@link #plannedFrame}) is the answer when the
     * room and roll still match, so the frame that decided the enclosure is the frame that dresses it.
     */
    public static Optional<Picked> frameFor(ServerLevel level, String roomName, int pairKey, int rollIndex,
                                            games.brennan.dungeontrain.template.GateContext gateCtx) {
        Vec3i frameSize = ChunkFrame.sizeForRoom(roomName);
        String name = FORCED.get(pairKey);
        if (name == null) {
            Planned planned = PLANNED.get(pairKey);
            name = planned != null && planned.matches(roomName, rollIndex)
                ? planned.frame()
                : pick(roomName, frameSize, level.getSeed() ^ FRAME_SALT ^ ((long) rollIndex << 20), gateCtx);
        }
        if (name == null || name.isEmpty()) return Optional.empty();
        // A forced frame is a test's choice, and still has to fit the room it dresses.
        if (!ChunkFrameStore.sizeOf(name).equals(frameSize)) {
            if (WARNED.add(roomName + "/" + name + "/size")) {
                LOGGER.warn("[DungeonTrain] Chunk frame '{}' does not fit room {}; it stays unframed", name, roomName);
            }
            return Optional.empty();
        }
        Optional<ChunkFrameTemplate> template = ChunkFrameStore.get(level, name);
        if (template.isEmpty()) {
            if (WARNED.add(roomName + "/" + name)) {
                LOGGER.warn("[DungeonTrain] Chunk room {} picked frame '{}', which does not load; it stays unframed",
                    roomName, name);
            }
            return Optional.empty();
        }
        return Optional.of(new Picked(name, template.get(), ChunkFrameVariants.loadFor(name)));
    }

    /**
     * How the frame {@code roomName} gets at {@code pairKey} encloses it — the same pick
     * {@link #frameFor} makes (the forced frame first, then the weighted roll), read from the frames'
     * meta alone so it is cheap enough for plan time. {@link ChunkFrameDimension#BEDROCK} when no
     * frame dresses the room.
     */
    public static ChunkFrameDimension dimensionFor(ServerLevel level, String roomName, int pairKey) {
        return dimensionFor(level, roomName, pairKey, null);
    }

    /**
     * {@link #dimensionFor} for a pair planned in {@code gateCtx}: the frame is picked among those
     * whose gate admits it, and remembered for the pair ({@link #plannedFrame}) so the later dress
     * places that same frame.
     */
    public static ChunkFrameDimension dimensionFor(ServerLevel level, String roomName, int pairKey,
                                                   games.brennan.dungeontrain.template.GateContext gateCtx) {
        return planFor(level, roomName, pairKey, gateCtx).meta().dimension();
    }

    /**
     * The frame a pair planned in {@code gateCtx} is dressed in — its name ({@code null} for none) and
     * its meta ({@link ChunkFrameMeta#DEFAULT} for none, or one that could not be read). The pick
     * {@link #dimensionFor} makes, with everything else plan time needs from the frame alongside it:
     * an Endless open frame's door distance and the ground its plain is laid in.
     */
    public static FramePlan planFor(ServerLevel level, String roomName, int pairKey,
                                    games.brennan.dungeontrain.template.GateContext gateCtx) {
        try {
            String name = FORCED.get(pairKey);
            if (name == null) name = plannedFrame(level, roomName, pairKey, gateCtx);
            if (name == null || name.isEmpty()) return FramePlan.NONE;
            return new FramePlan(name, ChunkFrameMetaStore.get(name));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not read the frame dimension for room {}: {}", roomName, e.toString());
            return FramePlan.NONE;
        }
    }

    /**
     * The frame {@code pairKey} was planned (or forced) with this session, or null when none is known.
     * What a stamp reads the planned frame's ground from — the pick is already made by then.
     */
    public static String plannedName(int pairKey) {
        String forced = FORCED.get(pairKey);
        if (forced != null) return forced.isEmpty() ? null : forced;
        Planned planned = PLANNED.get(pairKey);
        return planned == null || planned.frame().isEmpty() ? null : planned.frame();
    }

    /** See {@link #planFor}. {@code name} is null when no frame dresses the room. */
    public record FramePlan(String name, ChunkFrameMeta meta) {
        public static final FramePlan NONE = new FramePlan(null, ChunkFrameMeta.DEFAULT);
    }

    /** A frame chosen for a pair at plan time: the room and roll it was chosen for, and the frame ("" for none). */
    record Planned(String room, int rollIndex, String frame) {
        boolean matches(String roomName, int roll) {
            return java.util.Objects.equals(room, roomName) && rollIndex == roll;
        }
    }

    /** Frames chosen at plan time, by pair — so the dress places the frame the plan enclosed the room for. */
    private static final java.util.Map<Integer, Planned> PLANNED = new ConcurrentHashMap<>();

    /**
     * Pick {@code roomName}'s frame for {@code pairKey} in {@code gateCtx} and remember it. Returns the
     * frame name, or "" when no frame's gate admits the pair.
     */
    public static String plannedFrame(ServerLevel level, String roomName, int pairKey,
                                      games.brennan.dungeontrain.template.GateContext gateCtx) {
        int roll = rollIndex(roomName, pairKey);
        String name = pick(roomName, ChunkFrame.sizeForRoom(roomName),
            level.getSeed() ^ FRAME_SALT ^ ((long) roll << 20), gateCtx);
        String frame = name == null ? "" : name;
        PLANNED.put(pairKey, new Planned(roomName, roll, frame));
        return frame;
    }

    /**
     * Read every frame that could dress {@code roomName} into its cache, off the server thread.
     *
     * <p>A frame's sidecar runs to megabytes, and the first stamp to ask for it would otherwise parse
     * it inside the tick. Called from the sampler ahead of the room's ground, and a pair cannot be
     * planned until the ground lands, so the stamp finds these already cached. A failure here costs
     * only that: the stamp reads the frame itself, as it would have anyway.</p>
     */
    public static void preload(ServerLevel level, String roomName) {
        try {
            Vec3i frameSize = ChunkFrame.sizeForRoom(roomName);
            for (String name : ChunkFrameRegistry.names()) {
                if (!ChunkFrameMetaStore.get(name).appliesTo(roomName)) continue;
                if (!ChunkFrameStore.sizeOf(name).equals(frameSize)) continue;
                ChunkFrameStore.get(level, name);
                ChunkFrameVariants.loadFor(name);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not preload the chunk frames for room {}: {}", roomName, e.toString());
        }
    }

    /**
     * The frame {@code seed} lands on among those that dress {@code roomName} and are
     * {@code frameSize} — the size that fits the room — or null.
     */
    static String pick(String roomName, Vec3i frameSize, long seed) {
        return pick(roomName, frameSize, seed, null);
    }

    /** {@link #pick} among the frames whose gate admits {@code gateCtx} (null: no gating). */
    static String pick(String roomName, Vec3i frameSize, long seed,
                       games.brennan.dungeontrain.template.GateContext gateCtx) {
        java.util.List<String> fitting = new java.util.ArrayList<>();
        for (String name : ChunkFrameRegistry.names()) {
            if (ChunkFrameStore.sizeOf(name).equals(frameSize)) fitting.add(name);
        }
        return pickAmong(fitting, ChunkFrameMetaStore::get, roomName, seed, gateCtx);
    }

    /**
     * The weighted pick itself, over {@code frameNames} with their meta from {@code metaOf} — pure, so a
     * test can run it without the registry. A frame is a candidate when it dresses {@code roomName} and,
     * given a context, its effective gate (its own, or its Stage's) admits it.
     */
    static String pickAmong(java.util.List<String> frameNames,
                            java.util.function.Function<String, ChunkFrameMeta> metaOf, String roomName,
                            long seed, games.brennan.dungeontrain.template.GateContext gateCtx) {
        java.util.List<String> names = new java.util.ArrayList<>();
        java.util.List<Integer> weights = new java.util.ArrayList<>();
        int total = 0;
        for (String name : frameNames) {
            ChunkFrameMeta meta = metaOf.apply(name);
            if (!meta.appliesTo(roomName)) continue;
            if (gateCtx != null && !gateCtx.allows(effectiveGate(meta))) continue;
            names.add(name);
            weights.add(meta.weight());
            total += meta.weight();
        }
        if (total == 0) return null;
        long mixed = seed * 0x9E3779B97F4A7C15L;
        int roll = (int) Math.floorMod(mixed ^ (mixed >>> 31), (long) total);
        for (int i = 0; i < names.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) return names.get(i);
        }
        return names.get(names.size() - 1);
    }

    /**
     * Write {@code picked} around and into the room at {@code roomOrigin}.
     *
     * <p>A cell with block variants rolls one on {@code rollIndex} — the room's variant index, so a
     * live room keeps its roll every time it is re-stamped and a test's reseed rolls afresh — and the
     * roll stands in for the template's own block there. An empty roll is air, which here as anywhere
     * in a frame means "leave what is there".</p>
     *
     * @param mask the pair's corridors and plugs, never written
     * @return cells changed
     */
    public static int place(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask, int rollIndex) {
        return place(level, picked, roomOrigin, mask, rollIndex, 0, picked.template().size().getY(), false);
    }

    /**
     * {@link #place} for the frame's layers {@code yFrom} up to (not including) {@code yTo} — what
     * lets a wide frame be written a few layers a tick, bottom up, instead of all at once.
     */
    public static int place(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask, int rollIndex,
                            int yFrom, int yTo) {
        return place(level, picked, roomOrigin, mask, rollIndex, yFrom, yTo, false);
    }

    /**
     * {@link #place}, leaving the frame's shell layer out when {@code skipShell} — a room enclosed
     * as Void or World Border ({@link ChunkFrameDimension}) has no skin for the shell to dress, and
     * the shell would otherwise hang in the swept space around the chunk.
     */
    public static int place(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask, int rollIndex,
                            int yFrom, int yTo, boolean skipShell) {
        return place(level, picked, roomOrigin, mask, rollIndex, yFrom, yTo, skipShell, FrameWaterlog.NO_SEA);
    }

    /**
     * {@link #place}, with the room's sea: a block that can hold water and lands at or under world
     * row {@code seaTopY} is written waterlogged, unless it touches the frame's Forced Air
     * ({@link FrameWaterlog}). {@link FrameWaterlog#NO_SEA} for a room with no sea.
     */
    public static int place(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask, int rollIndex,
                            int yFrom, int yTo, boolean skipShell, int seaTopY) {
        return place(level, picked, roomOrigin, mask, rollIndex, yFrom, yTo, Layers.of(skipShell), seaTopY);
    }

    /** Which of a frame's cells a placement writes. */
    public enum Layers {
        /** Every cell: the shell that dresses the skin, and the layers inside the room box. */
        ALL,
        /** The room box only — a room with no skin for the shell to dress. */
        NO_SHELL,
        /**
         * The shell only. For a room whose box was laid from another world's copy: the box already
         * holds that world's frame as it stood, doorways cut, and writing this one over it would
         * wall the doorways and mix the two.
         */
        SHELL_ONLY;

        static Layers of(boolean skipShell) {
            return skipShell ? NO_SHELL : ALL;
        }
    }

    /** {@link #place} writing only {@code layers} of the frame. */
    public static int place(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask, int rollIndex,
                            int yFrom, int yTo, Layers layers, int seaTopY) {
        Writer writer = new Writer(level, picked, roomOrigin, mask, rollIndex, layers, seaTopY);
        int depth = picked.template().size().getZ();
        int height = picked.template().size().getY();
        int from = Math.max(0, yFrom) * depth;
        int to = Math.min(height, Math.max(0, yTo)) * depth;
        try (games.brennan.dungeontrain.editor.GrowthPass.Scope grown = games.brennan.dungeontrain.editor.GrowthPass.open()) {
            for (int row = from; row < to; row++) writer.row(row);
        }
        writer.logWet(yFrom, yTo);
        return writer.changed;
    }

    /**
     * How long the last {@link #placeRows} spent growing and hanging what its rows noted, once they
     * were down — work its deadline cannot stop part way. For the perf line; server thread only.
     */
    private static long lastGrowNanos;

    /** See {@link #lastGrowNanos}. */
    public static long lastGrowNanos() {
        return lastGrowNanos;
    }

    /** Rows in {@code picked}'s frame — a row being one layer at one Z, {@code size.x} cells along X. */
    public static int rows(Picked picked) {
        return picked.template().size().getY() * picked.template().size().getZ();
    }

    /**
     * {@link #place}, by rows rather than whole layers ({@link #rows}), from row {@code rowFrom} and
     * stopping at the first row boundary past {@code deadlineNanos} ({@link System#nanoTime}) — always
     * after at least one row. A 3x3 frame's layer is 2,500 cells, so stopping only between layers
     * overran a 20 ms tick budget by a layer's worth.
     *
     * @return the next row to write; {@link #rows} once the frame is down
     */
    public static int placeRows(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask,
                                int rollIndex, int rowFrom, long deadlineNanos, boolean skipShell, int seaTopY) {
        return placeRows(level, picked, roomOrigin, mask, rollIndex, rowFrom, deadlineNanos, Layers.of(skipShell), seaTopY);
    }

    /** {@link #placeRows} writing only {@code layers} of the frame. */
    public static int placeRows(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask,
                                int rollIndex, int rowFrom, long deadlineNanos, Layers layers, int seaTopY) {
        Writer writer = new Writer(level, picked, roomOrigin, mask, rollIndex, layers, seaTopY);
        int rows = rows(picked);
        int row = Math.max(0, rowFrom);
        long growFrom;
        try (games.brennan.dungeontrain.editor.GrowthPass.Scope grown = games.brennan.dungeontrain.editor.GrowthPass.open()) {
            while (row < rows) {
                writer.row(row++);
                if (System.nanoTime() - deadlineNanos >= 0) break;
            }
            growFrom = System.nanoTime();
        }
        lastGrowNanos = System.nanoTime() - growFrom;
        int depth = picked.template().size().getZ();
        writer.logWet(rowFrom / depth, (row + depth - 1) / depth);
        return row;
    }

    /**
     * A frame written one cell at a time, wherever its caller says ({@link CellPlacer#place}), so the
     * caller can interleave it with its own writes and stop on its own clock. Closing it grows what
     * the cells noted, as {@link #place}'s scope does.
     */
    public static CellPlacer cellPlacer(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask,
                                        int rollIndex, boolean skipShell, int seaTopY) {
        return new CellPlacer(new Writer(level, picked, roomOrigin, mask, rollIndex, Layers.of(skipShell), seaTopY));
    }

    /** See {@link #cellPlacer}. */
    public static final class CellPlacer implements AutoCloseable {
        private final Writer writer;
        private final games.brennan.dungeontrain.editor.GrowthPass.Scope scope;

        private CellPlacer(Writer writer) {
            this.writer = writer;
            this.scope = games.brennan.dungeontrain.editor.GrowthPass.open();
        }

        /** Write the frame's cell at frame-local {@code (x, y, z)}, if the frame has one there. */
        public void place(int x, int y, int z) {
            Vec3i size = writer.size;
            if (x < 0 || y < 0 || z < 0 || x >= size.getX() || y >= size.getY() || z >= size.getZ()) return;
            writer.cell(x, y, z);
        }

        /** How many cells changed so far. */
        public int changed() {
            return writer.changed;
        }

        @Override
        public void close() {
            scope.close();
        }
    }

    /** One placement's state: what it writes with, and what it has written. */
    private static final class Writer {
        private final ServerLevel level;
        private final Picked picked;
        private final ChunkFrameTemplate frame;
        private final VariantDoc variants;
        private final long seed;
        private final BlockPos roomOrigin;
        private final PortalCorridorMask mask;
        private final int rollIndex;
        private final Layers layers;
        private final int seaTopY;
        private final Vec3i size;
        private final BlockPos.MutableBlockPos local = new BlockPos.MutableBlockPos();
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private final java.util.function.Predicate<BlockPos> within;
        int changed;
        int wetted;
        int keptDry;

        Writer(ServerLevel level, Picked picked, BlockPos roomOrigin, PortalCorridorMask mask, int rollIndex,
               Layers layers, int seaTopY) {
            this.level = level;
            this.picked = picked;
            this.frame = picked.template();
            this.variants = picked.variants();
            this.seed = level.getSeed();
            this.roomOrigin = roomOrigin;
            this.mask = mask;
            this.rollIndex = rollIndex;
            this.layers = layers;
            this.seaTopY = seaTopY;
            this.size = frame.size();
            // A grown column stays inside the room: the frame's outer layer is the skybox skin, and a
            // column through it would open the lock.
            this.within = games.brennan.dungeontrain.editor.GrowthPass
                .inside(roomOrigin, size.getX() - 2, size.getY() - 2, size.getZ() - 2)
                .and(p -> !mask.covers(p));
        }

        /** Row {@code row}: layer {@code row / size.z}, at Z {@code row % size.z}. */
        void row(int row) {
            int y = row / size.getZ();
            int z = row % size.getZ();
            for (int x = 0; x < size.getX(); x++) cell(x, y, z);
        }

        void logWet(int yFrom, int yTo) {
            if (wetted + keptDry > 0) {
                LOGGER.debug("[DungeonTrain] Chunk frame '{}' layers {}..{}: {} block(s) waterlogged under the sea "
                    + "(top y {}), {} kept dry beside Forced Air", picked.name(), yFrom, yTo - 1, wetted, seaTopY, keptDry);
            }
        }

        void cell(int x, int y, int z) {
            if (layers != Layers.ALL && (layers == Layers.NO_SHELL) == ChunkFrame.isShell(x, y, z, size)) return;
            BlockState state = frame.at(x, y, z);
            CompoundTag blockEntity = frame.blockEntityAt(x, y, z);
            VariantState roll = null;
            if (variants.statesAt(local.set(x, y, z)) != null) {
                roll = variants.resolve(local.immutable(), seed, rollIndex);
                if (roll == null || roll.isMob()) return;
                // The roll's authored facing / half / toggle, not just its captured state.
                state = CarriageVariantBlocks.isEmptyPlaceholder(roll.state()) ? null
                    : games.brennan.dungeontrain.editor.RotationApplier.apply(roll.state(), roll,
                        local.immutable(), seed, rollIndex, variants.lockIdAt(local.immutable()),
                        variants.rotationLockIdAt(local.immutable()));
                blockEntity = roll.blockEntityNbt();
            }
            // Frames are only ever placed into live rooms (the frame editor saves from its own
            // plot), so this is live whether or not a placement scope is open.
            if (games.brennan.dungeontrain.block.ForcedAir.forStamp(state, true) != state) {
                // The one block a frame writes as air: plain air in a frame leaves the
                // sampled terrain (and the sea) alone, Forced Air carves it out.
                at(x, y, z);
                if (mask.covers(cursor) || level.getBlockState(cursor).isAir()) return;
                if (level.getBlockState(cursor).hasBlockEntity()) level.removeBlockEntity(cursor);
                games.brennan.dungeontrain.worldgen.SilentBlockOps.setBlockSilentNoCascade(level, cursor,
                    net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), null);
                changed++;
                return;
            }
            if (state == null || state.isAir()) return;
            // Stage placeholders become the stage's real blocks, as in every other stamp.
            state = games.brennan.dungeontrain.train.StagePlacementScope.resolve(state);
            // Dungeon Train flags roll into their banners, as in every other stamp.
            games.brennan.dungeontrain.block.flag.FlagPlaceholders.Resolved flag =
                games.brennan.dungeontrain.block.flag.FlagPlaceholders.resolveInScope(
                    state, level.registryAccess(), level.getSeed());
            if (flag != null) {
                state = flag.state();
                blockEntity = flag.nbt();
            }
            at(x, y, z);
            if (mask.covers(cursor)) return;
            if (seaTopY != FrameWaterlog.NO_SEA && cursor.getY() <= seaTopY
                    && FrameWaterlog.canHoldWater(state)) {
                boolean dry = touchesForcedAir(frame, variants, x, y, z, seed, rollIndex);
                state = FrameWaterlog.apply(state, cursor.getY(), seaTopY, dry);
                if (dry) keptDry++; else wetted++;
            }
            BlockState current = level.getBlockState(cursor);
            if (current != state) {
                if (current.hasBlockEntity()) level.removeBlockEntity(cursor);
                level.setBlock(cursor, state, Block.UPDATE_ALL);
                applyBlockEntity(level, cursor, blockEntity);
                changed++;
            }
            if (roll != null) {
                games.brennan.dungeontrain.editor.GrowthPass.note(level, cursor.immutable(), roll, state,
                    local.immutable(), seed, rollIndex, within);
            }
        }

        private void at(int x, int y, int z) {
            cursor.set(roomOrigin.getX() + ChunkFrame.OFFSET.getX() + x,
                roomOrigin.getY() + ChunkFrame.OFFSET.getY() + y,
                roomOrigin.getZ() + ChunkFrame.OFFSET.getZ() + z);
        }
    }

    /** The six cells around frame cell {@code (x, y, z)}: does any of them write Forced Air, as rolled? */
    private static boolean touchesForcedAir(ChunkFrameTemplate frame, VariantDoc variants, int x, int y, int z,
                                            long seed, int rollIndex) {
        Vec3i size = frame.size();
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] d : sides) {
            int nx = x + d[0], ny = y + d[1], nz = z + d[2];
            if (nx < 0 || ny < 0 || nz < 0 || nx >= size.getX() || ny >= size.getY() || nz >= size.getZ()) continue;
            BlockPos at = new BlockPos(nx, ny, nz);
            BlockState state = frame.at(nx, ny, nz);
            if (variants.statesAt(at) != null) {
                VariantState roll = variants.resolve(at, seed, rollIndex);
                state = roll == null || roll.isMob() ? null : roll.state();
            }
            if (state != null && games.brennan.dungeontrain.block.ForcedAir.is(state)) return true;
        }
        return false;
    }

    private static void applyBlockEntity(ServerLevel level, BlockPos pos, CompoundTag nbt) {
        if (nbt == null) return;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) return;
        blockEntity.loadWithComponents(nbt, level.registryAccess());
        blockEntity.setChanged();
    }
}
