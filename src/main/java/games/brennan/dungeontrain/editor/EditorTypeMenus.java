package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.portal.chunkframe.ChunkFrame;
import games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry;
import games.brennan.dungeontrain.portal.chunkframe.ChunkFrameStore;
import games.brennan.dungeontrain.net.EditorPlotLabelsPacket;
import games.brennan.dungeontrain.net.EditorTypeMenusPacket;
import games.brennan.dungeontrain.track.PillarAdjunct;
import games.brennan.dungeontrain.track.PillarSection;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.template.TemplateGate;
import games.brennan.dungeontrain.track.variant.TrackVariantWeights;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.ContentsSize;
import games.brennan.dungeontrain.train.CarriageContentsWeights;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePartKind;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.CarriageVariantRegistry;
import games.brennan.dungeontrain.train.CarriageWeights;
import games.brennan.dungeontrain.tunnel.TunnelPlacer.TunnelVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Server-side enumerator for the floating template-type menus that float at
 * the start of each variant row. One {@link EditorTypeMenusPacket.Menu} per
 * visible row in a category — and each row-start menu also carries the
 * shared template-navigation chrome (category bar across the top, type-tab
 * strip below) so every anchor renders the whole editor surface with the
 * column matching the player's current row expanded.
 *
 * <p>Layout (row → menu anchor):
 * <ul>
 *   <li>X-extending rows (carriages, contents, parts kinds) — anchor sits
 *       one {@link EditorLayout#GAP} past the first plot's {@code -X} cage
 *       edge, at the per-plot label Y, centred over the footprint Z.</li>
 *   <li>Z-extending rows (track tile, pillars, adjuncts, tunnels) — anchor
 *       sits one {@code GAP} past the first plot's {@code -Z} cage edge, at
 *       the per-plot label Y, centred over the footprint X.</li>
 * </ul>
 *
 * <p>Mirrors the parts-fallthrough that
 * {@link EditorPlotLabels#carriageLabels} uses — a CARRIAGES-view menu set
 * includes the carriage-row menu plus all four parts kind menus, since
 * {@code runEnterCategory(CARRIAGES)} stamps both grids together.</p>
 */
public final class EditorTypeMenus {

    /** One {@code GAP} of clear airspace between the first plot's cage edge and the menu anchor. */
    private static final int MENU_GAP = EditorLayout.GAP;
    /** Same Y lift the per-plot labels use — keeps the panel families on the same horizontal plane. */
    private static final int Y_ANCHOR_LIFT = 2;

    private EditorTypeMenus() {}

    /** Every visible type menu for {@code category} at the current world dims. */
    public static List<EditorTypeMenusPacket.Menu> forCategory(EditorCategory category, CarriageDims dims) {
        return switch (category) {
            case WHOLE -> EditorWholeTypeMenus.menus(dims);
            case CARRIAGES -> carriageMenus(dims);
            case CONTENTS -> contentsMenus(dims);
            case TRACKS -> trackMenus(dims);
            case PORTALS -> portalMenus(dims);
            case BUILDINGS -> buildingMenus();
            case WORKBENCH -> workbenchMenus();
            case ARCHITECTURE -> Collections.emptyList();
        };
    }

    private static List<EditorTypeMenusPacket.Menu> carriageMenus(CarriageDims dims) {
        List<EditorTypeMenusPacket.Menu> out = new ArrayList<>();
        List<EditorTypeMenusPacket.CategoryButton> categoryBar = buildCategoryBar();
        List<EditorTypeMenusPacket.TypeTab> typeStrip = buildCarriagesTypeStrip();
        String activeId = EditorCategory.CARRIAGES.id();

        // One menu per template row (Rooms, Halves, Groups, Flatbeds, Portals — each extends along
        // +X), anchored at the row's first plot and listing only that row's templates: the list beside
        // the row you are in is that row's.
        Vec3i footprint = new Vec3i(dims.length(), dims.height(), dims.width());
        for (CarriagePlotRows.Row row : CarriagePlotRows.Row.values()) {
            List<CarriageVariant> inRow = CarriagePlotRows.membersOf(row);
            if (inRow.isEmpty()) continue;
            BlockPos firstOrigin = CarriageEditor.plotOrigin(inRow.get(0), dims);
            if (firstOrigin == null) continue;
            out.add(new EditorTypeMenusPacket.Menu(
                anchorForXRow(firstOrigin, footprint), carriageRowTypeName(row), carriageRows(inRow), false,
                activeId, categoryBar, typeStrip));
        }

        // Parts kind rows (CARRIAGES view stamps these alongside the carriage row).
        addPartMenu(out, CarriagePartKind.FLOOR, "Floor", dims, activeId, categoryBar, typeStrip);
        addPartMenu(out, CarriagePartKind.WALLS, "Walls", dims, activeId, categoryBar, typeStrip);
        addPartMenu(out, CarriagePartKind.ROOF, "Roof", dims, activeId, categoryBar, typeStrip);
        addPartMenu(out, CarriagePartKind.DOORS, "Doors", dims, activeId, categoryBar, typeStrip);

        return out;
    }

    private static void addPartMenu(
        List<EditorTypeMenusPacket.Menu> out, CarriagePartKind kind, String typeName, CarriageDims dims,
        String activeId,
        List<EditorTypeMenusPacket.CategoryButton> categoryBar,
        List<EditorTypeMenusPacket.TypeTab> typeStrip
    ) {
        List<String> names = CarriagePartRegistry.registeredNames(kind);
        if (names.isEmpty()) return;
        // Anchor on the row's fixed slot-0 origin, NOT the first part's plotOrigin — the latter is
        // null when that part is hidden by the visibility filter, which would drop the whole list.
        BlockPos firstOrigin = CarriagePartEditor.rowOrigin(kind, dims);
        if (firstOrigin == null) return;
        Vec3i footprint = kind.dims(dims);
        BlockPos anchor = anchorForXRow(firstOrigin, footprint);
        List<EditorTypeMenusPacket.Variant> rows = partRows(kind, names);
        out.add(new EditorTypeMenusPacket.Menu(
            anchor, typeName, rows, false,
            activeId, categoryBar, typeStrip));
    }

    /**
     * The Contents menus. Room, Half and Full are separate template types — one tab each, like the
     * part kinds under Carriages — but they share the plot origin, so only the resident size is
     * standing and only its menu is shown. Its tab strip reaches the other two; entering one of
     * their templates switches the resident size ({@link CarriageContentsEditor#ensureResident}).
     */
    private static List<EditorTypeMenusPacket.Menu> contentsMenus(CarriageDims dims) {
        List<CarriageContents> topLevel = topLevelContents();
        ContentsSize resident = ContentsResidentSize.current();
        List<CarriageContents> shown = new ArrayList<>();
        for (CarriageContents c : topLevel) {
            if (CarriageContentsPlacer.sizeOf(c) == resident) shown.add(c);
        }
        BlockPos firstOrigin = shown.isEmpty()
            ? new BlockPos(0, EditorLayout.PLOT_Y, EditorLayout.CONTENTS_FIRST_Z)
            : CarriageContentsEditor.plotOrigin(shown.get(0), dims);
        if (firstOrigin == null) return Collections.emptyList();
        CarriageDims box = resident.boxOrRoom(dims, games.brennan.dungeontrain.config.DungeonTrainConfig.getGroupSize());
        Vec3i footprint = new Vec3i(box.length(), box.height(), box.width());
        BlockPos anchor = anchorForXRow(firstOrigin, footprint);
        List<EditorTypeMenusPacket.Variant> rows = withPoolHeaders(contentsRows(shown));
        return List.of(new EditorTypeMenusPacket.Menu(
            anchor, contentsTypeName(resident), rows, false,
            EditorCategory.CONTENTS.id(), buildCategoryBar(), buildContentsTypeStrip(topLevel)));
    }

    /** The tab a carriage template row goes by. */
    public static String carriageRowTypeName(CarriagePlotRows.Row row) {
        return switch (row) {
            case ROOMS -> "Rooms";
            case HALVES -> "Halves";
            case GROUPS -> "Groups";
            case FLATBEDS -> "Flatbeds";
            case PORTALS -> "Portals";
        };
    }

    /**
     * A row's model id on the roster: a pool row's size key (what its "+" makes), else the row's own
     * name — the X menu reads anything that is not a size key as a row with no "+".
     */
    public static String carriageRowModelId(CarriagePlotRows.Row row) {
        return switch (row) {
            case ROOMS -> "room";
            case HALVES -> "half";
            case GROUPS -> "full";
            case FLATBEDS -> "flatbeds";
            case PORTALS -> "portals";
        };
    }

    /** True for the rows placed by fixed rules rather than drawn by weight — nothing is made into them. */
    public static boolean isFixedRow(CarriagePlotRows.Row row) {
        return row == CarriagePlotRows.Row.FLATBEDS || row == CarriagePlotRows.Row.PORTALS;
    }

    /** The type label a contents size goes by in the Contents menus. */
    static String contentsTypeName(ContentsSize size) {
        return switch (size) {
            case ROOM -> "Room";
            case HALF -> "Half";
            case FULL -> "Full";
        };
    }

    /**
     * One tab per contents size. A tab jumps to its size's first template; a size with none yet
     * jumps to {@code size.<key>}, which {@code editor contents enter} reads as "show this size".
     */
    private static List<EditorTypeMenusPacket.TypeTab> buildContentsTypeStrip(List<CarriageContents> topLevel) {
        String cat = EditorCategory.CONTENTS.name();
        List<EditorTypeMenusPacket.TypeTab> strip = new ArrayList<>();
        for (ContentsSize size : ContentsSize.values()) {
            String target = CarriageContentsEditor.SIZE_TOKEN_PREFIX + size.key();
            for (CarriageContents c : topLevel) {
                if (CarriageContentsPlacer.sizeOf(c) == size) { target = c.id(); break; }
            }
            strip.add(new EditorTypeMenusPacket.TypeTab(contentsTypeName(size), cat, target, target));
        }
        return strip;
    }

    private static List<EditorTypeMenusPacket.Menu> trackMenus(CarriageDims dims) {
        List<EditorTypeMenusPacket.Menu> out = new ArrayList<>();
        List<EditorTypeMenusPacket.CategoryButton> categoryBar = buildCategoryBar();
        List<EditorTypeMenusPacket.TypeTab> typeStrip = buildTracksTypeStrip();
        String activeId = EditorCategory.TRACKS.id();

        for (java.util.Map.Entry<TrackKind, String> kind : trackKindsInOrder()) {
            addTrackKindMenu(out, kind.getKey(), kind.getValue(), dims, activeId, categoryBar, typeStrip);
        }
        return out;
    }

    private static List<EditorTypeMenusPacket.Menu> portalMenus(CarriageDims dims) {
        List<EditorTypeMenusPacket.Menu> out = new ArrayList<>();
        List<EditorTypeMenusPacket.CategoryButton> categoryBar = buildCategoryBar();
        List<EditorTypeMenusPacket.TypeTab> typeStrip = buildPortalsTypeStrip();
        String activeId = EditorCategory.PORTALS.id();

        addTrackKindMenu(out, TrackKind.PORTAL_ROOM, "Dimensional Carriage", dims, activeId,
            categoryBar, typeStrip, EditorCategory.PORTALS);
        // The frame row, stamped alongside the rooms the way carriage parts are alongside carriages.
        List<String> frames = ChunkFrameRegistry.names();
        if (!frames.isEmpty()) {
            out.add(new EditorTypeMenusPacket.Menu(
                anchorForXRow(ChunkFrameEditor.rowOrigin(), ChunkFrameEditor.rowSize()), FRAMES_TYPE_NAME,
                chunkFrameRows(frames), false, activeId, categoryBar, typeStrip));
        }
        return out;
    }

    /** The type labels the two building rows go by in their menus and the roster. */
    static final String BUILDINGS_TYPE_NAME = "Buildings";
    static final String LOST_CITY_TYPE_NAME = "Lost City";

    /**
     * Every building category in tab order with the DT buildings in it, in plot order. The Lost City
     * category is in the map with no names: its row is the official buildings ({@link #lostCityRows}).
     */
    static java.util.LinkedHashMap<games.brennan.dungeontrain.building.BuildingCategory, List<String>> buildingsByCategory() {
        var settings = games.brennan.dungeontrain.building.BuildingCategories.settings();
        java.util.LinkedHashMap<games.brennan.dungeontrain.building.BuildingCategory, List<String>> out =
            new java.util.LinkedHashMap<>();
        java.util.Map<String, games.brennan.dungeontrain.building.BuildingCategory> byId = new java.util.HashMap<>();
        for (var c : settings.categories()) {
            out.put(c, new ArrayList<>());
            byId.put(c.id(), c);
        }
        var buildings = byId.get(games.brennan.dungeontrain.building.BuildingCategorySettings.BUILDINGS_ID);
        for (String name : games.brennan.dungeontrain.building.BuildingRegistry.names()) {
            var c = byId.get(games.brennan.dungeontrain.building.BuildingCategories.categoryOf(name));
            // a DT building is never shown under the official Lost City row
            if (c == null || games.brennan.dungeontrain.building.BuildingCategorySettings.LOST_CITY_ID.equals(c.id())) {
                c = buildings;
            }
            out.get(c).add(name);
        }
        return out;
    }

    /** The tab a building category goes by: its name (the built-in Buildings tab keeps its fixed label). */
    /** Type-strip sentinels after the Buildings tabs: the "+ Category" and "Bands" buttons, no plot behind them. */
    public static final String BUILDING_CATEGORY_NEW_TAB = "building_category_new";
    public static final String BUILDING_BANDS_TAB = "building_bands";

    static String buildingTypeName(games.brennan.dungeontrain.building.BuildingCategory c) {
        return games.brennan.dungeontrain.building.BuildingCategorySettings.BUILDINGS_ID.equals(c.id())
            ? BUILDINGS_TYPE_NAME : c.name();
    }

    /**
     * The Buildings tab's menus — one per building category that has a building, then the view-only official
     * Lost City row — sharing one type strip, so the player switches between them the way Dimensions switches
     * rooms/frames. Each menu stands at its category's first plot.
     */
    private static List<EditorTypeMenusPacket.Menu> buildingMenus() {
        var byCategory = buildingsByCategory();
        List<games.brennan.dungeontrain.building.LostCityReferences.Reference> official =
            games.brennan.dungeontrain.building.LostCityReferences.all();
        List<EditorTypeMenusPacket.TypeTab> typeStrip = new ArrayList<>();
        for (var e : byCategory.entrySet()) {
            if (games.brennan.dungeontrain.building.BuildingCategorySettings.LOST_CITY_ID.equals(e.getKey().id())) {
                if (!official.isEmpty()) {
                    typeStrip.add(new EditorTypeMenusPacket.TypeTab(LOST_CITY_TYPE_NAME, PlotCategory.LOST_CITY.name(),
                        LostCityReferenceEditor.MODEL_ID, official.get(0).name()));
                }
            } else if (!e.getValue().isEmpty()) {
                typeStrip.add(new EditorTypeMenusPacket.TypeTab(buildingTypeName(e.getKey()), PlotCategory.BUILDINGS.name(),
                    games.brennan.dungeontrain.building.Buildings.MODEL_ID, e.getValue().get(0)));
            }
        }
        // Not plots: the client opens the category and Bands menus from these two.
        typeStrip.add(new EditorTypeMenusPacket.TypeTab(BUILDING_CATEGORY_NEW_TAB, BUILDING_CATEGORY_NEW_TAB, "", ""));
        typeStrip.add(new EditorTypeMenusPacket.TypeTab(BUILDING_BANDS_TAB, BUILDING_BANDS_TAB, "", ""));
        List<EditorTypeMenusPacket.Menu> out = new ArrayList<>();
        List<EditorTypeMenusPacket.CategoryButton> bar = buildCategoryBar();
        for (var e : byCategory.entrySet()) {
            List<String> names = e.getValue();
            if (names.isEmpty()) continue;
            BlockPos first = BuildingEditor.registeredPlotOrigin(names.get(0));
            if (first == null) continue;
            out.add(new EditorTypeMenusPacket.Menu(
                anchorForXRow(first, games.brennan.dungeontrain.building.BuildingSizes.sizeOf(names.get(0))),
                buildingTypeName(e.getKey()), buildingRows(names), false, EditorCategory.BUILDINGS.id(), bar, typeStrip));
        }
        BlockPos firstOfficial = official.isEmpty() ? null : LostCityReferenceEditor.plotOrigin(official.get(0).name());
        if (firstOfficial != null) {
            out.add(new EditorTypeMenusPacket.Menu(
                anchorForXRow(firstOfficial, games.brennan.dungeontrain.building.Buildings.MAX_SIZE),
                LOST_CITY_TYPE_NAME, lostCityRows(official), false, EditorCategory.BUILDINGS.id(), bar, typeStrip));
        }
        return out;
    }

    /** One row per official building — no weight, never the player's. */
    static List<EditorTypeMenusPacket.Variant> lostCityRows(
            List<games.brennan.dungeontrain.building.LostCityReferences.Reference> official) {
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(official.size());
        for (games.brennan.dungeontrain.building.LostCityReferences.Reference ref : official) {
            rows.add(new EditorTypeMenusPacket.Variant(ref.name(), EditorPlotLabelsPacket.NO_WEIGHT,
                PlotCategory.LOST_CITY.name(), LostCityReferenceEditor.MODEL_ID, ref.name(), false, false));
        }
        return rows;
    }

    /** One row per building; a new building shows its roster weight, a shipped one none. */
    static final String WORKBENCH_TYPE_NAME = "Workbench";

    /** One menu at the first staged plot, one row per staged build — the relay's name, no weight. */
    private static List<EditorTypeMenusPacket.Menu> workbenchMenus() {
        net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        List<games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild> staged =
            games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore.list();
        if (server == null || staged.isEmpty()) return Collections.emptyList();
        BlockPos first = WorkbenchEditor.plotOrigin(server.overworld(), staged.get(0).stagedId());
        if (first == null) return Collections.emptyList();
        List<EditorTypeMenusPacket.TypeTab> typeStrip = List.of(new EditorTypeMenusPacket.TypeTab(
            WORKBENCH_TYPE_NAME, PlotCategory.WORKBENCH.name(), WorkbenchEditor.MODEL_ID, staged.get(0).stagedId()));
        return List.of(new EditorTypeMenusPacket.Menu(anchorForXRow(first, staged.get(0).size()),
            WORKBENCH_TYPE_NAME, workbenchRows(staged), false, EditorCategory.WORKBENCH.id(),
            buildCategoryBar(), typeStrip));
    }

    static List<EditorTypeMenusPacket.Variant> workbenchRows(
            List<games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild> staged) {
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(staged.size());
        for (games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild b : staged) {
            String label = b.buildName().isEmpty() ? b.stagedId() : b.buildName() + "  ·  " + b.relayKind();
            rows.add(new EditorTypeMenusPacket.Variant(b.stagedId(), EditorPlotLabelsPacket.NO_WEIGHT,
                PlotCategory.WORKBENCH.name(), WorkbenchEditor.MODEL_ID, b.stagedId(), true, false)
                .withDisplayName(label).withBuilder(b.ownerUuid(), b.ownerName()));
        }
        return rows;
    }

    static List<EditorTypeMenusPacket.Variant> buildingRows(List<String> names) {
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(names.size());
        for (String name : names) {
            java.nio.file.Path file = games.brennan.dungeontrain.building.BuildingStore.playerFile(name);
            EditorPlotLabels.Provenance p = file == null
                ? new EditorPlotLabels.Provenance(false, false) : EditorPlotLabels.provenanceOf(file);
            rows.add(new EditorTypeMenusPacket.Variant(
                name, new games.brennan.dungeontrain.template.Template.Building(name).weight(), PlotCategory.BUILDINGS.name(),
                games.brennan.dungeontrain.building.Buildings.MODEL_ID, name, p.isUser(), p.isImported()));
        }
        return rows;
    }

    /** The type label chunk frames go by in the Dimensions menus and the roster. */
    static final String FRAMES_TYPE_NAME = "Frames";

    static List<EditorTypeMenusPacket.Variant> chunkFrameRows(List<String> names) {
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(names.size());
        for (String name : names) {
            EditorPlotLabels.Provenance p = EditorPlotLabels.provenanceOf(ChunkFrameStore.fileFor(name));
            games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMeta meta =
                games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMetaStore.get(name);
            TemplateGate gate = meta.stageId() == null ? meta.gate()
                : StageStore.effectiveGate(meta.gate(), meta.stageId());
            rows.add(chunkFrameRow(name, meta, gate, p.isUser(), p.isImported()));
        }
        return rows;
    }

    /**
     * One Frames row: the frame's weight, its effective spawn gate (its Stage's while linked) and the
     * Stage it is linked to — the same cells a carriage or track row carries, routed to
     * {@code editor chunkframe …} by {@link PlotCategory#CHUNK_FRAMES}.
     */
    static EditorTypeMenusPacket.Variant chunkFrameRow(String name,
            games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMeta meta, TemplateGate gate,
            boolean isUser, boolean isImported) {
        return new EditorTypeMenusPacket.Variant(
            name, meta.weight(), gate.minLevel(), gate.maxLevel(), TrainPhase.toMask(gate.phases()),
            PlotCategory.CHUNK_FRAMES.name(), ChunkFrameEditor.MODEL_ID, name, isUser, isImported,
            meta.stageId() == null ? "" : meta.stageId())
            .withPeriods(gate.periods());
    }

    /**
     * Type tabs for the PORTALS category. One row today — the pocket room. The corridor and the
     * cart between the corridors are carriage variants and live under CARRIAGES.
     */
    private static List<EditorTypeMenusPacket.TypeTab> buildPortalsTypeStrip() {
        List<EditorTypeMenusPacket.TypeTab> strip = new ArrayList<>();
        List<String> names = TrackVariantRegistry.namesFor(TrackKind.PORTAL_ROOM);
        if (names.isEmpty()) return strip;
        strip.add(new EditorTypeMenusPacket.TypeTab(
            "Dimensional Carriage", EditorCategory.PORTALS.name(),
            TrackKind.PORTAL_ROOM.id(), names.get(0)));
        List<String> frames = ChunkFrameRegistry.names();
        if (!frames.isEmpty()) {
            strip.add(new EditorTypeMenusPacket.TypeTab(
                FRAMES_TYPE_NAME, PlotCategory.CHUNK_FRAMES.name(), ChunkFrameEditor.MODEL_ID, frames.get(0)));
        }
        return strip;
    }

    private static void addTrackKindMenu(
        List<EditorTypeMenusPacket.Menu> out, TrackKind kind, String typeName, CarriageDims dims,
        String activeId,
        List<EditorTypeMenusPacket.CategoryButton> categoryBar,
        List<EditorTypeMenusPacket.TypeTab> typeStrip
    ) {
        addTrackKindMenu(out, kind, typeName, dims, activeId, categoryBar, typeStrip,
            EditorCategory.TRACKS);
    }

    private static void addTrackKindMenu(
        List<EditorTypeMenusPacket.Menu> out, TrackKind kind, String typeName, CarriageDims dims,
        String activeId,
        List<EditorTypeMenusPacket.CategoryButton> categoryBar,
        List<EditorTypeMenusPacket.TypeTab> typeStrip,
        EditorCategory owner
    ) {
        // Sub-variants render as the inline row beside their parent (see subVariantsFor), so they
        // are filtered out of the top-level list here — same rule the CONTENTS menu follows.
        List<String> names = TrackVariantGroupStore.topLevelNames(kind);
        if (names.isEmpty()) return;
        // Tunnel rows are laid out by group — list them in plot order, anchored at the first plot.
        if (games.brennan.dungeontrain.tunnel.TunnelPlotOrder.isTunnel(kind)) {
            names = games.brennan.dungeontrain.tunnel.TunnelPlotOrder.sortBySlot(kind, names);
        }
        BlockPos firstOrigin = TrackSidePlots.plotOrigin(kind, names.get(0), dims);
        Vec3i footprint = TrackSidePlots.footprint(kind, names.get(0), dims);
        BlockPos anchor = anchorForZRow(firstOrigin, footprint);
        List<EditorTypeMenusPacket.Variant> rows = trackKindRows(kind, names, owner);
        out.add(new EditorTypeMenusPacket.Menu(
            anchor, typeName, rows, false,
            activeId, categoryBar, typeStrip));
    }

    // ---------- variant-row builders, shared with EditorRoster ----------
    // The world-space menus and the inventory-style screen's roster must describe a template
    // identically, so the per-row construction lives here once and both call it.

    /** One packet row per carriage variant, in registry order. */
    static List<EditorTypeMenusPacket.Variant> carriageRows(List<CarriageVariant> variants) {
        String cat = EditorCategory.CARRIAGES.name();
        CarriageWeights weights = CarriageWeights.current();
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(variants.size());
        for (CarriageVariant v : variants) {
            EditorPlotLabels.Provenance p = EditorPlotLabels.provenanceOf(
                CarriageTemplateStore.fileForId(v.id()));
            TemplateGate g = weights.gateFor(v.id());
            String stageId = weights.stageIdFor(v.id());
            rows.add(new EditorTypeMenusPacket.Variant(
                v.id(), weights.weightFor(v.id()),
                g.minLevel(), g.maxLevel(), TrainPhase.toMask(g.phases()),
                cat, v.id(), v.id(), p.isUser(), p.isImported(),
                stageId == null ? "" : stageId).withDisplayName(weights.nameFor(v.id()))
                .withBuilder(builderUuid(TemplateBuilderLookup.carriage(weights, v.id())),
                    builderName(TemplateBuilderLookup.carriage(weights, v.id())))
                .withPeriods(g.periods()));
        }
        return rows;
    }

    /** One packet row per registered part of {@code kind}; parts carry no weight or gate. */
    static List<EditorTypeMenusPacket.Variant> partRows(CarriagePartKind kind, List<String> names) {
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(names.size());
        for (String name : names) {
            EditorPlotLabels.Provenance p = EditorPlotLabels.provenanceOf(
                CarriagePartTemplateStore.fileFor(kind, name));
            rows.add(new EditorTypeMenusPacket.Variant(
                name, EditorPlotLabelsPacket.NO_WEIGHT, "PARTS", kind.id(), name,
                p.isUser(), p.isImported()));
        }
        return rows;
    }

    /** Every top-level contents (group members excluded — they ride as sub-variants of their parent). */
    static List<CarriageContents> topLevelContents() {
        List<CarriageContents> all = CarriageContentsRegistry.allContents();
        java.util.Set<String> children = CarriageContentsGroupStore.allChildIds();
        List<CarriageContents> topLevel = new ArrayList<>(all.size());
        for (CarriageContents c : all) {
            if (children.contains(c.id())) continue;
            topLevel.add(c);
        }
        return topLevel;
    }

    /** One packet row per top-level contents, each carrying its group's members as sub-variants. */
    static List<EditorTypeMenusPacket.Variant> contentsRows(List<CarriageContents> topLevel) {
        String cat = EditorCategory.CONTENTS.name();
        CarriageContentsWeights weights = CarriageContentsWeights.current();
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(topLevel.size());
        for (CarriageContents c : topLevel) {
            EditorPlotLabels.Provenance p = EditorPlotLabels.provenanceOf(
                CarriageContentsStore.fileForId(c.id()));
            TemplateGate g = weights.gateFor(c.id());
            String stageId = weights.stageIdFor(c.id());
            rows.add(new EditorTypeMenusPacket.Variant(
                c.id(), weights.weightFor(c.id()),
                g.minLevel(), g.maxLevel(), TrainPhase.toMask(g.phases()),
                cat, c.id(), c.id(), p.isUser(), p.isImported(),
                subVariantsFor(c.id(), cat), stageId == null ? "" : stageId)
                .withDisplayName(weights.nameFor(c.id()))
                .withBuilder(builderUuid(TemplateBuilderLookup.contents(weights, c.id())),
                    builderName(TemplateBuilderLookup.contents(weights, c.id())))
                .withPeriods(g.periods()));
        }
        return rows;
    }

    /**
     * {@code rows} as the in-world Contents menu lists them: each {@link CarriageContentsPools pool}'s groups
     * gathered under a header row carrying the pool's slot weight, in the pool's member order, where the
     * first of them stood. A pooled row keeps its gate and Stage cells, which still decide where it can spawn.
     */
    static List<EditorTypeMenusPacket.Variant> withPoolHeaders(List<EditorTypeMenusPacket.Variant> rows) {
        java.util.Map<String, EditorTypeMenusPacket.Variant> byId = new java.util.HashMap<>();
        for (EditorTypeMenusPacket.Variant v : rows) byId.put(v.name(), v);
        String cat = EditorCategory.CONTENTS.name();
        List<EditorTypeMenusPacket.Variant> out = new ArrayList<>(rows.size() + 1);
        java.util.Set<String> placed = new java.util.HashSet<>();
        for (EditorTypeMenusPacket.Variant v : rows) {
            games.brennan.dungeontrain.train.CarriageContentsPools.Pool pool =
                games.brennan.dungeontrain.train.CarriageContentsPools.poolOf(v.name());
            if (pool == null) {
                out.add(v);
                continue;
            }
            if (!placed.add(pool.id())) continue;
            out.add(EditorTypeMenusPacket.Variant.poolHeader(pool.id(), pool.name(), pool.weight(), cat));
            for (String member : pool.members()) {
                EditorTypeMenusPacket.Variant m = byId.get(member);
                if (m != null) out.add(m.inPool(pool.id()));
            }
        }
        return out;
    }

    /** One packet row per top-level variant of a track-side kind, owned by {@code owner}'s category. */
    static List<EditorTypeMenusPacket.Variant> trackKindRows(TrackKind kind, List<String> names,
                                                             EditorCategory owner) {
        String cat = owner.name();
        String modelId = kind.id();
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>(names.size());
        for (String name : names) {
            EditorPlotLabels.Provenance p = EditorPlotLabels.provenanceOf(
                games.brennan.dungeontrain.track.variant.TrackVariantStore.fileFor(kind, name));
            TemplateGate g = TrackVariantWeights.gateFor(kind, name);
            String stageId = TrackVariantWeights.stageIdFor(kind, name);
            rows.add(new EditorTypeMenusPacket.Variant(
                name, TrackVariantWeights.weightFor(kind, name),
                g.minLevel(), g.maxLevel(), TrainPhase.toMask(g.phases()),
                cat, modelId, name, p.isUser(), p.isImported(),
                subVariantsFor(kind, name, cat, modelId), stageId == null ? "" : stageId)
                .withDisplayName(TrackVariantWeights.nameFor(kind, name))
                .withBuilder(builderUuid(TemplateBuilderLookup.track(kind, name)),
                    builderName(TemplateBuilderLookup.track(kind, name)))
                .withGroups(TrackVariantWeights.groupsFor(kind, name))
                .withPeriods(g.periods()));
        }
        return rows;
    }

    /** The display name of each track-side kind, in the order the world lays their rows out. */
    static List<java.util.Map.Entry<TrackKind, String>> trackKindsInOrder() {
        List<java.util.Map.Entry<TrackKind, String>> out = new ArrayList<>();
        out.add(java.util.Map.entry(TrackKind.TILE, "Track"));
        for (PillarSection s : PillarSection.values()) {
            out.add(java.util.Map.entry(PillarTemplateStore.pillarKind(s), "Pillar " + capitalise(s.id())));
        }
        for (PillarAdjunct a : PillarAdjunct.values()) {
            out.add(java.util.Map.entry(PillarTemplateStore.adjunctKind(a), capitalise(a.id())));
        }
        for (TunnelVariant v : TunnelVariant.values()) {
            out.add(java.util.Map.entry(TunnelTemplateStore.tunnelKind(v),
                "Tunnel " + capitalise(v.name().toLowerCase(Locale.ROOT))));
        }
        return out;
    }

    // ---------- nav chrome builders ----------

    /**
     * Every category button shown on the top bar. Order matches the enum
     * declaration so all anchors render the same sequence — Carriages,
     * Contents, Tracks. ARCHITECTURE is intentionally excluded — it has no
     * stamped plots and clicking the button lands the player nowhere useful,
     * so we hide it from the bar until the category actually has content.
     */
    static List<EditorTypeMenusPacket.CategoryButton> buildCategoryBar() {
        List<EditorTypeMenusPacket.CategoryButton> bar = new ArrayList<>(EditorCategory.values().length);
        for (EditorCategory c : EditorCategory.values()) {
            if (c == EditorCategory.ARCHITECTURE) continue;
            bar.add(new EditorTypeMenusPacket.CategoryButton(c.id(), c.displayName()));
        }
        return bar;
    }

    /**
     * Type tabs for the CARRIAGES category. Mirrors the menu builder
     * iteration order so the visual tab index lines up with the row order
     * in the world. Types with no registered variants are skipped — a tab
     * with no teleport target would be a dead click.
     */
    private static List<EditorTypeMenusPacket.TypeTab> buildCarriagesTypeStrip() {
        List<EditorTypeMenusPacket.TypeTab> strip = new ArrayList<>();
        String carriagesCat = EditorCategory.CARRIAGES.name();
        List<CarriageVariant> variants = CarriageVariantRegistry.allVariants();
        // One tab per template row that holds a template, jumping to its first.
        for (CarriagePlotRows.Row row : CarriagePlotRows.Row.values()) {
            for (CarriageVariant v : variants) {
                if (CarriagePlotRows.rowOf(v) != row) continue;
                strip.add(new EditorTypeMenusPacket.TypeTab(
                    carriageRowTypeName(row), carriagesCat, v.id(), v.id()));
                break;
            }
        }
        addPartTab(strip, CarriagePartKind.FLOOR, "Floor");
        addPartTab(strip, CarriagePartKind.WALLS, "Walls");
        addPartTab(strip, CarriagePartKind.ROOF, "Roof");
        addPartTab(strip, CarriagePartKind.DOORS, "Doors");
        return strip;
    }

    private static void addPartTab(
        List<EditorTypeMenusPacket.TypeTab> strip, CarriagePartKind kind, String typeName
    ) {
        List<String> names = CarriagePartRegistry.registeredNames(kind);
        if (names.isEmpty()) return;
        strip.add(new EditorTypeMenusPacket.TypeTab(
            typeName, "PARTS", kind.id(), names.get(0)));
    }

    /**
     * Type tabs for the TRACKS category. Mirrors the
     * {@link #trackMenus(CarriageDims)} iteration order so the tab strip
     * sequence matches the world row layout (track tile, then pillars
     * bottom→top, then stairs, then tunnels).
     */
    private static List<EditorTypeMenusPacket.TypeTab> buildTracksTypeStrip() {
        List<EditorTypeMenusPacket.TypeTab> strip = new ArrayList<>();
        addTrackTab(strip, TrackKind.TILE, "Track");
        for (PillarSection s : PillarSection.values()) {
            addTrackTab(strip, PillarTemplateStore.pillarKind(s),
                "Pillar " + capitalise(s.id()));
        }
        for (PillarAdjunct a : PillarAdjunct.values()) {
            addTrackTab(strip, PillarTemplateStore.adjunctKind(a),
                capitalise(a.id()));
        }
        for (TunnelVariant v : TunnelVariant.values()) {
            addTrackTab(strip, TunnelTemplateStore.tunnelKind(v),
                "Tunnel " + capitalise(v.name().toLowerCase(Locale.ROOT)));
        }
        return strip;
    }

    /**
     * Children of {@code parentId} as packet-shaped variants, ready to
     * inline as the horizontal sub-variant row next to a CONTENTS variant
     * in the nav menu. Empty when the contents id has no group definition
     * or the group has no members. Provenance tints flow through the same
     * fields as top-level variants.
     */
    private static List<EditorTypeMenusPacket.Variant> subVariantsFor(String parentId, String category) {
        java.util.Optional<games.brennan.dungeontrain.train.CarriageContentsGroup> group =
            games.brennan.dungeontrain.editor.CarriageContentsGroupStore.get(parentId);
        if (group.isEmpty()) return java.util.Collections.emptyList();
        List<games.brennan.dungeontrain.train.CarriageContentsGroup.Member> members = group.get().members();
        if (members.isEmpty()) return java.util.Collections.emptyList();
        List<EditorTypeMenusPacket.Variant> out = new ArrayList<>(members.size());
        CarriageContentsWeights weights = CarriageContentsWeights.current();
        for (games.brennan.dungeontrain.train.CarriageContentsGroup.Member m : members) {
            EditorPlotLabels.Provenance prov = EditorPlotLabels.provenanceOf(
                games.brennan.dungeontrain.editor.CarriageContentsStore.fileForId(m.id()));
            // The member's effective gate and Stage links ride along, as the track-side builder's
            // do, so a chip drawn from this row reads the Stage the member is on rather than Custom.
            String primaryStage = m.stageIds().isEmpty() ? null : m.stageIds().get(0);
            TemplateGate g = StageStore.effectiveGate(m.gate(), primaryStage);
            out.add(new EditorTypeMenusPacket.Variant(
                m.id(), m.weight(),
                g.minLevel(), g.maxLevel(), TrainPhase.toMask(g.phases()),
                category, m.id(), m.id(),
                prov.isUser(), prov.isImported(),
                java.util.List.of(), m.stageIds()).withDisplayName(weights.nameFor(m.id()))
                .withBuilder(builderUuid(TemplateBuilderLookup.contents(weights, m.id())),
                    builderName(TemplateBuilderLookup.contents(weights, m.id()))));
        }
        return out;
    }

    /**
     * Sub-variants of a track-side variant as packet-shaped rows — the horizontal row beside its
     * parent in the nav menu, the same affordance the CONTENTS rows use. Empty when the name has no
     * group.
     *
     * <p>Cells carry the parent's {@code modelId} (the kind) with the member's own name as the
     * model name, which is what the click router needs to teleport into the member's plot.</p>
     */
    private static List<EditorTypeMenusPacket.Variant> subVariantsFor(
        TrackKind kind, String parentName, String category, String modelId
    ) {
        java.util.Optional<games.brennan.dungeontrain.track.variant.TrackVariantGroup> group =
            TrackVariantGroupStore.get(kind, parentName);
        if (group.isEmpty() || group.get().isEmpty()) return Collections.emptyList();
        List<games.brennan.dungeontrain.track.variant.TrackVariantGroup.Member> members = group.get().members();
        List<EditorTypeMenusPacket.Variant> out = new ArrayList<>(members.size());
        for (games.brennan.dungeontrain.track.variant.TrackVariantGroup.Member m : members) {
            EditorPlotLabels.Provenance prov = EditorPlotLabels.provenanceOf(
                games.brennan.dungeontrain.track.variant.TrackVariantStore.fileFor(kind, m.id()));
            // Same gate + Stage fields the Sub-Variants companion sends for these members, so the two
            // row builders cannot drift apart. The nav strip draws them as name chips today; the
            // fields cost nothing and are what a chip would need to show a Stage tint later.
            String primaryStage = m.stageIds().isEmpty() ? null : m.stageIds().get(0);
            games.brennan.dungeontrain.template.TemplateGate g =
                StageStore.effectiveGate(m.gate(), primaryStage);
            out.add(new EditorTypeMenusPacket.Variant(
                m.id(), m.weight(),
                g.minLevel(), g.maxLevel(),
                games.brennan.dungeontrain.worldgen.TrainPhase.toMask(g.phases()),
                category, modelId, m.id(),
                prov.isUser(), prov.isImported(),
                java.util.List.of(), m.stageIds()).withDisplayName(TrackVariantWeights.nameFor(kind, m.id()))
                .withBuilder(builderUuid(TemplateBuilderLookup.track(kind, m.id())),
                    builderName(TemplateBuilderLookup.track(kind, m.id())))
                // Dates belong to the member template itself (its weights.json entry), the same
                // place the pick reads them from and the Dates picker writes them to.
                .withPeriods(TrackVariantWeights.gateFor(kind, m.id()).periods())
                // Order, seen again and the weight after the Xth visit: the sheet's Order lines.
                .withVisits(m.visits()));
        }
        return out;
    }

    private static void addTrackTab(
        List<EditorTypeMenusPacket.TypeTab> strip, TrackKind kind, String typeName
    ) {
        List<String> names = TrackVariantRegistry.namesFor(kind);
        if (names.isEmpty()) return;
        strip.add(new EditorTypeMenusPacket.TypeTab(
            typeName, EditorCategory.TRACKS.name(), kind.id(), names.get(0)));
    }

    /**
     * Anchor for an X-extending row: one {@code GAP} past the first plot's
     * {@code -X} cage edge, lifted {@link #Y_ANCHOR_LIFT} blocks above the
     * cage top, centred over the footprint Z.
     */
    static BlockPos anchorForXRow(BlockPos firstOrigin, Vec3i footprint) {
        return new BlockPos(
            firstOrigin.getX() - MENU_GAP,
            firstOrigin.getY() + footprint.getY() + Y_ANCHOR_LIFT,
            firstOrigin.getZ() + footprint.getZ() / 2
        );
    }

    // ---------- Stages management panel ----------

    /** Category token on stage rows — the input handler routes their clicks to {@code editor stage …}. */
    public static final String STAGES_CATEGORY = "stages";

    /** Sentinel modelId for the synthetic "+ New Stage" row (name-cell click opens the name dialog). */
    public static final String STAGE_NEW_SENTINEL = "__new_stage__";

    /**
     * Z offset for the Stages panel — on the carriages nav menu's {@code -Z} side, which is the
     * reader's right now the door panels hold a fixed {@code +X} facing (the Welcome panel takes the
     * {@code +Z} side). Ten blocks clears the nav menu's half-width plus the Stages panel's.
     */
    private static final int STAGES_MENU_Z_OFFSET = -10;

    /** Anchor for the floating Stages panel — beside the carriages nav menu at the door. */
    public static BlockPos stagesMenuAnchor(CarriageDims dims) {
        List<CarriageVariant> variants = CarriageVariantRegistry.allVariants();
        if (variants.isEmpty()) return null;
        BlockPos firstOrigin = CarriageEditor.plotOrigin(variants.get(0), dims);
        if (firstOrigin == null) return null;
        Vec3i footprint = new Vec3i(dims.length(), dims.height(), dims.width());
        return new BlockPos(
            firstOrigin.getX() - MENU_GAP,
            firstOrigin.getY() + footprint.getY() + Y_ANCHOR_LIFT,
            firstOrigin.getZ() + footprint.getZ() / 2 + STAGES_MENU_Z_OFFSET
        );
    }

    /**
     * Z step from the Stages panel to the Stage Blocks panel (the "stage V menu"). The door panels
     * hold a fixed {@code +X} facing, so siblings line up side by side along {@code -Z} — the
     * reader's right. Must clear the Stages panel's half-width plus the Stage Blocks panel's (2.6).
     */
    private static final int STAGE_PANEL_Z_STEP = -6;
    /** Z step from the Stage Blocks panel to the Stage Palette — clears 2.6 + the palette's 3.2. */
    private static final int STAGE_PALETTE_Z_STEP = -7;

    /** Stage Palette panel: the Stage Blocks panel stepped a further {@code -Z}. */
    public static BlockPos stagePaletteAnchor(CarriageDims dims) {
        BlockPos stagePanel = stagePanelAnchor(dims);
        return stagePanel == null ? null : stagePanel.offset(0, 0, STAGE_PALETTE_Z_STEP);
    }

    /**
     * Anchor for the Stage Blocks panel — the Stages panel stepped {@code -Z}. Same fallthrough as
     * {@link #stagesMenuAnchor}: {@code null} when no carriage variants are registered.
     */
    public static BlockPos stagePanelAnchor(CarriageDims dims) {
        BlockPos stages = stagesMenuAnchor(dims);
        return stages == null ? null : stages.offset(0, 0, STAGE_PANEL_Z_STEP);
    }

    /**
     * The Stages management panel: one gated row per Stage (name + min/max/dimension cells, edited via
     * the {@code editor stage …} commands) plus a synthetic "+ New Stage" row whose name-cell click
     * opens the name dialog. {@code null} when there is no anchor (no carriages registered yet).
     */
    public static EditorTypeMenusPacket.Menu buildStagesMenu(CarriageDims dims) {
        BlockPos anchor = stagesMenuAnchor(dims);
        if (anchor == null) return null;
        List<EditorTypeMenusPacket.Variant> rows = new ArrayList<>();
        for (games.brennan.dungeontrain.template.Stage s : StageStore.allStages()) {
            rows.add(stageRow(s));
        }
        // The companion-menu renderer adds its own "+ New" footer row (routed to the StageNameScreen
        // by the input handler), so no synthetic create row is needed here.
        return new EditorTypeMenusPacket.Menu(
            anchor, "Stages", rows, false, "", List.of(), List.of(), false, true);
    }

    /**
     * One Stage as a gated row: {@code modelId} = stage id, {@code name} = display name. Shared by
     * the world-space Stages panel and the editor screen's roster so both read a stage identically.
     */
    public static EditorTypeMenusPacket.Variant stageRow(games.brennan.dungeontrain.template.Stage s) {
        TemplateGate g = s.gate();
        // weight = NO_WEIGHT keeps the row weightless; the gated ctor still carries the gate so
        // the row reads as (name + level/dimension) and the client edit screen can show values.
        EditorTypeMenusPacket.Variant row = new EditorTypeMenusPacket.Variant(
            s.name(), EditorPlotLabelsPacket.NO_WEIGHT,
            g.minLevel(), g.maxLevel(), TrainPhase.toMask(g.phases()),
            STAGES_CATEGORY, s.id(), s.id(), true, false);
        return s.builder() == null ? row : row.withBuilder(s.builder().uuid(), s.builder().name());
    }

    /**
     * Anchor for a Z-extending row: one {@code GAP} past the first plot's
     * {@code -Z} cage edge, lifted {@link #Y_ANCHOR_LIFT} blocks above the
     * cage top, centred over the footprint X.
     */
    private static BlockPos anchorForZRow(BlockPos firstOrigin, Vec3i footprint) {
        return new BlockPos(
            firstOrigin.getX() + footprint.getX() / 2,
            firstOrigin.getY() + footprint.getY() + Y_ANCHOR_LIFT,
            firstOrigin.getZ() - MENU_GAP
        );
    }

    private static String capitalise(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** The wire form of a credit's uuid — {@code ""} for none. */
    private static String builderUuid(games.brennan.dungeontrain.template.BuilderCredit c) {
        return c == null ? "" : c.uuid();
    }

    /** The wire form of a credit's cached name — {@code ""} for none. */
    private static String builderName(games.brennan.dungeontrain.template.BuilderCredit c) {
        return c == null ? "" : c.name();
    }
}
