package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.BuilderPhotoPaths;
import games.brennan.dungeontrain.template.Template;
import games.brennan.dungeontrain.track.PillarAdjunct;
import games.brennan.dungeontrain.track.PillarSection;
import games.brennan.dungeontrain.track.TrackPlacer;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.CarriageVariantRegistry;
import games.brennan.dungeontrain.tunnel.TunnelPlacer;
import games.brennan.dungeontrain.tunnel.TunnelPlacer.TunnelVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;

import javax.annotation.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server-side dirty / unpromoted scanner for editor plots. Used by the
 * worldspace command menu's category-switch confirmation screen so the
 * player can see which templates are about to be re-stamped (and lose
 * in-world edits) before {@link EditorCategory#clearAllPlots} runs.
 *
 * <p>"Unsaved" means the live block geometry of a plot differs from
 * the snapshot {@link EditorPlotSnapshots} took right after the plot
 * was last stamped (or saved). Comparing against a snapshot — rather
 * than against the saved NBT — is what makes the dirty check stable
 * against stamp-time differences: parts overlay drift, sidecar variant
 * additions, parts template changes from another worktree, etc. all
 * produce the same stamped state on every entry, so a freshly-stamped
 * plot reads as clean even when the saved NBT no longer reflects what
 * the stamp pass produces.
 *
 * <p>Variant cells (positions tracked by the per-category sidecar —
 * {@link CarriageVariantBlocks}, {@link CarriageContentsVariantBlocks})
 * are skipped because the {@link VariantEditorPreviewTicker} cycles
 * them every 1–3 seconds; comparing the live state at those positions
 * to the snapshot's frozen frame would false-positive on every cycle.
 *
 * <p>A plot whose variant sidecar changed since that snapshot is unsaved too
 * ({@link EditorPlotSnapshots#sidecarEdited}) — the pool is written to disk on
 * every edit, but the author still expects a Save to follow it, and the
 * block compare skips exactly those cells.
 *
 * <p>"Unpromoted" means the config-dir copy of the NBT differs from
 * the bundled source-tree copy — only meaningful in DevMode and only
 * for built-in models that have a bundled tier.
 *
 * <p>Plots that have never been stamped this session (e.g. immediately
 * after a server restart, or for a variant the player hasn't entered)
 * have no snapshot and are reported as clean. The next {@code /dt
 * editor &lt;cat&gt;} stamp will populate the snapshot and make
 * subsequent checks accurate.
 */
public final class EditorDirtyCheck {

    private static final Logger LOGGER = LogUtils.getLogger();

    private EditorDirtyCheck() {}

    /** One row's worth of dirty / unpromoted state for the UI list. */
    public record DirtyEntry(String categoryId, String modelId, String displayName,
                             boolean isUnsaved, boolean isUnpromoted) {}

    /**
     * Scan every model in CARRIAGES and CONTENTS. Returns rows that have
     * unsaved edits relative to their post-stamp snapshot, plus rows
     * whose config-dir NBT differs from the source-tree copy when DevMode
     * is on.
     */
    public static List<DirtyEntry> findDirty(ServerLevel overworld, CarriageDims dims) {
        return scanAll(overworld, dims);
    }

    /**
     * {@link #findDirty} counting only what an author must have done: blocks and variant cells.
     * Mobs and decorations are left out, because a live mob walking out of its plot reads exactly
     * like one the author removed. For guards that would otherwise refuse over a plot nobody
     * touched; a warning that only names plots should use {@link #findDirty}.
     */
    public static List<DirtyEntry> findDirtyBlocksOnly(ServerLevel overworld, CarriageDims dims) {
        ignoreDecor = true;
        try {
            return scanAll(overworld, dims);
        } finally {
            ignoreDecor = false;
        }
    }

    /** Set only inside {@link #findDirtyBlocksOnly}. Server thread only, like every scan here. */
    private static boolean ignoreDecor;

    private static List<DirtyEntry> scanAll(ServerLevel overworld, CarriageDims dims) {
        List<DirtyEntry> out = new ArrayList<>();
        boolean devmode = EditorDevMode.isEnabled();

        scanWhole(overworld, dims, devmode, out);
        scanCarriages(overworld, dims, devmode, out);
        scanContents(overworld, dims, devmode, out);
        scanTrackTiles(overworld, dims, devmode, out);
        scanPillarSections(overworld, dims, devmode, out);
        scanAdjuncts(overworld, dims, devmode, out);
        scanTunnels(overworld, dims, devmode, out);
        scanPortalRooms(overworld, dims, devmode, out);
        scanChunkFrames(overworld, out);
        scanBuildings(overworld, out);
        scanWorkbench(overworld, out);

        return out;
    }

    /**
     * The Whole section's rows — rooms under {@code "whole"}, groups under {@code "whole_group"},
     * each keyed by its bare id. No variant sidecar to skip: a whole template is stamped verbatim.
     */
    private static void scanWhole(ServerLevel level, CarriageDims dims, boolean devmode,
                                  List<DirtyEntry> out) {
        for (games.brennan.dungeontrain.template.Template model : EditorCategory.WHOLE.models()) {
            BlockPos origin = WholeCarriageEditor.plotOrigin(model, dims);
            if (origin == null) continue;
            games.brennan.dungeontrain.train.WholeKind kind = WholeCarriageEditor.kindOf(model);
            if (kind == null) continue;
            String key = WholeCarriageEditor.snapshotKey(kind, model.id());
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);
            Vec3i fp = model.plotSize(dims);
            Set<BlockPos> skip = variantCellPositions(WholeVariantBlocks.loadFor(kind, model.id(), fp).entries());
            boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                || (snapshot != null && !regionMatchesSnapshot(key, level, origin,
                    fp.getX(), fp.getY(), fp.getZ(), snapshot, skip));
            java.nio.file.Path userFile = switch (kind) {
                case GROUP -> CarriageGroupTemplateStore.fileForId(model.id());
                case HALF -> WholeHalfTemplateStore.fileForId(model.id());
                case ROOM -> WholeCarriageTemplateStore.fileForId(model.id());
            };
            java.nio.file.Path sourceFile = switch (kind) {
                case GROUP -> CarriageGroupTemplateStore.sourceFileForId(model.id());
                case HALF -> WholeHalfTemplateStore.sourceFileForId(model.id());
                case ROOM -> WholeCarriageTemplateStore.sourceFileForId(model.id());
            };
            boolean unpromoted = devmode && model.isBuiltin() && WholeCarriageTemplateStore.sourceTreeAvailable()
                && !filesEqualOrAbsent(userFile, sourceFile);
            if (unsaved || unpromoted) {
                out.add(new DirtyEntry(WholeCarriageEditor.categoryIdOf(kind), model.id(), model.displayName(), unsaved, unpromoted));
            }
        }
    }

    private static void scanCarriages(ServerLevel level, CarriageDims dims, boolean devmode,
                                      List<DirtyEntry> out) {
        for (CarriageVariant v : CarriageVariantRegistry.allVariants()) {
            BlockPos origin = CarriageEditor.plotOrigin(v, dims);
            if (origin == null) continue;
            String key = EditorPlotSnapshots.key("carriages", v.id());
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

            // The variant's own box — a carriage-sized compare would miss every unsaved edit past
            // x=8 in the longer portal corridor and report it clean.
            CarriageDims box = CarriageEditor.plotDims(v, dims);
            Set<BlockPos> skip = variantCellPositions(CarriageVariantBlocks.loadFor(v, box).entries());
            boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                || (snapshot != null && !regionMatchesSnapshot(key, level, origin,
                    box.length(), box.height(), box.width(),
                    snapshot, skip));

            boolean unpromoted = devmode
                && (v instanceof CarriageVariant.Builtin builtin)
                && CarriageTemplateStore.sourceTreeAvailable()
                && !filesEqualOrAbsent(CarriageTemplateStore.fileFor(v),
                    CarriageTemplateStore.sourceFileFor(builtin.type()));

            if (unsaved || unpromoted) {
                out.add(new DirtyEntry("carriages", v.id(), v.id(), unsaved, unpromoted));
            }
        }
    }

    private static void scanContents(ServerLevel level, CarriageDims dims, boolean devmode,
                                     List<DirtyEntry> out) {
        for (CarriageContents c : CarriageContentsEditor.residentContents()) {
            BlockPos origin = CarriageContentsEditor.plotOrigin(c, dims);
            if (origin == null) continue;

            // Snapshots for contents are keyed to the INTERIOR region so the
            // shell isn't part of the diff (matches the save's capture region).
            BlockPos interiorOrigin = origin.offset(1, 1, 1);
            Vec3i interior = CarriageContentsPlacer.interiorSizeFor(c, dims);
            String key = EditorPlotSnapshots.key("contents", c.id());
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

            Set<BlockPos> skip = variantCellPositions(
                CarriageContentsVariantBlocks.loadFor(c, interior).entries());
            boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                || (snapshot != null && !regionMatchesSnapshot(key, level, interiorOrigin,
                    interior.getX(), interior.getY(), interior.getZ(),
                    snapshot, skip));

            // Contents has no separate bundled tier — the editor's save command
            // write-throughs handle source promotion in one step.
            if (unsaved) {
                out.add(new DirtyEntry("contents", c.id(), c.id(), true, false));
            }
        }
    }

    private static void scanTrackTiles(ServerLevel level, CarriageDims dims, boolean devmode,
                                       List<DirtyEntry> out) {
        for (String name : TrackVariantRegistry.namesFor(TrackKind.TILE)) {
            BlockPos origin = games.brennan.dungeontrain.editor.TrackSidePlots.plotOrigin(TrackKind.TILE, name, dims);
            String key = TrackEditor.snapshotKey(name);
            java.util.Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

            Vec3i fp = new Vec3i(TrackPlacer.TILE_LENGTH, TrackPlacer.HEIGHT, dims.width());
            Set<BlockPos> skip = variantCellPositions(
                TrackVariantBlocks.loadFor(TrackKind.TILE, name, fp).entries());
            boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                || (snapshot != null && !regionMatchesSnapshot(key, level, origin, fp.getX(), fp.getY(), fp.getZ(), snapshot, skip));

            boolean unpromoted = devmode
                && games.brennan.dungeontrain.track.variant.TrackVariantStore.sourceTreeAvailable()
                && !filesEqualOrAbsent(
                    games.brennan.dungeontrain.track.variant.TrackVariantStore.fileFor(TrackKind.TILE, name),
                    games.brennan.dungeontrain.track.variant.TrackVariantStore.sourceFileFor(TrackKind.TILE, name));

            if (unsaved || unpromoted) {
                String display = TrackKind.DEFAULT_NAME.equals(name) ? "track" : "track / " + name;
                out.add(new DirtyEntry("tracks", "track." + name, display, unsaved, unpromoted));
            }
        }
    }

    private static void scanPillarSections(ServerLevel level, CarriageDims dims, boolean devmode,
                                           List<DirtyEntry> out) {
        for (PillarSection section : PillarSection.values()) {
            TrackKind kind = PillarTemplateStore.pillarKind(section);
            for (String name : TrackVariantRegistry.namesFor(kind)) {
                BlockPos origin = PillarEditor.plotOrigin(new games.brennan.dungeontrain.template.PillarTemplateId(section, name), dims);
                String key = PillarEditor.sectionSnapshotKey(section, name);
                java.util.Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

                Vec3i fp = new Vec3i(1, section.height(), dims.width());
                Set<BlockPos> skip = variantCellPositions(
                    TrackVariantBlocks.loadFor(kind, name, fp).entries());
                boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                    || (snapshot != null && !regionMatchesSnapshot(key, level, origin, fp.getX(), fp.getY(), fp.getZ(), snapshot, skip));

                boolean unpromoted = devmode
                    && games.brennan.dungeontrain.track.variant.TrackVariantStore.sourceTreeAvailable()
                    && !filesEqualOrAbsent(
                        games.brennan.dungeontrain.track.variant.TrackVariantStore.fileFor(kind, name),
                        games.brennan.dungeontrain.track.variant.TrackVariantStore.sourceFileFor(kind, name));

                if (unsaved || unpromoted) {
                    String display = TrackKind.DEFAULT_NAME.equals(name)
                        ? "pillar / " + section.id()
                        : "pillar / " + section.id() + " / " + name;
                    out.add(new DirtyEntry("tracks",
                        "pillar_" + section.id() + "." + name, display, unsaved, unpromoted));
                }
            }
        }
    }

    private static void scanAdjuncts(ServerLevel level, CarriageDims dims, boolean devmode,
                                     List<DirtyEntry> out) {
        for (PillarAdjunct adjunct : PillarAdjunct.values()) {
            TrackKind kind = PillarTemplateStore.adjunctKind(adjunct);
            for (String name : TrackVariantRegistry.namesFor(kind)) {
                BlockPos origin = PillarEditor.plotOriginAdjunct(new games.brennan.dungeontrain.template.PillarAdjunctTemplateId(adjunct, name), dims);
                String key = PillarEditor.adjunctSnapshotKey(adjunct, name);
                java.util.Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

                // The variant's own size: a stairs platform is as big as its author made it.
                Vec3i fp = TrackSidePlots.footprint(kind, name, dims);
                Set<BlockPos> skip = variantCellPositions(
                    TrackVariantBlocks.loadFor(kind, name, fp).entries());
                boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                    || games.brennan.dungeontrain.track.variant.FreeSizeTemplates.hasPending(kind, name)
                    || (snapshot != null && !regionMatchesSnapshot(key, level, origin, fp.getX(), fp.getY(), fp.getZ(), snapshot, skip));

                boolean unpromoted = devmode
                    && games.brennan.dungeontrain.track.variant.TrackVariantStore.sourceTreeAvailable()
                    && !filesEqualOrAbsent(
                        games.brennan.dungeontrain.track.variant.TrackVariantStore.fileFor(kind, name),
                        games.brennan.dungeontrain.track.variant.TrackVariantStore.sourceFileFor(kind, name));

                if (unsaved || unpromoted) {
                    String display = TrackKind.DEFAULT_NAME.equals(name)
                        ? adjunct.id()
                        : adjunct.id() + " / " + name;
                    out.add(new DirtyEntry("tracks",
                        "adjunct_" + adjunct.id() + "." + name, display, unsaved, unpromoted));
                }
            }
        }
    }

    private static void scanTunnels(ServerLevel level, CarriageDims dims, boolean devmode,
                                    List<DirtyEntry> out) {
        for (TunnelVariant variant : TunnelVariant.values()) {
            TrackKind kind = games.brennan.dungeontrain.editor.TunnelTemplateStore.tunnelKind(variant);
            for (String name : TrackVariantRegistry.namesFor(kind)) {
                BlockPos origin = TunnelEditor.plotOrigin(new games.brennan.dungeontrain.template.TunnelTemplateId(variant, name));
                String key = TunnelEditor.tunnelSnapshotKey(variant, name);
                java.util.Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

                Vec3i fp = new Vec3i(TunnelPlacer.LENGTH, TunnelPlacer.HEIGHT, TunnelPlacer.WIDTH);
                Set<BlockPos> skip = variantCellPositions(
                    TrackVariantBlocks.loadFor(kind, name, fp).entries());
                boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                    || (snapshot != null && !regionMatchesSnapshot(key, level, origin, fp.getX(), fp.getY(), fp.getZ(), snapshot, skip));

                if (unsaved) {
                    String tunnelLabel = variant.name().toLowerCase(java.util.Locale.ROOT);
                    String display = TrackKind.DEFAULT_NAME.equals(name)
                        ? "tunnel / " + tunnelLabel
                        : "tunnel / " + tunnelLabel + " / " + name;
                    out.add(new DirtyEntry("tracks",
                        "tunnel_" + tunnelLabel + "." + name, display, true, false));
                }
            }
        }
    }

    /** Frame plots: the live blocks against the baseline taken at stamp and at save, plus sidecar edits. */
    private static void scanChunkFrames(ServerLevel level, List<DirtyEntry> out) {
        for (String name : games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry.names()) {
            Vec3i size = ChunkFrameEditor.plotSize(name);
            String key = ChunkFrameEditor.snapshotKey(name);
            if (!EditorPlotSnapshots.has(key) && !EditorPlotSnapshots.sidecarEdited(key)) continue;
            BlockPos origin = ChunkFrameEditor.registeredPlotOrigin(name);
            if (origin == null) continue;
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);
            Set<BlockPos> skip = variantCellPositions(
                games.brennan.dungeontrain.portal.chunkframe.ChunkFrameVariants.loadFor(name).entries());
            boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                || (snapshot != null && !regionMatchesSnapshot(key, level, origin, size.getX(), size.getY(), size.getZ(), snapshot, skip));
            if (unsaved) {
                out.add(new DirtyEntry(PlotCategory.CHUNK_FRAMES.id(), ChunkFrameEditor.MODEL_ID + "." + name,
                    "frame / " + name, true, false));
            }
        }
    }

    /** Building plots: the live blocks against the baseline taken at stamp and at save, plus an unsaved resize. */
    private static void scanBuildings(ServerLevel level, List<DirtyEntry> out) {
        for (String name : games.brennan.dungeontrain.building.BuildingRegistry.names()) {
            String key = BuildingEditor.snapshotKey(name);
            boolean resized = games.brennan.dungeontrain.building.BuildingSizes.hasPending(name);
            if (!EditorPlotSnapshots.has(key) && !resized) continue;
            BlockPos origin = BuildingEditor.registeredPlotOrigin(name);
            if (origin == null) continue;
            Vec3i size = games.brennan.dungeontrain.building.BuildingSizes.sizeOf(name);
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);
            boolean unsaved = resized || (snapshot != null
                && !regionMatchesSnapshot(key, level, origin, size.getX(), size.getY(), size.getZ(), snapshot, Set.of()));
            if (unsaved) {
                out.add(new DirtyEntry(PlotCategory.BUILDINGS.id(),
                    games.brennan.dungeontrain.building.Buildings.MODEL_ID + "." + name, "building / " + name, true, false));
            }
        }
    }

    /** Staged builds whose plot no longer matches the staged snapshot. */
    private static void scanWorkbench(ServerLevel level, List<DirtyEntry> out) {
        for (games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild build
                : games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore.list()) {
            String key = WorkbenchEditor.snapshotKey(build.stagedId());
            if (!EditorPlotSnapshots.has(key)) continue;
            BlockPos origin = WorkbenchEditor.plotOrigin(level, build.stagedId());
            if (origin == null) continue;
            Vec3i size = build.size();
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);
            if (snapshot != null && !regionMatchesSnapshot(key, level, origin, size.getX(), size.getY(), size.getZ(),
                    snapshot, Set.of())) {
                out.add(new DirtyEntry(PlotCategory.WORKBENCH.id(), build.stagedId(),
                    "workbench / " + build.stagedId(), true, false));
            }
        }
    }

    private static void scanPortalRooms(ServerLevel level, CarriageDims dims, boolean devmode,
                                        List<DirtyEntry> out) {
        for (String name : TrackVariantRegistry.namesFor(TrackKind.PORTAL_ROOM)) {
            String key = PortalRoomEditor.snapshotKey(name);
            // Nothing below can report a room with no snapshot, no sidecar edit and no pending size:
            // the block compare needs a snapshot, and a resize always goes through
            // PortalRoomSizes.pending. Skipping here matters because plotOrigin and sizeOf each
            // read every room's template on a cold cache — seconds on the server thread for rooms
            // that are not even standing in the world.
            if (!EditorPlotSnapshots.has(key) && !EditorPlotSnapshots.sidecarEdited(key)
                    && !games.brennan.dungeontrain.portal.PortalRoomSizes.hasPending(name)) {
                continue;
            }
            BlockPos origin = PortalRoomEditor.plotOrigin(name, dims);
            Map<BlockPos, BlockState> snapshot = EditorPlotSnapshots.get(key);

            // Load the template BEFORE reading the plot size. A room's size lives in its template
            // and nowhere else, and PortalRoomSizes answers with the built-in room's footprint until
            // that load has happened — so reading plotSize first sized every not-yet-loaded room at
            // 11x7x13, which both cropped its variant sidecar and reported a clean room as resized.
            Vec3i saved = PortalRoomTemplateStore.sizeOf(level, name, dims);

            Vec3i fp = PortalRoomEditor.plotSize(name, dims);
            Set<BlockPos> skip = variantCellPositions(
                TrackVariantBlocks.loadFor(TrackKind.PORTAL_ROOM, name, fp).entries());
            boolean unsaved = EditorPlotSnapshots.sidecarEdited(key)
                || (snapshot != null && !regionMatchesSnapshot(key, level, origin, fp.getX(), fp.getY(), fp.getZ(), snapshot, skip));

            // A resize is an unsaved change the block compare cannot see: it re-stamps the plot and
            // re-takes the snapshot, so the live blocks match their baseline exactly while the plot
            // stands at a size no saved template has. Only /dt save makes a size permanent, and
            // without this the panel would report a resized room as clean.
            boolean resized = !fp.equals(saved);

            if (unsaved || resized) {
                out.add(new DirtyEntry("portals", "portal_room." + name,
                    "dimensional carriage / " + name, true, false));
            }
        }
    }

    /**
     * Position-by-position compare of the live world region against
     * {@code snapshot}. Skips {@code skip} positions (variant cells —
     * preview ticker cycles them) and treats absent snapshot keys as
     * "expected = AIR".
     */
    private static boolean regionMatchesSnapshot(String key, ServerLevel level, BlockPos origin,
                                                 int length, int height, int width,
                                                 Map<BlockPos, BlockState> snapshot,
                                                 Set<BlockPos> skip) {
        // Decoration first, because it is cheap and because it is the half the position walk below
        // structurally cannot see: an item frame is an entity, so hanging one leaves every
        // BlockState in the plot exactly as the stamp left it.
        if (!ignoreDecor && !EditorPlotSnapshots.decorMatches(key, level, origin, length, height, width)) return false;
        // Every stamped plot is walked on each request, millions of cells in all, so the walk
        // allocates nothing: one cursor for the local position (a mutable position equals and
        // hashes as the BlockPos the snapshot is keyed by), one for the world position, and the
        // chunk fetched once per column instead of once per block.
        boolean noSkips = skip.isEmpty();
        BlockPos.MutableBlockPos local = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos world = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < length; dx++) {
            int x = origin.getX() + dx;
            for (int dz = 0; dz < width; dz++) {
                int z = origin.getZ() + dz;
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(x >> 4, z >> 4);
                for (int dy = 0; dy < height; dy++) {
                    local.set(dx, dy, dz);
                    if (!noSkips && skip.contains(local)) continue;
                    BlockState live = chunk.getBlockState(world.set(x, origin.getY() + dy, z));
                    BlockState exp = snapshot.get(local);
                    if (exp == null) {
                        if (!live.isAir()) return false;
                    } else if (!sameForAuthor(exp, live)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Whether {@code live} is what the stamp left, as far as an author is concerned. Leaves work out
     * their own distance to a log a few ticks after they are placed, so a stamped tree read as
     * edited without anyone touching it (and its interior refused every New before it): that one
     * property is not compared.
     */
    static boolean sameForAuthor(BlockState expected, BlockState live) {
        if (expected.equals(live)) return true;
        if (expected.getBlock() != live.getBlock()) return false;
        var distance = net.minecraft.world.level.block.state.properties.BlockStateProperties.DISTANCE;
        return expected.hasProperty(distance)
            && expected.setValue(distance, live.getValue(distance)).equals(live);
    }

    /**
     * Per-template diff used by the changes-list drilldown. Returns the
     * (relative {@link BlockPos}, expected, live) triples where the live
     * world differs from the post-stamp snapshot. Empty when the template
     * is clean or when no snapshot exists. Walks the same regions /
     * variant-cell skip rules as {@link #findDirty}.
     */
    public static List<DiffEntry> findChanges(ServerLevel overworld, CarriageDims dims,
                                              String categoryId, String modelId) {
        List<DiffEntry> out = new ArrayList<>(findBlockChanges(overworld, dims, categoryId, modelId));
        String key = snapshotKeyFor(categoryId, modelId);
        if (key != null && EditorPlotSnapshots.sidecarEdited(key)) {
            Set<BlockPos> cells = EditorPlotSnapshots.sidecarEdits(key);
            if (cells.isEmpty()) {
                out.add(new DiffEntry(BlockPos.ZERO, "variant settings", "edited"));
            }
            for (BlockPos cell : cells) {
                String label = EditorPlotSnapshots.editLabel(key, cell);
                out.add(new DiffEntry(cell, label == null ? "variants" : label, "edited"));
            }
        }
        return out;
    }

    /** The block half of {@link #findChanges}. */
    private static List<DiffEntry> findBlockChanges(ServerLevel overworld, CarriageDims dims,
                                                    String categoryId, String modelId) {
        List<DiffEntry> out = new ArrayList<>();
        if ("whole".equals(categoryId) || "whole_group".equals(categoryId) || "whole_half".equals(categoryId)) {
            games.brennan.dungeontrain.train.WholeKind kind = "whole_group".equals(categoryId)
                ? games.brennan.dungeontrain.train.WholeKind.GROUP
                : "whole_half".equals(categoryId) ? games.brennan.dungeontrain.train.WholeKind.HALF
                : games.brennan.dungeontrain.train.WholeKind.ROOM;
            games.brennan.dungeontrain.template.Template model = WholeTemplateNew.template(kind, modelId);
            BlockPos origin = WholeCarriageEditor.plotOrigin(model, dims);
            if (origin == null) return out;
            Vec3i fp = model.plotSize(dims);
            Set<BlockPos> skip = variantCellPositions(WholeVariantBlocks.loadFor(kind, modelId, fp).entries());
            collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                EditorPlotSnapshots.get(WholeCarriageEditor.snapshotKey(kind, modelId)), skip, out);
            return out;
        }
        if ("workbench".equals(categoryId)) {
            BlockPos origin = WorkbenchEditor.plotOrigin(overworld, modelId);
            if (origin == null) return out;
            Vec3i fp = WorkbenchEditor.plotSize(modelId);
            collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                EditorPlotSnapshots.get(WorkbenchEditor.snapshotKey(modelId)), Set.of(), out);
            return out;
        }
        if ("carriages".equals(categoryId)) {
            CarriageVariant variant = CarriageVariantRegistry.find(modelId).orElse(null);
            if (variant == null) return out;
            BlockPos origin = CarriageEditor.plotOrigin(variant, dims);
            if (origin == null) return out;
            String key = EditorPlotSnapshots.key("carriages", modelId);
            CarriageDims box = CarriageEditor.plotDims(variant, dims);
            Set<BlockPos> skip = variantCellPositions(CarriageVariantBlocks.loadFor(variant, box).entries());
            collectDiffs(overworld, origin, box.length(), box.height(), box.width(),
                EditorPlotSnapshots.get(key), skip, out);
            return out;
        }
        if ("contents".equals(categoryId)) {
            CarriageContents contents = CarriageContentsRegistry.allContents().stream()
                .filter(c -> c.id().equals(modelId)).findFirst().orElse(null);
            if (contents == null) return out;
            BlockPos origin = CarriageContentsEditor.plotOrigin(contents, dims);
            if (origin == null) return out;
            BlockPos interiorOrigin = origin.offset(1, 1, 1);
            Vec3i interior = CarriageContentsPlacer.interiorSizeFor(contents, dims);
            String key = EditorPlotSnapshots.key("contents", modelId);
            Set<BlockPos> skip = variantCellPositions(
                CarriageContentsVariantBlocks.loadFor(contents, interior).entries());
            collectDiffs(overworld, interiorOrigin, interior.getX(), interior.getY(), interior.getZ(),
                EditorPlotSnapshots.get(key), skip, out);
            return out;
        }
        if ("tracks".equals(categoryId) && modelId.contains(".")) {
            int sep = modelId.indexOf('.');
            String prefix = modelId.substring(0, sep);
            String name = modelId.substring(sep + 1);
            if ("track".equals(prefix)) {
                BlockPos origin = games.brennan.dungeontrain.editor.TrackSidePlots.plotOrigin(TrackKind.TILE, name, dims);
                Vec3i fp = new Vec3i(TrackPlacer.TILE_LENGTH, TrackPlacer.HEIGHT, dims.width());
                Set<BlockPos> skip = variantCellPositions(TrackVariantBlocks.loadFor(TrackKind.TILE, name, fp).entries());
                collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                    EditorPlotSnapshots.get(TrackEditor.snapshotKey(name)), skip, out);
            } else if (prefix.startsWith("pillar_")) {
                PillarSection sec;
                try {
                    sec = PillarSection.valueOf(prefix.substring("pillar_".length()).toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException e) { return out; }
                BlockPos origin = PillarEditor.plotOrigin(new games.brennan.dungeontrain.template.PillarTemplateId(sec, name), dims);
                Vec3i fp = new Vec3i(1, sec.height(), dims.width());
                TrackKind kind = PillarTemplateStore.pillarKind(sec);
                Set<BlockPos> skip = variantCellPositions(TrackVariantBlocks.loadFor(kind, name, fp).entries());
                collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                    EditorPlotSnapshots.get(PillarEditor.sectionSnapshotKey(sec, name)), skip, out);
            } else if (prefix.startsWith("adjunct_")) {
                PillarAdjunct adj;
                try {
                    adj = PillarAdjunct.valueOf(prefix.substring("adjunct_".length()).toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException e) { return out; }
                BlockPos origin = PillarEditor.plotOriginAdjunct(new games.brennan.dungeontrain.template.PillarAdjunctTemplateId(adj, name), dims);
                TrackKind kind = PillarTemplateStore.adjunctKind(adj);
                Vec3i fp = TrackSidePlots.footprint(kind, name, dims);
                Set<BlockPos> skip = variantCellPositions(TrackVariantBlocks.loadFor(kind, name, fp).entries());
                collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                    EditorPlotSnapshots.get(PillarEditor.adjunctSnapshotKey(adj, name)), skip, out);
            } else if (prefix.startsWith("tunnel_")) {
                TunnelVariant tv;
                try {
                    tv = TunnelVariant.valueOf(prefix.substring("tunnel_".length()).toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException e) { return out; }
                BlockPos origin = TunnelEditor.plotOrigin(new games.brennan.dungeontrain.template.TunnelTemplateId(tv, name));
                Vec3i fp = new Vec3i(TunnelPlacer.LENGTH, TunnelPlacer.HEIGHT, TunnelPlacer.WIDTH);
                TrackKind kind = games.brennan.dungeontrain.editor.TunnelTemplateStore.tunnelKind(tv);
                Set<BlockPos> skip = variantCellPositions(TrackVariantBlocks.loadFor(kind, name, fp).entries());
                collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                    EditorPlotSnapshots.get(TunnelEditor.tunnelSnapshotKey(tv, name)), skip, out);
            }
        }
        if ("portals".equals(categoryId) && modelId.contains(".")) {
            String name = modelId.substring(modelId.indexOf('.') + 1);
            BlockPos origin = PortalRoomEditor.plotOrigin(name, dims);
            // Primes PortalRoomSizes before plotSize is read — see scanPortalRooms.
            PortalRoomTemplateStore.sizeOf(overworld, name, dims);
            Vec3i fp = PortalRoomEditor.plotSize(name, dims);
            Set<BlockPos> skip = variantCellPositions(
                TrackVariantBlocks.loadFor(TrackKind.PORTAL_ROOM, name, fp).entries());
            collectDiffs(overworld, origin, fp.getX(), fp.getY(), fp.getZ(),
                EditorPlotSnapshots.get(PortalRoomEditor.snapshotKey(name)), skip, out);
        }
        return out;
    }

    /** One row in the per-template changes drilldown. {@code expected} is the snapshot's state, blank for "was air". */
    public record DiffEntry(BlockPos localPos, String expectedDescription, String liveDescription) {}

    private static void collectDiffs(ServerLevel level, BlockPos origin,
                                     int length, int height, int width,
                                     java.util.Map<BlockPos, BlockState> snapshot,
                                     Set<BlockPos> skip,
                                     List<DiffEntry> out) {
        if (snapshot == null) return;
        for (int dx = 0; dx < length; dx++) {
            for (int dy = 0; dy < height; dy++) {
                for (int dz = 0; dz < width; dz++) {
                    BlockPos local = new BlockPos(dx, dy, dz);
                    if (skip.contains(local)) continue;
                    BlockState live = level.getBlockState(origin.offset(dx, dy, dz));
                    BlockState exp = snapshot.get(local);
                    if (exp == null) {
                        if (!live.isAir()) {
                            out.add(new DiffEntry(local, "air", describe(live)));
                        }
                    } else if (!sameForAuthor(exp, live)) {
                        out.add(new DiffEntry(local, describe(exp), describe(live)));
                    }
                }
            }
        }
    }

    /** Compact human-friendly state description (registry id, no namespace). */
    private static String describe(BlockState state) {
        if (state.isAir()) return "air";
        net.minecraft.resources.ResourceLocation rl =
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path = rl == null ? state.getBlock().toString() : rl.getPath();
        return path;
    }

    /**
     * Unsaved-only modelIds within {@code category}, keyed the same way
     * {@link DirtyEntry#modelId()} keys are produced by the scan passes.
     * Lets save-all consult one set per category rather than scanning
     * the dirty list once per template. Skips entries flagged purely as
     * {@link DirtyEntry#isUnpromoted()} — those reflect a config-vs-source
     * mismatch, not an in-world edit, and shouldn't expand the save set.
     */
    public static Set<String> unsavedModelIds(ServerLevel overworld, CarriageDims dims,
                                              String categoryId) {
        Set<String> out = new HashSet<>();
        for (DirtyEntry e : findDirty(overworld, dims)) {
            if (!e.isUnsaved()) continue;
            if (!e.categoryId().equals(categoryId)) continue;
            out.add(e.modelId());
        }
        return out;
    }

    /**
     * The {@link DirtyEntry#modelId()} key the dirty scan produces for {@code model} —
     * {@link Template#dirtyKey()} — so save-all can membership-test {@link #unsavedModelIds}
     * directly. Null for parts and official Lost City buildings, which no scan pass covers; callers
     * keep their existing filter (e.g. empty-plot) for those.
     */
    public static String dirtyKeyFor(Template model) {
        return model.dirtyKey().orElse(null);
    }

    /**
     * As {@link #dirtyKeyFor(Template)}, from the kind a <em>relay download</em> carries — which is
     * all a build has before it is installed, so the three strings are resolved to a template first
     * ({@link RelayTemplates#resolve}).
     *
     * <p>A carriage group answers its id here, as its Whole row does: the scan does emit group rows
     * (under {@code whole_group}). The download path still never prompts for one, because
     * {@code BuilderRelayKinds.categoryIdFor} has no editor category for a group — that is the
     * fact that decides it, not a second key.</p>
     *
     * @return null when there is nothing to compare against — a kind with no plot of its own, or
     *         a track sub-kind this build of the mod does not know. A null key means no prompt.
     */
    public static String dirtyKeyFor(BuilderPhotoPaths.Kind kind, String subKind, String id) {
        return RelayTemplates.resolve(kind, subKind, id).flatMap(Template::dirtyKey).orElse(null);
    }

    /**
     * The {@link EditorPlotSnapshots} key a track-side plot's baseline is stored under —
     * {@link Template#snapshotKey()} of the kind's template, so a sidecar edit on a
     * {@code BlockVariantPlot.TrackPlot} lands on the row the scan will read.
     */
    @Nullable
    public static String snapshotKeyFor(@Nullable TrackKind kind, String name) {
        if (kind == null || name == null) return null;
        return RelayTemplates.trackSide(kind, name).snapshotKey().orElse(null);
    }

    /**
     * As {@link #snapshotKeyFor(TrackKind, String)}, from a scan row's
     * ({@link DirtyEntry#categoryId()}, {@link DirtyEntry#modelId()}) — what the changes-list
     * drilldown has in hand. Null for a row shape the scan never emits.
     */
    @Nullable
    static String snapshotKeyFor(String categoryId, String modelId) {
        return TemplateDirtyKeys.parse(categoryId, modelId).flatMap(Template::snapshotKey).orElse(null);
    }

    private static Set<BlockPos> variantCellPositions(List<CarriageVariantBlocks.Entry> entries) {
        if (entries == null || entries.isEmpty()) return java.util.Collections.emptySet();
        Set<BlockPos> out = new HashSet<>(entries.size());
        for (CarriageVariantBlocks.Entry e : entries) {
            out.add(e.localPos());
        }
        return out;
    }

    /**
     * True iff both files exist with identical bytes, OR both are absent.
     */
    private static boolean filesEqualOrAbsent(Path a, Path b) {
        boolean aExists = Files.isRegularFile(a);
        boolean bExists = Files.isRegularFile(b);
        if (!aExists && !bExists) return true;
        if (!aExists || !bExists) return false;
        try {
            return java.util.Arrays.equals(Files.readAllBytes(a), Files.readAllBytes(b));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] EditorDirtyCheck: file compare failed for {} vs {}", a, b, e);
            return false;
        }
    }
}
