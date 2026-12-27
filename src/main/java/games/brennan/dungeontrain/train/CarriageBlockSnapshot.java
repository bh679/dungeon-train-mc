package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import games.brennan.dungeontrain.util.StrictBase64;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Captures and restores a carriage's blocks + block-entities as a portable NBT blob for the shared
 * carriage pool. A live carriage's voxels live in its Sable sub-level's plot chunks — a host-level read
 * at the same coordinates returns air (see {@link games.brennan.dungeontrain.ship.CarriageDeck}) — so
 * capture reads directly from {@link LevelPlot#getLoadedChunks()} (the idiom proven across shipped
 * runtime code). Placement writes into a level at world coordinates, so it runs at spawn (before Sable
 * assembly lifts the blocks into a sub-level), exactly like the normal template stamp.
 *
 * <p>Contents are frozen exactly as-left: block entities (chest {@code Items}, sign text, lecterns) are
 * round-tripped verbatim via {@code saveWithFullMetadata} / {@code loadCustomOnly}. Free entities
 * (armor stands, item frames, paintings, mobs) are captured alongside them by
 * {@link CarriageEntitySnapshot} into the blob's {@code ents} list, and spawned back — deferred to the
 * settle point, NOT by {@link #place} — when another world leases the build.</p>
 *
 * <p>Wire format (a gzipped-then-base64 {@link CompoundTag}):
 * {@code { v:2, l, h, w, cells:[ { p:[dx,dy,dz], s:<blockstate>, b?:<be nbt> } ], ents?:[…] } } — only
 * non-air cells are stored; placement clears the footprint to air first, so the rest is implicitly
 * empty. A v1 blob (captured before entities existed) simply has no {@code ents}, and a v1 READER
 * ignores the key, so neither direction needs a version gate.</p>
 */
public final class CarriageBlockSnapshot {

    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * v1 = blocks only. v2 added the optional {@code ents} list. Bumped for diagnostics, not for gating:
     * readers on both sides tolerate the key's presence or absence. The web viewer's
     * {@code DELTA_FORMAT_VERSION} must be raised in lockstep — it SKIPS deltas claiming a version above
     * its own, so a mod-only bump would freeze every build's history at its base snapshot.
     */
    static final int FORMAT_VERSION = 2;
    /** setBlock flag for placement: notify clients, skip neighbour-shape updates + drops. */
    private static final int PLACE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private CarriageBlockSnapshot() {}

    /**
     * A capture's two outputs: the portable {@link #tag} (blocks + block-entities, encoded for the
     * relay via {@link #encode}) and the {@link #text} — the player-authored, human-readable text
     * scraped from the block-entities ({@link CarriageTextScan}) for moderation. {@code text} is empty
     * when the carriage carries no sign/book/named-item text. {@link #entities} is the entity half as it
     * was read, {@code ents} list included.
     */
    public record Captured(CompoundTag tag, String text, CarriageEntitySnapshot.Captured entities) {}

    /**
     * The plot a capture reads from. Captures run on live ships resolved from {@code findAll()} that
     * same tick, so a collected sub-level here is a caller bug, not a state to paper over.
     */
    private static LevelPlot plotOf(SableManagedShip ship) {
        dev.ryanhcode.sable.sublevel.ServerSubLevel subLevel = ship.subLevel();
        if (subLevel == null) {
            throw new IllegalStateException("Cannot capture carriage " + ship.subLevelId() + ": its sub-level is gone");
        }
        return subLevel.getPlot();
    }

    // ---- capture (read from a live sub-level's plot) ----

    /**
     * Read the carriage footprint {@code [origin, origin+dims)} in shipyard space from {@code ship}'s
     * sub-level plot into a snapshot tag, and scrape its block-entities' authored text for moderation.
     * {@code origin} is the per-carriage shipyard origin. The carriage's free entities are captured in
     * the same pass ({@link CarriageEntitySnapshot#capture}), so a build and the things standing in it
     * are always one consistent upload rather than two that can disagree.
     */
    public static Captured capture(SableManagedShip ship, ServerLevel level, BlockPos origin,
                                   CarriageDims dims, int maxEntities) {
        HolderLookup.Provider registries = level.registryAccess();
        LevelPlot plot = plotOf(ship);
        ListTag cells = new ListTag();
        StringBuilder text = new StringBuilder();
        for (int dx = 0; dx < dims.length(); dx++) {
            for (int dy = 0; dy < dims.height(); dy++) {
                for (int dz = 0; dz < dims.width(); dz++) {
                    BlockPos abs = origin.offset(dx, dy, dz);
                    BlockState state = uploadable(blockInPlot(plot, abs), () -> beInPlot(plot, abs));
                    if (state.isAir()) continue;
                    CompoundTag cell = new CompoundTag();
                    cell.put("p", new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
                    cell.put("s", NbtUtils.writeBlockState(state));
                    if (state.hasBlockEntity()) {
                        BlockEntity be = beInPlot(plot, abs);
                        if (be != null) {
                            CompoundTag beTag = be.saveWithFullMetadata(registries);
                            beTag.remove("x");
                            beTag.remove("y");
                            beTag.remove("z");
                            cell.put("b", beTag);
                            CarriageTextScan.appendBlockEntity(be, text);
                        }
                    }
                    cells.add(cell);
                }
            }
        }
        CarriageEntitySnapshot.Captured entities =
                CarriageEntitySnapshot.capture(ship, level, origin, dims, maxEntities);
        CompoundTag root = new CompoundTag();
        root.putInt("v", FORMAT_VERSION);
        root.putInt("l", dims.length());
        root.putInt("h", dims.height());
        root.putInt("w", dims.width());
        root.put("cells", cells);
        root.put("ents", entities.ents());
        if (!entities.text().isEmpty()) text.append(text.length() > 0 ? "\n" : "").append(entities.text());
        return new Captured(root, text.toString(), entities);
    }

    /**
     * Read the volume {@code [origin, origin+size)} straight out of {@code level} into a snapshot tag,
     * scraping the same authored text {@link #capture} does.
     *
     * <p>The sibling of {@link #capture}, for a build that has no ship. A carriage in play lives in its
     * Sable sub-level's plot, which is why the other overload reads plot chunks — but a Train Builder
     * world holds the build at ordinary world coordinates with no ship anywhere near it, and a plot read
     * there would find nothing. Everything downstream is identical: same cell format, same version, same
     * {@link #encode}, so a build uploaded from the builder is indistinguishable on the wire from one
     * captured off a moving train.</p>
     *
     * <p>{@code size} rather than {@link CarriageDims} because the builder authors things that are not
     * carriage-shaped — a portal room's volume is the author's, and a part's is its kind's.</p>
     *
     * <p>The build's free entities come with it, through {@link CarriageEntitySnapshot#captureLevel}
     * — the no-ship twin of the sweep {@link #capture} uses, sharing its exclusion list and its text
     * scrape. Every editor save captures its template with {@code includeEntities = true} (see
     * {@code TemplateDecor.capture}), so the armour stands and item frames standing in a build are
     * part of it; leaving them out here would upload something the author never saved.</p>
     */
    public static Captured captureLevel(ServerLevel level, BlockPos origin, Vec3i size,
                                        HolderLookup.Provider registries, int maxEntities) {
        return captureLevel(level, origin, size, registries, maxEntities, CarriageEntitySnapshot.Rule.DRIFTING);
    }

    /** As above under an explicit entity {@link CarriageEntitySnapshot.Rule}: AUTHORED for an editor's upload. */
    public static Captured captureLevel(ServerLevel level, BlockPos origin, Vec3i size,
                                        HolderLookup.Provider registries, int maxEntities,
                                        CarriageEntitySnapshot.Rule rule) {
        ListTag cells = new ListTag();
        StringBuilder text = new StringBuilder();
        for (int dx = 0; dx < size.getX(); dx++) {
            for (int dy = 0; dy < size.getY(); dy++) {
                for (int dz = 0; dz < size.getZ(); dz++) {
                    BlockPos abs = origin.offset(dx, dy, dz);
                    BlockState state = uploadable(level.getBlockState(abs), () -> level.getBlockEntity(abs));
                    if (state.isAir()) continue;
                    CompoundTag cell = new CompoundTag();
                    cell.put("p", new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
                    cell.put("s", NbtUtils.writeBlockState(state));
                    if (state.hasBlockEntity()) {
                        BlockEntity be = level.getBlockEntity(abs);
                        if (be != null) {
                            CompoundTag beTag = be.saveWithFullMetadata(registries);
                            beTag.remove("x");
                            beTag.remove("y");
                            beTag.remove("z");
                            cell.put("b", beTag);
                            CarriageTextScan.appendBlockEntity(be, text);
                        }
                    }
                    cells.add(cell);
                }
            }
        }
        CarriageEntitySnapshot.Captured entities =
                CarriageEntitySnapshot.captureLevel(level, origin, size, maxEntities, rule);
        CompoundTag root = new CompoundTag();
        root.putInt("v", FORMAT_VERSION);
        root.putInt("l", size.getX());
        root.putInt("h", size.getY());
        root.putInt("w", size.getZ());
        root.put("cells", cells);
        root.put("ents", entities.ents());
        if (!entities.text().isEmpty()) text.append(text.length() > 0 ? "\n" : "").append(entities.text());
        return new Captured(root, text.toString(), entities);
    }

    /**
     * The volume {@code [origin, origin+size)} as it stood at {@link #readLevel}, not yet a tag. Holds
     * nothing that is shared with the level, so {@link #toTag} may run on any thread, later, and still
     * describes that one moment.
     */
    public static final class LevelReading {
        private final BlockPos origin;
        private final Vec3i size;
        private final Map<Long, PalettedContainer<BlockState>> sections;
        private final Map<Long, CompoundTag> blockEntities;
        private final CarriageEntitySnapshot.Captured entities;

        private LevelReading(BlockPos origin, Vec3i size, Map<Long, PalettedContainer<BlockState>> sections,
                             Map<Long, CompoundTag> blockEntities,
                             CarriageEntitySnapshot.Captured entities) {
            this.origin = origin;
            this.size = size;
            this.sections = sections;
            this.blockEntities = blockEntities;
            this.entities = entities;
        }

        /** The entities read: their {@code ents} as {@link #toTag} writes them, read only. */
        public CarriageEntitySnapshot.Captured entities() {
            return entities;
        }

        /** The entities read, as {@link #toTag} writes them. Read only. */
        public ListTag ents() {
            return ents;
        }

        /** The same tag {@link #captureLevel} makes of the same blocks. Call it once: it hands over what it holds. */
        public CompoundTag toTag() {
            ListTag cells = new ListTag();
            BlockPos.MutableBlockPos abs = new BlockPos.MutableBlockPos();
            for (int dx = 0; dx < size.getX(); dx++) {
                for (int dy = 0; dy < size.getY(); dy++) {
                    for (int dz = 0; dz < size.getZ(); dz++) {
                        abs.setWithOffset(origin, dx, dy, dz);
                        PalettedContainer<BlockState> section = sections.get(SectionPos.asLong(abs));
                        if (section == null) continue; // Nothing but air in it, or outside the world.
                        BlockState state = uploadable(section.get(abs.getX() & 15, abs.getY() & 15, abs.getZ() & 15));
                        if (state.isAir()) continue;
                        CompoundTag beTag = blockEntities.get(abs.asLong());
                        if (games.brennan.dungeontrain.trainperks.builder.BonusBlocksChest.isBonusChestTag(beTag)) continue;
                        CompoundTag cell = new CompoundTag();
                        cell.put("p", new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
                        cell.put("s", NbtUtils.writeBlockState(state));
                        if (beTag != null) cell.put("b", beTag);
                        cells.add(cell);
                    }
                }
            }
            CompoundTag root = new CompoundTag();
            root.putInt("v", FORMAT_VERSION);
            root.putInt("l", size.getX());
            root.putInt("h", size.getY());
            root.putInt("w", size.getZ());
            root.put("cells", cells);
            root.put("ents", entities.ents());
            return root;
        }
    }

    /**
     * {@link #captureLevel} split in two, for a capture the server thread cannot wait for: this takes
     * what only the server thread may touch (block palettes, block entities, entities) in one go, and
     * {@link LevelReading#toTag} does the slow part from it anywhere. Copying a palette is an array copy
     * however many blocks it holds, which is what makes this cheap. Every chunk of the box must be loaded.
     * No moderation text: this is for a world's own memory of itself, not for upload.
     */
    public static LevelReading readLevel(ServerLevel level, BlockPos origin, Vec3i size,
                                         HolderLookup.Provider registries, int maxEntities) {
        Map<Long, PalettedContainer<BlockState>> sections = new HashMap<>();
        Map<Long, CompoundTag> blockEntities = new HashMap<>();
        int maxX = origin.getX() + size.getX() - 1;
        int maxY = origin.getY() + size.getY() - 1;
        int maxZ = origin.getZ() + size.getZ() - 1;
        for (int cx = origin.getX() >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = origin.getZ() >> 4; cz <= maxZ >> 4; cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                for (int sy = origin.getY() >> 4; sy <= maxY >> 4; sy++) {
                    int index = chunk.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= chunk.getSectionsCount()) continue;
                    LevelChunkSection section = chunk.getSection(index);
                    if (!section.hasOnlyAir()) sections.put(SectionPos.asLong(cx, sy, cz), section.getStates().copy());
                }
                // By the chunk's own list rather than by testing every cell, which is what would make
                // the cost grow with the room's volume again. Includes the ones not yet promoted.
                for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                    if (pos.getX() < origin.getX() || pos.getX() > maxX
                            || pos.getY() < origin.getY() || pos.getY() > maxY
                            || pos.getZ() < origin.getZ() || pos.getZ() > maxZ) continue;
                    BlockState here = chunk.getBlockState(pos);
                    BlockState kept = uploadable(here, () -> chunk.getBlockEntity(pos));
                    if (kept != here) { // a mailbox: the copy holds the block it stands in place of
                        PalettedContainer<BlockState> copy = sections.get(SectionPos.asLong(pos));
                        if (copy != null) copy.getAndSetUnchecked(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, kept);
                    }
                    if (!kept.hasBlockEntity()) continue;
                    BlockEntity be = level.getBlockEntity(pos);
                    if (be == null) continue;
                    CompoundTag beTag = be.saveWithFullMetadata(registries);
                    beTag.remove("x");
                    beTag.remove("y");
                    beTag.remove("z");
                    blockEntities.put(pos.asLong(), beTag);
                }
            }
        }
        return new LevelReading(origin.immutable(), size, sections, blockEntities,
            CarriageEntitySnapshot.captureLevel(level, origin, size, maxEntities));
    }

    // ---- delta capture (only the changed cells — the per-change upload path) ----

    /**
     * Capture ONLY the given shipyard-space {@code positions} from {@code ship}'s plot into a compact
     * delta tag {@code { v, set:[{p,s,b?}], del:[[dx,dy,dz]], ents:[…] } }, plus the authored text those
     * cells (and the carriage's entities) carry for moderation. A position whose block is now air becomes a {@code del} entry (removal);
     * anything else becomes a {@code set} cell (same shape as a full-capture cell). Positions outside the
     * footprint are ignored. Encode with {@link #encode} and fold onto a base tag with
     * {@link #applyDeltaCells}. {@code origin} is the per-carriage shipyard origin, matching {@link #capture}.
     */
    public static Captured captureCells(SableManagedShip ship, ServerLevel level, BlockPos origin,
                                        CarriageDims dims, java.util.Collection<BlockPos> positions,
                                        int maxEntities) {
        HolderLookup.Provider registries = level.registryAccess();
        LevelPlot plot = plotOf(ship);
        ListTag set = new ListTag();
        ListTag del = new ListTag();
        StringBuilder text = new StringBuilder();
        for (BlockPos abs : positions) {
            int dx = abs.getX() - origin.getX();
            int dy = abs.getY() - origin.getY();
            int dz = abs.getZ() - origin.getZ();
            if (dx < 0 || dy < 0 || dz < 0
                    || dx >= dims.length() || dy >= dims.height() || dz >= dims.width()) continue; // outside footprint
            BlockState state = uploadable(blockInPlot(plot, abs), () -> beInPlot(plot, abs));
            if (state.isAir()) {
                del.add(new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
                continue;
            }
            CompoundTag cell = new CompoundTag();
            cell.put("p", new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
            cell.put("s", NbtUtils.writeBlockState(state));
            if (state.hasBlockEntity()) {
                BlockEntity be = beInPlot(plot, abs);
                if (be != null) {
                    CompoundTag beTag = be.saveWithFullMetadata(registries);
                    beTag.remove("x");
                    beTag.remove("y");
                    beTag.remove("z");
                    cell.put("b", beTag);
                    CarriageTextScan.appendBlockEntity(be, text);
                }
            }
            set.add(cell);
        }
        // Entities are not diffed: a delta carries the carriage's WHOLE current entity list, and the fold
        // replaces the base's with it. They move and appear without touching a block, so a per-entity diff
        // would need its own change tracking — and the list is single digits, so wholesale is cheaper.
        CarriageEntitySnapshot.Captured entities =
                CarriageEntitySnapshot.capture(ship, level, origin, dims, maxEntities);
        CompoundTag root = new CompoundTag();
        root.putInt("v", FORMAT_VERSION);
        root.put("set", set);
        root.put("del", del);
        root.put("ents", entities.ents());
        if (!entities.text().isEmpty()) text.append(text.length() > 0 ? "\n" : "").append(entities.text());
        return new Captured(root, text.toString(), entities);
    }

    /**
     * {@link #captureCells} for a build that has no ship — the no-plot twin of {@link #captureLevel},
     * for the same reason it exists: a dimensional carriage's room is a box of ordinary world blocks
     * under the floor, and a plot read there finds nothing.
     *
     * <p>{@code offsets} are <b>room-local</b> {@code (dx,dy,dz)} rather than world positions, which is
     * how a room's registry queues them: the room is re-stamped further down the line as the train
     * drifts, and an offset survives that where a world position would point at the old site.
     * Anything outside {@code size} is ignored. Same delta tag shape, same {@link #encode}, same
     * fold — a room's delta is indistinguishable on the wire from a carriage's.</p>
     */
    public static Captured captureLevelCells(ServerLevel level, BlockPos origin, Vec3i size,
                                             java.util.Collection<BlockPos> offsets, int maxEntities) {
        HolderLookup.Provider registries = level.registryAccess();
        ListTag set = new ListTag();
        ListTag del = new ListTag();
        StringBuilder text = new StringBuilder();
        for (BlockPos off : offsets) {
            int dx = off.getX(), dy = off.getY(), dz = off.getZ();
            if (dx < 0 || dy < 0 || dz < 0
                    || dx >= size.getX() || dy >= size.getY() || dz >= size.getZ()) continue; // outside the box
            BlockPos abs = origin.offset(dx, dy, dz);
            BlockState state = uploadable(level.getBlockState(abs), () -> level.getBlockEntity(abs));
            if (state.isAir()) {
                del.add(new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
                continue;
            }
            CompoundTag cell = new CompoundTag();
            cell.put("p", new net.minecraft.nbt.IntArrayTag(new int[]{dx, dy, dz}));
            cell.put("s", NbtUtils.writeBlockState(state));
            if (state.hasBlockEntity()) {
                BlockEntity be = level.getBlockEntity(abs);
                if (be != null) {
                    CompoundTag beTag = be.saveWithFullMetadata(registries);
                    beTag.remove("x");
                    beTag.remove("y");
                    beTag.remove("z");
                    cell.put("b", beTag);
                    CarriageTextScan.appendBlockEntity(be, text);
                }
            }
            set.add(cell);
        }
        // Whole entity list, as captureCells sends — the fold replaces rather than diffs it.
        CarriageEntitySnapshot.Captured entities =
                CarriageEntitySnapshot.captureLevel(level, origin, size, maxEntities);
        CompoundTag root = new CompoundTag();
        root.putInt("v", FORMAT_VERSION);
        root.put("set", set);
        root.put("del", del);
        root.put("ents", entities.ents());
        if (!entities.text().isEmpty()) text.append(text.length() > 0 ? "\n" : "").append(entities.text());
        return new Captured(root, text.toString(), entities);
    }

    /**
     * Fold a delta tag (from {@link #captureCells}) onto a decoded base snapshot, returning a NEW base
     * tag (the input is not mutated). {@code set} cells replace/add by their {@code p} offset; {@code
     * del} offsets are removed. Dimensions/version carry over from {@code baseTag}. A delta's {@code ents}
     * list REPLACES the base's wholesale (see {@link #captureCells}); a delta without one — every v1
     * delta, and any delta from a build with no entities to report — leaves the base's alone. Applying
     * deltas in ascending {@code seq} order (the caller's responsibility) makes reconstruction
     * deterministic.
     */
    public static CompoundTag applyDeltaCells(CompoundTag baseTag, CompoundTag deltaTag) {
        java.util.LinkedHashMap<Long, CompoundTag> byPos = new java.util.LinkedHashMap<>();
        ListTag baseCells = baseTag.getList("cells", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < baseCells.size(); i++) {
            CompoundTag cell = baseCells.getCompound(i);
            int[] p = cell.getIntArray("p");
            if (p.length == 3) byPos.put(packOffset(p[0], p[1], p[2]), cell.copy());
        }
        ListTag set = deltaTag.getList("set", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < set.size(); i++) {
            CompoundTag cell = set.getCompound(i);
            int[] p = cell.getIntArray("p");
            if (p.length == 3) byPos.put(packOffset(p[0], p[1], p[2]), cell.copy());
        }
        ListTag del = deltaTag.getList("del", net.minecraft.nbt.Tag.TAG_INT_ARRAY);
        for (int i = 0; i < del.size(); i++) {
            int[] p = del.getIntArray(i);
            if (p.length == 3) byPos.remove(packOffset(p[0], p[1], p[2]));
        }
        CompoundTag out = new CompoundTag();
        out.putInt("v", baseTag.getInt("v"));
        out.putInt("l", baseTag.getInt("l"));
        out.putInt("h", baseTag.getInt("h"));
        out.putInt("w", baseTag.getInt("w"));
        ListTag cells = new ListTag();
        for (CompoundTag cell : byPos.values()) cells.add(cell);
        out.put("cells", cells);
        ListTag ents = deltaTag.contains("ents", net.minecraft.nbt.Tag.TAG_LIST)
                ? deltaTag.getList("ents", net.minecraft.nbt.Tag.TAG_COMPOUND)
                : baseTag.getList("ents", net.minecraft.nbt.Tag.TAG_COMPOUND);
        out.put("ents", ents.copy());
        return out;
    }

    /** Pack a per-carriage cell offset (each 0..{@code MAX_DIM}) into a long map key. */
    private static long packOffset(int dx, int dy, int dz) {
        return ((long) (dx & 0x3FF) << 20) | ((long) (dy & 0x3FF) << 10) | (dz & 0x3FF);
    }

    // ---- placement (write into a level at world coords — spawn-time, pre-assembly) ----

    /**
     * A stamped carriage is considered to have failed when the world afterwards holds fewer than this
     * fraction of the snapshot's non-air cells. A handful of cells can legitimately go missing (a state
     * that no longer resolves, a block that pops off on placement), but a wholesale shortfall means the
     * writes did not land and the caller must fall back rather than assemble a carriage made of air.
     */
    private static final double MIN_PLACED_FRACTION = 0.5;

    /**
     * Stamp a snapshot into {@code level} at {@code worldOrigin}: the footprint is cleared to air, then
     * every stored cell is written (block state + block-entity NBT), stage placeholders swapped through
     * {@link StagePlacementScope#resolve} when the caller has a scope open. Returns the set of NON-AIR world
     * positions that the level actually holds afterwards (the carriage's blocks, to hand to Sable's
     * {@code assemble}), or {@code null} on failure. Runs at spawn, before assembly, so host-level
     * writes at world coords are correct.
     *
     * <p>The returned set is re-read from the world via {@link CarriagePlacer#collectFootprint}, exactly
     * as the local-template path does in {@code CarriagePlacer.finishPlace}. Trusting the write instead
     * (accumulating each {@code setBlock} target) would hand Sable phantom coordinates whenever a write
     * failed to land, assembling an invisible carriage with no warning anywhere — the two spawn paths
     * must agree on what "placed" means.</p>
     */
    public static java.util.Set<BlockPos> place(ServerLevel level, BlockPos worldOrigin, CompoundTag snap) {
        try {
            int l = snap.getInt("l"), h = snap.getInt("h"), w = snap.getInt("w");
            HolderGetter<Block> blocks = level.holderLookup(Registries.BLOCK);
            HolderLookup.Provider registries = level.registryAccess();
            BlockState air = Blocks.AIR.defaultBlockState();
            for (int dx = 0; dx < l; dx++) {
                for (int dy = 0; dy < h; dy++) {
                    for (int dz = 0; dz < w; dz++) {
                        level.setBlock(worldOrigin.offset(dx, dy, dz), air, PLACE_FLAGS);
                    }
                }
            }
            int wanted = 0;
            ListTag cells = snap.getList("cells", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int i = 0; i < cells.size(); i++) {
                CompoundTag cell = cells.getCompound(i);
                int[] p = cell.getIntArray("p");
                if (p.length != 3) continue;
                BlockPos abs = worldOrigin.offset(p[0], p[1], p[2]);
                // Stage placeholders resolve for the stage the caller has in scope (the lease site
                // enters one) — a build uploaded from the editor carries them verbatim, and the
                // leasing train is the first place that knows which stage they land in.
                BlockState state = StagePlacementScope.resolve(
                        NbtUtils.readBlockState(blocks, cell.getCompound("s")));
                // Dungeon Train flags in an uploaded build roll into banners for the leasing train.
                games.brennan.dungeontrain.block.flag.FlagPlaceholders.Resolved flag =
                        games.brennan.dungeontrain.block.flag.FlagPlaceholders.resolveInScope(
                                state, registries, level.getSeed());
                if (flag != null) state = flag.state();
                if (state.isAir()) {
                    // An unresolvable state decodes to air — placing it would silently punch a hole.
                    LOGGER.warn("[DungeonTrain] shared-carriage cell at {} decoded to AIR from {} — skipping.",
                            abs, cell.getCompound("s"));
                    continue;
                }
                wanted++;
                level.setBlock(abs, state, PLACE_FLAGS);
                if (flag != null) {
                    BlockEntity be = level.getBlockEntity(abs);
                    if (be != null) {
                        be.loadWithComponents(flag.nbt(), registries);
                        be.setChanged();
                    }
                } else if (cell.contains("b", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                    BlockEntity be = level.getBlockEntity(abs);
                    if (be != null) {
                        be.loadCustomOnly(cell.getCompound("b"), registries);
                        be.setChanged();
                    }
                }
            }
            // Ground truth: what does the level actually hold now? (Same helper the template path uses.)
            CarriageDims dims = new CarriageDims(l, w, h);
            java.util.Set<BlockPos> placed = CarriagePlacer.collectFootprint(level, worldOrigin, dims);
            if (wanted > 0 && placed.size() < wanted * MIN_PLACED_FRACTION) {
                LOGGER.warn("[DungeonTrain] shared-carriage snapshot did NOT land at {}: wrote {} cells, world holds {} — falling back to a fresh carriage.",
                        worldOrigin, wanted, placed.size());
                return null;
            }
            if (placed.size() != wanted) {
                LOGGER.warn("[DungeonTrain] shared-carriage snapshot at {} placed {}/{} cells (partial).",
                        worldOrigin, placed.size(), wanted);
            }
            return placed;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Failed to place shared-carriage snapshot at {}: {}", worldOrigin, e.toString());
            return null;
        }
    }

    // ---- encode / decode (gzip + base64 for the relay wire) ----

    /** Cosmic apples never go up: what the blob carries is {@code tag} without them (tag itself is untouched). */
    public static String encode(CompoundTag tag) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        NbtIo.writeCompressed(games.brennan.dungeontrain.item.CosmicAppleNbtStrip.withoutApples(tag), baos);
        return Base64.getEncoder().encodeToString(baos.toByteArray());
    }

    /**
     * The tag a relay blob encodes. The blob may come from another player, so it is decoded with
     * {@link StrictBase64}, never the JDK decoder (CVE-2026-114938).
     *
     * <p>Bounded by {@link RelayBlobLimits}: a blob over {@link RelayBlobLimits#MAX_ENCODED_CHARS} is
     * refused before it is Base64-decoded, and the NBT is read through an accounter capped at
     * {@link RelayBlobLimits#MAX_ACCOUNTED_BYTES}, so a gzip bomb stops at the cap rather than at the heap.</p>
     *
     * @throws RelayBlobTooLargeException when the blob is over either limit
     * @throws IOException                when {@code base64} is not canonical Base64 or not compressed NBT
     */
    public static CompoundTag decode(String base64) throws IOException {
        return read(base64, NbtAccounter.create(RelayBlobLimits.MAX_ACCOUNTED_BYTES));
    }

    /**
     * {@link #decode(String)}, charged to one build's {@code budget}: the base and every delta of a
     * build draw on it together, so a long delta log cannot multiply the per-blob cap.
     *
     * @throws RelayBlobTooLargeException with {@link RelayBlobTooLargeException#wholeBuild()} true when
     *                                    the budget is spent, false when only this blob is over
     */
    public static CompoundTag decode(String base64, RelayBlobLimits.FoldBudget budget) throws IOException {
        long cap = budget.capForNext();
        if (cap <= 0) throw new RelayBlobTooLargeException("fold budget spent", true);
        NbtAccounter accounter = NbtAccounter.create(cap);
        try {
            CompoundTag tag = read(base64, accounter);
            budget.charge(accounter.getUsage());
            return tag;
        } catch (RelayBlobTooLargeException e) {
            // What a refused read got through still cost the time, so it counts: a log of oversize
            // deltas spends the budget and ends the fold rather than costing a full cap each.
            budget.charge(accounter.getUsage());
            // Over a cap that was the budget's remainder, not the per-blob cap: the build is spent.
            // (An over-long string is refused before any accounting, so it stays a per-blob refusal.)
            if (!e.wholeBuild() && cap < RelayBlobLimits.MAX_ACCOUNTED_BYTES && accounter.getUsage() > 0) {
                throw new RelayBlobTooLargeException("fold budget spent: " + e.getMessage(), true);
            }
            throw e;
        }
    }

    /**
     * Whether other worlds will decode {@code base64}: false only when it is over {@link RelayBlobLimits}.
     * A blob unreadable for any other reason is not this check's call, so it answers true.
     */
    public static boolean withinRelayLimits(String base64) {
        try {
            decode(base64);
            return true;
        } catch (RelayBlobTooLargeException e) {
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    private static CompoundTag read(String base64, NbtAccounter accounter) throws IOException {
        if (base64 == null) throw new IOException("shared-carriage blob is missing");
        if (base64.length() > RelayBlobLimits.MAX_ENCODED_CHARS) {
            throw new RelayBlobTooLargeException("shared-carriage blob is " + base64.length()
                    + " chars, over the " + RelayBlobLimits.MAX_ENCODED_CHARS + " cap", false);
        }
        byte[] raw;
        try {
            raw = StrictBase64.decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IOException("shared-carriage blob is not canonical base64: " + e.getMessage(), e);
        }
        try {
            // Nor do they come down: a blob uploaded before encode stripped them, or by an older jar, loses them here.
            return games.brennan.dungeontrain.item.CosmicAppleNbtStrip.withoutApples(
                NbtIo.readCompressed(new ByteArrayInputStream(raw), accounter));
        } catch (net.minecraft.nbt.NbtAccounterException e) {
            throw new RelayBlobTooLargeException("shared-carriage blob decodes past its budget: " + e.getMessage(), false);
        } catch (RuntimeException e) {
            // Corrupt NBT surfaces as a runtime ReportedNbtException; callers expect an IOException.
            throw new IOException("shared-carriage blob is not readable NBT: " + e, e);
        }
    }

    // ---- live block-entity reads ----

    /**
     * Every block entity standing in a carriage's footprint, read live from its plot without capturing
     * anything — for a scan that wants one fact from each (the photos a build holds) on every upload,
     * deltas included. Walks the footprint's chunks rather than its cells.
     */
    public static java.util.List<BlockEntity> blockEntities(SableManagedShip ship, BlockPos origin, CarriageDims dims) {
        LevelPlot plot = plotOf(ship);
        Vec3i size = new Vec3i(dims.length(), dims.height(), dims.width());
        return blockEntitiesIn(origin, size, pos -> chunkAt(plot, pos));
    }

    /** {@link #blockEntities} for a build standing in the level itself (a dimensional carriage's room). */
    public static java.util.List<BlockEntity> blockEntitiesLevel(ServerLevel level, BlockPos origin, Vec3i size) {
        return blockEntitiesIn(origin, size, pos -> level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4));
    }

    private static java.util.List<BlockEntity> blockEntitiesIn(BlockPos origin, Vec3i size,
                                                               java.util.function.Function<BlockPos, LevelChunk> chunkOf) {
        BlockPos max = origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
        java.util.List<BlockEntity> out = new java.util.ArrayList<>();
        for (int cx = origin.getX() >> 4; cx <= max.getX() >> 4; cx++) {
            for (int cz = origin.getZ() >> 4; cz <= max.getZ() >> 4; cz++) {
                LevelChunk chunk = chunkOf.apply(new BlockPos(cx << 4, origin.getY(), cz << 4));
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos p = be.getBlockPos();
                    if (p.getX() >= origin.getX() && p.getX() <= max.getX()
                            && p.getY() >= origin.getY() && p.getY() <= max.getY()
                            && p.getZ() >= origin.getZ() && p.getZ() <= max.getZ()) {
                        out.add(be);
                    }
                }
            }
        }
        return out;
    }

    /**
     * What a captured cell holds for the relay: the cell's block, except a block that only stands there for
     * a moment for one player (the Engine Star a cosmic apple puts down), which reads as air so it never
     * reaches another world.
     */
    static BlockState uploadable(BlockState state) {
        return isPlayerOnly(state) ? Blocks.AIR.defaultBlockState() : state;
    }

    /**
     * {@link #uploadable(BlockState)}, except a mailbox reads as the carriage block it stands in place of
     * (kept in its block entity), so a carriage captured while one is in it never uploads a hole.
     */
    static BlockState uploadable(BlockState state, java.util.function.Supplier<BlockEntity> entity) {
        if (state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock
                && games.brennan.dungeontrain.trainperks.builder.BonusBlocksChest.isBonusChest(entity.get())) {
            return Blocks.AIR.defaultBlockState(); // a Bonus Blocks chest is the players', never the build's
        }
        if (state.getBlock() instanceof games.brennan.dungeontrain.block.mail.MailboxBlock) {
            return entity.get() instanceof games.brennan.dungeontrain.block.mail.MailboxBlockEntity box
                ? uploadable(box.replaced()) : Blocks.AIR.defaultBlockState();
        }
        return uploadable(state);
    }

    /** A block put down for one player, for a moment: never part of a build. */
    public static boolean isPlayerOnly(BlockState state) {
        return state.getBlock() instanceof games.brennan.dungeontrain.block.EngineStarBlock
            || state.getBlock() instanceof games.brennan.dungeontrain.block.mail.MailboxBlock;
    }

    // ---- plot-chunk read helpers (mirrors CarriageDeck.blockInPlot) ----

    private static BlockState blockInPlot(LevelPlot plot, BlockPos shipLocal) {
        LevelChunk chunk = chunkAt(plot, shipLocal);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(shipLocal);
    }

    private static BlockEntity beInPlot(LevelPlot plot, BlockPos shipLocal) {
        LevelChunk chunk = chunkAt(plot, shipLocal);
        return chunk == null ? null : chunk.getBlockEntity(shipLocal);
    }

    private static LevelChunk chunkAt(LevelPlot plot, BlockPos shipLocal) {
        return CarriageDeck.chunkInPlot(plot, shipLocal);
    }
}
