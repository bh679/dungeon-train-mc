package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.net.EditorPlotLabelsPacket;
import games.brennan.dungeontrain.net.EditorRosterPacket;
import games.brennan.dungeontrain.net.EditorTypeMenusPacket;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantGroup;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsGroup;
import games.brennan.dungeontrain.train.CarriagePartKind;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.CarriageVariantRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every template in every editor category at once — what the inventory-style editor screen
 * browses.
 *
 * <p>The world-space type menus ({@link EditorTypeMenus}) describe one stamped category and hang
 * their rows on world anchors. The inventory screen shows all four categories with no anchors, so
 * it asks for this instead. Both are built from the same per-row helpers in
 * {@link EditorTypeMenus}, which is what keeps a template's weight, gate, stage links, provenance
 * and sub-variants identical between the two surfaces.</p>
 *
 * <p>Server side: reads the registries and the config-dir sidecars, so it runs where the stamping
 * commands run and answers the same on a dedicated server as in single-player.</p>
 */
public final class EditorRoster {

    private EditorRoster() {}

    /** Every group of every category, in the order the screen's tabs and type strips show them. */
    public static List<EditorRosterPacket.Group> all() {
        return all(null);
    }

    /**
     * The roster, with each template's relay row attached where {@code overworld}'s world data
     * records one — what lets the previewer page through the versions the relay kept of it. Null
     * attaches none.
     */
    public static List<EditorRosterPacket.Group> all(net.minecraft.server.level.ServerLevel overworld) {
        RELAY_ROWS.set(overworld == null ? null
            : games.brennan.dungeontrain.world.DungeonTrainWorldData.get(overworld).builderRelayBuilds());
        ROOM_DIMS.set(overworld == null ? null
            : games.brennan.dungeontrain.world.DungeonTrainWorldData.get(overworld).dims());
        try {
            List<EditorRosterPacket.Group> out = new ArrayList<>();
            addWhole(out);
            addCarriages(out);
            addParts(out);
            addContents(out);
            addTracks(out);
            addPortals(out);
            addChunkFrames(out);
            addBuildings(out);
            addWorkbench(out);
            return out;
        } finally {
            RELAY_ROWS.set(null);
            ROOM_DIMS.set(null);
        }
    }

    /**
     * Every Stage with the blocks its linked carriage parts use, for the screen's Stages tab — the
     * same per-stage index the world-space Stage Blocks panel shows, capped the same way. The index
     * memoises per stage until a store write invalidates it, so this is a map walk in the steady
     * state. Null {@code overworld} (no world to read part templates from) lists the stages with no
     * blocks.
     */
    public static List<EditorRosterPacket.StageEntry> stages(net.minecraft.server.level.ServerLevel overworld) {
        // On Tracks & Tunnels the Stages tab lists the track stages instead (Default, Nether, Deeper Dark).
        if (EditorStampedCategoryState.isActive(EditorCategory.TRACKS)) return trackStages(overworld);
        List<EditorRosterPacket.StageEntry> out = new ArrayList<>();
        for (games.brennan.dungeontrain.template.Stage stage : StageStore.allStages()) {
            EditorTypeMenusPacket.Variant row = EditorTypeMenus.stageRow(stage);
            if (overworld == null) {
                out.add(new EditorRosterPacket.StageEntry(row, List.of(), 0, List.of(), null, stage.group()));
                continue;
            }
            StageBlockIndex.StageBlocks blocks = StageBlockIndex.blocksForStage(overworld, stage.id());
            List<games.brennan.dungeontrain.net.StageBlocksSyncPacket.BlockCount> counts = new ArrayList<>();
            int cap = games.brennan.dungeontrain.net.StageBlocksSyncPacket.BLOCKS_CAP;
            for (StageBlockIndex.BlockUse use : blocks.aggregated()) {
                if (counts.size() >= cap) break;
                counts.add(new games.brennan.dungeontrain.net.StageBlocksSyncPacket.BlockCount(use.blockId(), use.count()));
            }
            List<String> parts = new ArrayList<>(blocks.parts().size());
            for (StageBlockIndex.PartBlocks part : blocks.parts()) {
                parts.add(part.part().kind().id() + ":" + part.part().name());
            }
            out.add(new EditorRosterPacket.StageEntry(row, counts, blocks.aggregated().size(), parts, paletteOf(stage.id()),
                stage.group()));
        }
        return out;
    }

    /**
     * The track stages as Stages-tab entries: the band's name and phases, the blocks its track-side
     * templates use, and its {@code trackstage_*} palette.
     */
    private static List<EditorRosterPacket.StageEntry> trackStages(net.minecraft.server.level.ServerLevel overworld) {
        List<EditorRosterPacket.StageEntry> out = new ArrayList<>();
        for (games.brennan.dungeontrain.template.TrackStage stage : games.brennan.dungeontrain.template.TrackStage.values()) {
            java.util.Set<games.brennan.dungeontrain.worldgen.TrainPhase> phases =
                java.util.EnumSet.noneOf(games.brennan.dungeontrain.worldgen.TrainPhase.class);
            for (games.brennan.dungeontrain.worldgen.TrainPhase p : games.brennan.dungeontrain.worldgen.TrainPhase.values()) {
                if (stage.covers(p)) phases.add(p);
            }
            EditorTypeMenusPacket.Variant row = new EditorTypeMenusPacket.Variant(
                stage.displayName(), games.brennan.dungeontrain.net.EditorPlotLabelsPacket.NO_WEIGHT,
                0, games.brennan.dungeontrain.template.TemplateGate.ALL,
                games.brennan.dungeontrain.worldgen.TrainPhase.toMask(phases),
                EditorTypeMenus.STAGES_CATEGORY, stage.id(), stage.id(), false, false);
            List<games.brennan.dungeontrain.net.StageBlocksSyncPacket.BlockCount> counts = new ArrayList<>();
            int total = 0;
            if (overworld != null) {
                java.util.Map<String, Integer> usage = TrackStagePaletteBaker.usage(overworld, stage);
                total = usage.size();
                int cap = games.brennan.dungeontrain.net.StageBlocksSyncPacket.BLOCKS_CAP;
                for (java.util.Map.Entry<String, Integer> e : usage.entrySet()) {
                    if (counts.size() >= cap) break;
                    counts.add(new games.brennan.dungeontrain.net.StageBlocksSyncPacket.BlockCount(e.getKey(), e.getValue()));
                }
            }
            out.add(new EditorRosterPacket.StageEntry(row, counts, total, List.of(),
                paletteOf(games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.SET,
                    games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.paletteFor(stage)),
                "", true));
        }
        return out;
    }

    /**
     * The stage's placeholder palette as the Stage Palette panel would list it: every placeholder's
     * effective block, plus the families and their locks — what the screen's Palette pages show.
     */
    static EditorRosterPacket.Palette paletteOf(String stageId) {
        return paletteOf(games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.SET,
            games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.paletteFor(stageId));
    }

    private static EditorRosterPacket.Palette paletteOf(
            games.brennan.dungeontrain.block.stage.PlaceholderBlockSet set,
            games.brennan.dungeontrain.template.StagePalette pal) {
        List<games.brennan.dungeontrain.net.StagePaletteSyncPacket.Entry> entries = new ArrayList<>();
        for (games.brennan.dungeontrain.block.stage.PlaceholderBlockSet.Placeholder p : set.placeholders()) {
            entries.add(new games.brennan.dungeontrain.net.StagePaletteSyncPacket.Entry(p.name(),
                games.brennan.dungeontrain.block.stage.PlaceholderBlockSet.effectiveTarget(p, pal),
                pal.override(p.name()) != null));
        }
        return new EditorRosterPacket.Palette(entries, pal.wood(), pal.stone(), pal.woodLocked(), pal.stoneLocked());
    }

    /** The world's carriage footprint, which a portal room's box is measured against; null when unknown. */
    private static final ThreadLocal<games.brennan.dungeontrain.train.CarriageDims> ROOM_DIMS =
        new ThreadLocal<>();

    /**
     * A portal room's settings tag and box, or the entry unchanged for every other row — what lets
     * the detail pane show the room's Walls / Copies / Sky / Fog rows and edit its size for a
     * selection the author is not standing in. Read the same way {@code EditorPlotLabels} reads
     * them for the plot panel, so the two surfaces cannot disagree about a room.
     */
    private static EditorRosterPacket.Entry withRoomData(String categoryId, EditorRosterPacket.Entry entry) {
        if (EditorCategory.TRACKS.id().equals(categoryId)
                && TrackKind.ADJUNCT_STAIRS_PLATFORM.id().equals(entry.variant().modelId())) {
            // A stairs platform's box is the author's too — its size, and no room settings.
            games.brennan.dungeontrain.train.CarriageDims platformDims = ROOM_DIMS.get();
            if (platformDims == null) return entry;
            net.minecraft.core.Vec3i size = games.brennan.dungeontrain.track.variant.FreeSizeTemplates.sizeOf(
                TrackKind.ADJUNCT_STAIRS_PLATFORM, entry.variant().modelName(), platformDims);
            return entry.withRoom(games.brennan.dungeontrain.net.EditorStatusPacket.NO_MODE,
                size.getX(), size.getZ(), size.getY());
        }
        if (!EditorCategory.PORTALS.id().equals(categoryId)) return entry;
        games.brennan.dungeontrain.train.CarriageDims dims = ROOM_DIMS.get();
        if (dims == null) return entry;
        String name = entry.variant().modelName();
        // Resolved rather than passed through raw, as the plot panel does, so the rows show the
        // mode the room will actually behave as even when the tag on disk is absent or misspelt.
        String mode = games.brennan.dungeontrain.portal.PortalRoomSettings.of(name).toTag();
        net.minecraft.core.Vec3i size = games.brennan.dungeontrain.portal.PortalRoomSizes.sizeOf(name, dims);
        return entry.withRoom(mode, size.getX(), size.getZ(), size.getY());
    }

    /** A carriage template's size, or the entry unchanged for every other row. */
    private static EditorRosterPacket.Entry withShellSizeData(String categoryId, EditorRosterPacket.Entry entry) {
        if (!EditorCategory.CARRIAGES.id().equals(categoryId)) return entry;
        CarriageVariant v = CarriageVariantRegistry.find(entry.variant().modelId()).orElse(null);
        // "Carriage blocks win" is about a carriage's contents, and a flatbed never has any.
        if (v != null && CarriagePlotRows.rowOf(v) != CarriagePlotRows.Row.FLATBEDS) {
            entry = entry.withShellWins(ShellWinsStore.wins(v.id()));
        }
        // A flatbed or portal keeps the size its role needs — no Room · Half · Group switch.
        if (v != null && EditorTypeMenus.isFixedRow(CarriagePlotRows.rowOf(v))) return entry;
        return entry.withShellSize(
            games.brennan.dungeontrain.train.CarriagePlacer.sizeOfId(entry.variant().modelId()).key());
    }

    /** A contents template's random-flip axes, or the entry unchanged for every other row. */
    private static EditorRosterPacket.Entry withFlipData(String categoryId, EditorRosterPacket.Entry entry) {
        if (!EditorCategory.CONTENTS.id().equals(categoryId)) return entry;
        return entry.withFlipMask(games.brennan.dungeontrain.net.EditorStatusPacket.FLIP_KNOWN
            | games.brennan.dungeontrain.net.EditorStatusPacket.flipMaskOf(
                games.brennan.dungeontrain.train.CarriageContentsWeights.current().flipFor(entry.variant().modelId())));
    }

    /** The world's relay rows for the roster being built, on this thread; null when not attaching. */
    private static final ThreadLocal<games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds> RELAY_ROWS =
        new ThreadLocal<>();

    /**
     * The relay row a template lives in, or 0.
     *
     * <p>Keyed the way an upload keys it — relay kind, sub-kind, id — from what a roster row knows:
     * a carriage or contents template is named by its model id, a part or track-side template by
     * its name under its kind. A portal room has been filed under both its own kind and as a track
     * kind over time, so both are asked.</p>
     */
    private static int relayIdFor(String categoryId, String groupModelId, EditorTypeMenusPacket.Variant v) {
        // A staged build knows its own row: it came off the relay and is in no store the keys below name.
        if (PlotCategory.WORKBENCH.id().equals(categoryId)) {
            return games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore.find(v.modelName())
                .map(games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild::relayId).orElse(0);
        }
        games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds rows = RELAY_ROWS.get();
        if (rows == null) return 0;
        for (String key : relayKeysFor(categoryId, groupModelId, v.modelId(), v.modelName())) {
            games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.Entry row = rows.get(key);
            if (row != null && row.relayId() > 0) return row.relayId();
        }
        return 0;
    }

    /** The relay keys a roster row may be filed under, most likely first. */
    static java.util.List<String> relayKeysFor(String categoryId, String groupModelId,
                                               String modelId, String modelName) {
        java.util.List<String> keys = new ArrayList<>(2);
        if (PlotCategory.WHOLE.id().equals(categoryId)) {
            // An editor save files a whole room under the carriage kind with its own sub kind, apart
            // from a shell of the same name (EditorRelayWrite); a room installed from the relay
            // before that sub kind existed is filed without one.
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.CARRIAGE,
                games.brennan.dungeontrain.editor.relay.EditorRelayWrite.WHOLE_ROOM_SUBKIND, modelId));
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.CARRIAGE, "", modelId));
        } else if (EditorCategory.CARRIAGES.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.CARRIAGE, "", modelId));
        } else if (PlotCategory.WHOLE_GROUP.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.CARRIAGE_GROUP, "", modelId));
        } else if (PlotCategory.PARTS.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.PART, groupModelId, modelName));
        } else if (EditorCategory.CONTENTS.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.CONTENTS, "", modelId));
        } else if (EditorCategory.TRACKS.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.TRACK, groupModelId, modelName));
        } else if (EditorCategory.PORTALS.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.PORTAL_ROOM, "", modelName));
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.TRACK, TrackKind.PORTAL_ROOM.id(), modelName));
        } else if (PlotCategory.BUILDINGS.id().equals(categoryId)) {
            keys.add(games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds.keyOf(
                games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.BUILDING, "", modelName));
        }
        return keys;
    }

    /** The Whole section first — rooms then groups — matching the category bar and the world rows. */
    private static void addWhole(List<EditorRosterPacket.Group> out) {
        List<games.brennan.dungeontrain.train.WholeCarriage> rooms = games.brennan.dungeontrain.train.WholeCarriageRegistry.all();
        if (!rooms.isEmpty()) {
            out.add(group(PlotCategory.WHOLE.id(), EditorWholeTypeMenus.ROOM_TYPE_NAME, "",
                EditorWholeTypeMenus.roomRows(rooms), null));
        }
        List<games.brennan.dungeontrain.train.CarriageGroup> groups = games.brennan.dungeontrain.train.CarriageGroupRegistry.all();
        if (!groups.isEmpty()) {
            out.add(group(PlotCategory.WHOLE_GROUP.id(), EditorWholeTypeMenus.GROUP_TYPE_NAME, "",
                EditorWholeTypeMenus.groupRows(groups), null));
        }
        List<games.brennan.dungeontrain.train.WholeCarriage> halves = games.brennan.dungeontrain.train.WholeHalfRegistry.all();
        if (!halves.isEmpty()) {
            out.add(group(PlotCategory.WHOLE_HALF.id(), EditorWholeTypeMenus.HALF_TYPE_NAME, "",
                EditorWholeTypeMenus.halfRows(halves), null));
        }
    }

    /**
     * One group per carriage pool — Rooms, Halves, Groups — each modelled by its size key, so the
     * X menu shows a tab per pool and its "+" makes a template in that pool. An empty pool still gets
     * its group, so the "+" is there to make its first template.
     */
    private static void addCarriages(List<EditorRosterPacket.Group> out) {
        List<CarriageVariant> variants = CarriageVariantRegistry.allVariants();
        if (variants.isEmpty()) return;
        for (CarriagePlotRows.Row row : CarriagePlotRows.Row.values()) {
            List<CarriageVariant> inRow = new ArrayList<>();
            for (CarriageVariant v : variants) {
                if (CarriagePlotRows.rowOf(v) == row) inRow.add(v);
            }
            // Flatbeds and Portals are only shown when they hold something: nothing is made into them.
            if (inRow.isEmpty() && EditorTypeMenus.isFixedRow(row)) continue;
            out.add(group(EditorCategory.CARRIAGES.id(), EditorTypeMenus.carriageRowTypeName(row),
                EditorTypeMenus.carriageRowModelId(row), EditorTypeMenus.carriageRows(inRow), null));
        }
    }

    private static void addParts(List<EditorRosterPacket.Group> out) {
        for (CarriagePartKind kind : CarriagePartKind.values()) {
            List<String> names = CarriagePartRegistry.registeredNames(kind);
            if (names.isEmpty()) continue;
            out.add(group(PlotCategory.PARTS.id(), partTypeName(kind), kind.id(),
                EditorTypeMenus.partRows(kind, names), null));
        }
    }

    /**
     * One group per contents size — Room, Half, Full — the way parts are one group per kind. Each
     * carries its size key as the model id, so its "+" tile offers a blank of that size. A size with
     * no templates yet still gets its group, or there would be nowhere to make the first one.
     */
    private static void addContents(List<EditorRosterPacket.Group> out) {
        List<CarriageContents> topLevel = EditorTypeMenus.topLevelContents();
        for (games.brennan.dungeontrain.train.ContentsSize size : games.brennan.dungeontrain.train.ContentsSize.values()) {
            List<CarriageContents> ofSize = new ArrayList<>();
            for (CarriageContents c : topLevel) {
                if (games.brennan.dungeontrain.train.CarriageContentsPlacer.sizeOf(c) == size) ofSize.add(c);
            }
            out.add(group(EditorCategory.CONTENTS.id(), EditorTypeMenus.contentsTypeName(size), size.key(),
                EditorTypeMenus.contentsRows(ofSize), EditorRoster::contentsSelfWeight));
        }
    }

    private static void addTracks(List<EditorRosterPacket.Group> out) {
        for (Map.Entry<TrackKind, String> kind : EditorTypeMenus.trackKindsInOrder()) {
            List<String> names = TrackVariantGroupStore.topLevelNames(kind.getKey());
            if (names.isEmpty()) continue;
            out.add(group(EditorCategory.TRACKS.id(), kind.getValue(), kind.getKey().id(),
                EditorTypeMenus.trackKindRows(kind.getKey(), names, EditorCategory.TRACKS),
                v -> trackSelfWeight(kind.getKey(), v)));
        }
    }

    private static void addPortals(List<EditorRosterPacket.Group> out) {
        List<String> names = TrackVariantGroupStore.topLevelNames(TrackKind.PORTAL_ROOM);
        if (names.isEmpty()) return;
        out.add(group(EditorCategory.PORTALS.id(), "Dimensional Carriage", TrackKind.PORTAL_ROOM.id(),
            EditorTypeMenus.trackKindRows(TrackKind.PORTAL_ROOM, names, EditorCategory.PORTALS),
            v -> trackSelfWeight(TrackKind.PORTAL_ROOM, v)));
    }

    /** The chunk frames, one group, browsed under Dimensions beside the rooms they dress. */
    private static void addChunkFrames(List<EditorRosterPacket.Group> out) {
        List<String> names = games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry.names();
        if (names.isEmpty()) return;
        out.add(group(PlotCategory.CHUNK_FRAMES.id(), EditorTypeMenus.FRAMES_TYPE_NAME, ChunkFrameEditor.MODEL_ID,
            EditorTypeMenus.chunkFrameRows(names), null));
    }

    /** The buildings, one group — shipped Lost City buildings first, then new ones. */
    /** The Workbench shelf: one group, one row per staged build, named by staged id. */
    private static void addWorkbench(List<EditorRosterPacket.Group> out) {
        if (!games.brennan.dungeontrain.DungeonTrain.isDevBuild()) return;
        List<games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild> staged =
            games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore.list();
        if (staged.isEmpty()) return;
        out.add(group(PlotCategory.WORKBENCH.id(), EditorTypeMenus.WORKBENCH_TYPE_NAME,
            WorkbenchEditor.MODEL_ID, EditorTypeMenus.workbenchRows(staged), null));
    }

    /**
     * One group per building category, in tab order: the Buildings category, the official Lost City row
     * (browsable, never editable), then each category the player made — an empty one too, so its tab shows
     * as soon as it exists.
     */
    private static void addBuildings(List<EditorRosterPacket.Group> out) {
        var byCategory = EditorTypeMenus.buildingsByCategory();
        for (var e : byCategory.entrySet()) {
            String id = e.getKey().id();
            if (games.brennan.dungeontrain.building.BuildingCategorySettings.LOST_CITY_ID.equals(id)) {
                var official = games.brennan.dungeontrain.building.LostCityReferences.all();
                if (!official.isEmpty()) {
                    out.add(group(PlotCategory.LOST_CITY.id(), EditorTypeMenus.LOST_CITY_TYPE_NAME,
                        LostCityReferenceEditor.MODEL_ID, EditorTypeMenus.lostCityRows(official), null));
                }
                continue;
            }
            boolean builtIn = games.brennan.dungeontrain.building.BuildingCategorySettings.isBuiltIn(id);
            if (builtIn && e.getValue().isEmpty()) continue;
            out.add(group(PlotCategory.BUILDINGS.id(), EditorTypeMenus.buildingTypeName(e.getKey()),
                games.brennan.dungeontrain.building.Buildings.MODEL_ID, EditorTypeMenus.buildingRows(e.getValue()), null));
        }
    }

    private static EditorRosterPacket.Group group(
        String categoryId, String typeName, String modelId,
        List<EditorTypeMenusPacket.Variant> rows, SelfWeight selfWeight
    ) {
        List<EditorRosterPacket.Entry> entries = new ArrayList<>(rows.size());
        for (EditorTypeMenusPacket.Variant v : rows) {
            // A Workbench build standing in a test is the Workbench's row, not a second one here.
            if (games.brennan.dungeontrain.editor.workbench.WorkbenchTestScratch.isScratchId(v.modelName())) continue;
            int self = selfWeight == null ? EditorPlotLabelsPacket.NO_WEIGHT : selfWeight.of(v);
            entries.add(withShellSizeData(categoryId, withFlipData(categoryId, withRoomData(categoryId,
                new EditorRosterPacket.Entry(v, self, relayIdFor(categoryId, modelId, v))))));
        }
        return new EditorRosterPacket.Group(categoryId, typeName, modelId, entries);
    }


    /** How a group parent's own template is weighted against its members — see the sidecars. */
    @FunctionalInterface
    private interface SelfWeight {
        int of(EditorTypeMenusPacket.Variant parent);
    }

    /** The parent's editable self weight, or NO_WEIGHT when it has no members to compete with. */
    static int contentsSelfWeight(EditorTypeMenusPacket.Variant parent) {
        Optional<CarriageContentsGroup> group = CarriageContentsGroupStore.get(parent.modelId());
        if (group.isEmpty() || group.get().isEmpty()) return EditorPlotLabelsPacket.NO_WEIGHT;
        return group.get().selfWeight();
    }

    static int trackSelfWeight(TrackKind kind, EditorTypeMenusPacket.Variant parent) {
        Optional<TrackVariantGroup> group = TrackVariantGroupStore.get(kind, parent.modelName());
        if (group.isEmpty() || group.get().isEmpty()) return EditorPlotLabelsPacket.NO_WEIGHT;
        return group.get().selfWeight();
    }

    /** The type-strip label for a part kind, matching the world-space strip. */
    static String partTypeName(CarriagePartKind kind) {
        return switch (kind) {
            case FLOOR -> "Floor";
            case WALLS -> "Walls";
            case ROOF -> "Roof";
            case DOORS -> "Doors";
        };
    }
}
