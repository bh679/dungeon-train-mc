package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.net.EditorPlotLabelsPacket;
import games.brennan.dungeontrain.track.PillarAdjunct;
import games.brennan.dungeontrain.track.PillarSection;
import games.brennan.dungeontrain.portal.PortalRoomMode;
import games.brennan.dungeontrain.portal.PortalRoomSizes;
import games.brennan.dungeontrain.template.Template;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.track.variant.TrackVariantWeights;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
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

/**
 * Server-side enumerator for the floating name+weight labels that hover above
 * each editor plot in a given category. Mirrors the per-category plot
 * enumeration used by {@link EditorCategory#clearAllPlots} and the
 * {@code runEnterCategory} stamping flow in {@code EditorCommand}, so the
 * labels match exactly what's stamped in the world.
 *
 * <p>Each {@link Label} anchors at the centre of the plot's footprint top,
 * lifted one block above the bedrock cage so it floats clearly above the
 * structure and reads from any vantage point in the row.</p>
 *
 * <p>Carriage parts intentionally pass {@link EditorPlotLabelsPacket#NO_WEIGHT}
 * — parts have no random-pick weight pool (their selection is driven by the
 * carriage variant's parts.json), so the renderer omits the weight line for
 * them.</p>
 */
public final class EditorPlotLabels {

    /**
     * One label entry — world anchor, short display name, weight (or NO_WEIGHT),
     * the action-targeting metadata the floating panel needs to dispatch
     * weight / save / reset / clear / contents on click, and an {@code inPlot}
     * flag that the renderer reads to decide whether to render the interactive
     * rows (weight arrows + save/reset/clear + contents button) — those only
     * show on the panel for the plot the player is currently standing in. The
     * read-only name + weight display still renders on every panel.
     *
     * <p>Empty {@code category} means "this is a parts plot — render the plain
     * name label only, no action rows" (parts have a different save/remove
     * command shape that the first iteration doesn't wire up).</p>
     */
    public record Label(
        BlockPos worldPos,
        String name,
        int weight,
        String category,
        String modelId,
        String modelName,
        boolean inPlot,
        boolean isUser,
        boolean isImported,
        int roomLength,
        int roomWidth,
        int roomHeight,
        String roomMode,
        String copiesFloorBlock,
        String copiesRoofBlock,
        int copiesFloorHeight,
        String note
    ) {
        public Label {
            if (note == null) note = "";
        }

        /** The shape before plots carried a note line — none. */
        public Label(BlockPos worldPos, String name, int weight, String category,
                     String modelId, String modelName,
                     boolean inPlot, boolean isUser, boolean isImported,
                     int roomLength, int roomWidth, int roomHeight, String roomMode,
                     String copiesFloorBlock, String copiesRoofBlock, int copiesFloorHeight) {
            this(worldPos, name, weight, category, modelId, modelName, inPlot, isUser, isImported,
                roomLength, roomWidth, roomHeight, roomMode, copiesFloorBlock, copiesRoofBlock, copiesFloorHeight, "");
        }

        /** Copy carrying {@code text} as the line drawn under the name. */
        public Label withNote(String text) {
            return new Label(worldPos, name, weight, category, modelId, modelName,
                inPlot, isUser, isImported, roomLength, roomWidth, roomHeight, roomMode,
                copiesFloorBlock, copiesRoofBlock, copiesFloorHeight, text);
        }

        /** The shape before the floor had a depth — one plane. */
        public Label(BlockPos worldPos, String name, int weight, String category,
                     String modelId, String modelName,
                     boolean inPlot, boolean isUser, boolean isImported,
                     int roomLength, int roomWidth, int roomHeight, String roomMode,
                     String copiesFloorBlock, String copiesRoofBlock) {
            this(worldPos, name, weight, category, modelId, modelName, inPlot, isUser, isImported,
                roomLength, roomWidth, roomHeight, roomMode, copiesFloorBlock, copiesRoofBlock, 1);
        }

        /** Back-compat shape for every category but PORTALS — no authored size or mode to show. */
        public Label(BlockPos worldPos, String name, int weight, String category,
                     String modelId, String modelName,
                     boolean inPlot, boolean isUser, boolean isImported) {
            this(worldPos, name, weight, category, modelId, modelName, inPlot, isUser, isImported,
                EditorPlotLabelsPacket.NO_SIZE, EditorPlotLabelsPacket.NO_SIZE,
                EditorPlotLabelsPacket.NO_SIZE, EditorPlotLabelsPacket.NO_MODE, "", "");
        }

        /** The shape before the Copies palettes existed — no blocks to draw icons for. */
        public Label(BlockPos worldPos, String name, int weight, String category,
                     String modelId, String modelName,
                     boolean inPlot, boolean isUser, boolean isImported,
                     int roomLength, int roomWidth, int roomHeight, String roomMode) {
            this(worldPos, name, weight, category, modelId, modelName, inPlot, isUser, isImported,
                roomLength, roomWidth, roomHeight, roomMode, "", "");
        }

        /** Construct a Label flagged as out-of-plot — the per-category builders use this; the per-player snapshot patches the matching one to inPlot=true. */
        public Label withInPlot(boolean newInPlot) {
            return new Label(worldPos, name, weight, category, modelId, modelName,
                newInPlot, isUser, isImported, roomLength, roomWidth, roomHeight, roomMode,
                copiesFloorBlock, copiesRoofBlock, copiesFloorHeight, note);
        }
    }

    private EditorPlotLabels() {}

    /**
     * Every label that should render for {@code category} at the current world
     * dims. Returns a snapshot — safe to iterate without locking. Empty when
     * the category has no stamped plots ({@link EditorCategory#ARCHITECTURE}
     * today).
     */
    public static List<Label> forCategory(EditorCategory category, CarriageDims dims) {
        return switch (category) {
            case WHOLE -> wholeLabels(dims);
            case CARRIAGES -> carriageLabels(dims);
            case CONTENTS -> contentsLabels(dims);
            case TRACKS -> trackLabels(dims);
            case PORTALS -> portalLabels(dims);
            case BUILDINGS -> buildingLabels();
            case WORKBENCH -> workbenchLabels(dims);
            case ARCHITECTURE -> Collections.emptyList();
        };
    }

    /**
     * One label per whole room (category {@code "WHOLE"}) and per group ({@code "WHOLE_GROUP"}).
     * A group holding a different carriage count than this world's group reads
     * {@code "<label> (N carriages)"} so the author can see why its plot stamped empty.
     */
    private static List<Label> wholeLabels(CarriageDims dims) {
        List<Label> out = new ArrayList<>();
        Vec3i roomFootprint = WholeCarriageEditor.plotSize(games.brennan.dungeontrain.train.WholeKind.ROOM, dims);
        for (games.brennan.dungeontrain.train.WholeCarriage r : games.brennan.dungeontrain.train.WholeCarriageRegistry.all()) {
            BlockPos origin = WholeCarriageEditor.roomPlotOrigin(r, dims);
            if (origin == null) continue;
            Provenance p = provenanceOf(WholeCarriageTemplateStore.fileForId(r.id()));
            out.add(new Label(anchorAbove(origin, roomFootprint),
                games.brennan.dungeontrain.train.WholeWeights.nameFor(games.brennan.dungeontrain.train.WholeKind.ROOM, r.id()),
                games.brennan.dungeontrain.train.WholeWeights.weightFor(games.brennan.dungeontrain.train.WholeKind.ROOM, r.id()),
                PlotCategory.WHOLE.name(), r.id(), r.id(), false, p.isUser, p.isImported));
        }
        Vec3i groupFootprint = WholeCarriageEditor.plotSize(games.brennan.dungeontrain.train.WholeKind.GROUP, dims);
        for (games.brennan.dungeontrain.train.CarriageGroup g : games.brennan.dungeontrain.train.CarriageGroupRegistry.all()) {
            BlockPos origin = WholeCarriageEditor.groupPlotOrigin(g, dims);
            if (origin == null) continue;
            Provenance p = provenanceOf(CarriageGroupTemplateStore.fileForId(g.id()));
            out.add(new Label(anchorAbove(origin, groupFootprint),
                games.brennan.dungeontrain.train.WholeWeights.nameFor(games.brennan.dungeontrain.train.WholeKind.GROUP, g.id()),
                games.brennan.dungeontrain.train.WholeWeights.weightFor(games.brennan.dungeontrain.train.WholeKind.GROUP, g.id()),
                PlotCategory.WHOLE_GROUP.name(), g.id(), g.id(), false, p.isUser, p.isImported));
        }
        Vec3i halfFootprint = WholeCarriageEditor.plotSize(games.brennan.dungeontrain.train.WholeKind.HALF, dims);
        for (games.brennan.dungeontrain.train.WholeCarriage h : games.brennan.dungeontrain.train.WholeHalfRegistry.all()) {
            BlockPos origin = WholeCarriageEditor.halfPlotOrigin(h, dims);
            if (origin == null) continue;
            Provenance p = provenanceOf(WholeHalfTemplateStore.fileForId(h.id()));
            out.add(new Label(anchorAbove(origin, halfFootprint),
                games.brennan.dungeontrain.train.WholeWeights.nameFor(games.brennan.dungeontrain.train.WholeKind.HALF, h.id()),
                games.brennan.dungeontrain.train.WholeWeights.weightFor(games.brennan.dungeontrain.train.WholeKind.HALF, h.id()),
                PlotCategory.WHOLE_HALF.name(), h.id(), h.id(), false, p.isUser, p.isImported));
        }
        return out;
    }

    private static List<Label> carriageLabels(CarriageDims dims) {
        List<CarriageVariant> variants = CarriageVariantRegistry.allVariants();
        List<String> floors = CarriagePartRegistry.registeredNames(CarriagePartKind.FLOOR);
        List<String> walls = CarriagePartRegistry.registeredNames(CarriagePartKind.WALLS);
        List<String> roofs = CarriagePartRegistry.registeredNames(CarriagePartKind.ROOF);
        List<String> doors = CarriagePartRegistry.registeredNames(CarriagePartKind.DOORS);

        List<Label> out = new ArrayList<>(
            variants.size() + floors.size() + walls.size() + roofs.size() + doors.size());

        CarriageWeights weights = CarriageWeights.current();
        String category = EditorCategory.CARRIAGES.name();
        for (CarriageVariant v : variants) {
            BlockPos origin = CarriageEditor.plotOrigin(v, dims);
            if (origin == null) continue;
            // The plot's own box, not the world's: the portal corridor is longer than a carriage,
            // and {@code CarriageEditor.enter} lands the player from this same call — so the label
            // sits over the corridor's real +X end, straight ahead of them.
            Vec3i footprint = new Template.Carriage(v).plotSize(dims);
            int w = weights.weightFor(v.id());
            Provenance p = provenanceOf(CarriageTemplateStore.fileForId(v.id()));
            // `name` is the sign's text and nothing else reads it as an id (parts already put
            // "kind:name" there), so the display label goes straight in; modelName stays the id.
            out.add(new Label(anchorAbove(origin, footprint),
                weights.nameFor(v.id()), w, category, v.id(), v.id(), false, p.isUser, p.isImported));
        }

        addPartLabels(out, CarriagePartKind.FLOOR, floors, dims);
        addPartLabels(out, CarriagePartKind.WALLS, walls, dims);
        addPartLabels(out, CarriagePartKind.ROOF, roofs, dims);
        addPartLabels(out, CarriagePartKind.DOORS, doors, dims);

        return out;
    }

    private static void addPartLabels(
        List<Label> out, CarriagePartKind kind, List<String> names, CarriageDims dims
    ) {
        Vec3i footprint = kind.dims(dims);
        // {@code category="PARTS"} enables NAME → teleport on the name row of
        // every part panel. Save/Reset/Clear/Contents/weight-arrow rows stay
        // hidden because {@code hasActionRow} / {@code hasContentsButton} /
        // {@code hasWeightArrows} only fire on the actionable categories
        // (CARRIAGES / CONTENTS / TRACKS) — parts have no weight pool and a
        // different save/remove flow the floating panel doesn't wire.
        for (String name : names) {
            BlockPos origin = CarriagePartEditor.plotOrigin(kind, name, dims);
            if (origin == null) continue;
            String label = kind.id() + ":" + name;
            Provenance p = provenanceOf(CarriagePartTemplateStore.fileFor(kind, name));
            out.add(new Label(anchorAbove(origin, footprint), label,
                EditorPlotLabelsPacket.NO_WEIGHT, "PARTS", kind.id(), name,
                false, p.isUser, p.isImported));
        }
    }

    private static List<Label> contentsLabels(CarriageDims dims) {
        List<CarriageContents> all = CarriageContentsEditor.residentContents();
        List<Label> out = new ArrayList<>(all.size());
        CarriageContentsWeights weights = CarriageContentsWeights.current();
        String category = EditorCategory.CONTENTS.name();
        for (CarriageContents c : all) {
            BlockPos origin = CarriageContentsEditor.plotOrigin(c, dims);
            if (origin == null) continue;
            // Per plot, as for carriages: a portal corridor's contents are authored in the
            // corridor's longer box, and the roof landing is derived from this same call.
            Vec3i footprint = new Template.Contents(c).plotSize(dims);
            int w = weights.weightFor(c.id());
            Provenance p = provenanceOf(CarriageContentsStore.fileForId(c.id()));
            out.add(new Label(anchorAbove(origin, footprint),
                weights.nameFor(c.id()), w, category, c.id(), c.id(), false, p.isUser, p.isImported)
                .withNote(ContentsPoolNotes.noteFor(c.id())));
        }
        return out;
    }

    private static List<Label> trackLabels(CarriageDims dims) {
        List<Label> out = new ArrayList<>();

        // Track tile — every registered name (default + customs).
        addTrackKindLabels(out, TrackKind.TILE, dims);

        // Pillars — bottom / middle / top, each with their named variants.
        for (PillarSection s : PillarSection.values()) {
            addTrackKindLabels(out, PillarTemplateStore.pillarKind(s), dims);
        }

        // Pillar adjuncts (stairs, etc.).
        for (PillarAdjunct a : PillarAdjunct.values()) {
            addTrackKindLabels(out, PillarTemplateStore.adjunctKind(a), dims);
        }
        // A stairs platform's box is the author's to choose, so its label carries the live size for
        // the [-] N [+] rows — and nothing else a room carries.
        for (int i = 0; i < out.size(); i++) {
            Label l = out.get(i);
            if (TrackKind.ADJUNCT_STAIRS_PLATFORM.id().equals(l.modelId())) {
                out.set(i, withSizeOnly(l, TrackSidePlots.footprint(TrackKind.ADJUNCT_STAIRS_PLATFORM, l.modelName(), dims)));
            }
        }

        // Tunnels — section + portal, each with their named variants.
        for (TunnelVariant v : TunnelVariant.values()) {
            addTrackKindLabels(out, TunnelTemplateStore.tunnelKind(v), dims);
        }

        return out;
    }

    private static List<Label> buildingLabels() {
        List<String> names = games.brennan.dungeontrain.building.BuildingRegistry.names();
        List<Label> out = new ArrayList<>(names.size());
        String category = EditorCategory.BUILDINGS.name();
        for (String name : names) {
            BlockPos origin = BuildingEditor.registeredPlotOrigin(name);
            if (origin == null) continue;
            Vec3i footprint = games.brennan.dungeontrain.building.BuildingSizes.sizeOf(name);
            java.nio.file.Path file = games.brennan.dungeontrain.building.BuildingStore.playerFile(name);
            Provenance p = file == null ? new Provenance(false, false) : provenanceOf(file);
            out.add(new Label(anchorAbove(origin, footprint), name, new Template.Building(name).weight(), category,
                games.brennan.dungeontrain.building.Buildings.MODEL_ID, name, false, p.isUser, p.isImported));
        }
        // The official Lost City row: labelled over the slot, which every one of them fits.
        String official = PlotCategory.LOST_CITY.name();
        for (games.brennan.dungeontrain.building.LostCityReferences.Reference ref
                : games.brennan.dungeontrain.building.LostCityReferences.all()) {
            BlockPos origin = LostCityReferenceEditor.plotOrigin(ref.name());
            if (origin == null) continue;
            out.add(new Label(anchorAbove(origin, games.brennan.dungeontrain.building.Buildings.MAX_SIZE), ref.name(),
                EditorPlotLabelsPacket.NO_WEIGHT, official, LostCityReferenceEditor.MODEL_ID, ref.name(), false, false, false));
        }
        return out;
    }

    /** One label per staged build, over its recorded plot: the relay's name, no weight. */
    private static List<Label> workbenchLabels(CarriageDims dims) {
        net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return Collections.emptyList();
        net.minecraft.server.level.ServerLevel overworld = server.overworld();
        List<Label> out = new ArrayList<>();
        String category = EditorCategory.WORKBENCH.name();
        for (games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild build
                : games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore.list()) {
            BlockPos origin = WorkbenchEditor.plotOrigin(overworld, build.stagedId());
            if (origin == null) continue;
            Label label = new Label(anchorAbove(origin, build.size()), build.stagedId(), EditorPlotLabelsPacket.NO_WEIGHT,
                category, WorkbenchEditor.MODEL_ID, build.stagedId(), false, true, false);
            // A staged room's panel carries what a Dimensions room's does, so it gets the same rows.
            boolean room = games.brennan.dungeontrain.builder.relay.BuilderRelayKinds.kindOf(build.relayKind())
                == games.brennan.dungeontrain.builder.BuilderPhotoPaths.Kind.PORTAL_ROOM;
            out.add(room ? withRoomFacts(label,
                games.brennan.dungeontrain.editor.workbench.WorkbenchRooms.nameFor(build.stagedId()), dims) : label);
        }
        return out;
    }

    private static List<Label> portalLabels(CarriageDims dims) {
        List<Label> out = new ArrayList<>();
        addTrackKindLabels(out, TrackKind.PORTAL_ROOM, dims, EditorCategory.PORTALS);
        // A portal room is the one plot whose box AND boundary the author chooses, so its label
        // carries the live size for the [-] N [+] rows and the mode for the Walls button.
        for (int i = 0; i < out.size(); i++) {
            out.set(i, withRoomFacts(out.get(i), out.get(i).modelName(), dims));
        }
        // After the room loop, so a frame never carries a room's size or settings tag: the frame
        // panel draws its own rows from the frame's sync packet and the status packet instead.
        addChunkFrameLabels(out);
        return out;
    }

    /**
     * One panel per chunk frame, over its plot beside the Dimensions rooms. Category
     * {@code CHUNK_FRAMES} and model id {@code chunk_frame}, so it can never be mistaken for a portal
     * room of the same name.
     */
    private static void addChunkFrameLabels(List<Label> out) {
        String category = PlotCategory.CHUNK_FRAMES.name();
        for (String name : games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry.names()) {
            BlockPos origin = ChunkFrameEditor.registeredPlotOrigin(name);
            if (origin == null) continue;
            Provenance p = provenanceOf(games.brennan.dungeontrain.portal.chunkframe.ChunkFrameStore.fileFor(name));
            int weight = games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMetaStore.get(name).weight();
            out.add(new Label(anchorAbove(origin, ChunkFrameEditor.plotSize(name)),
                name, weight, category, ChunkFrameEditor.MODEL_ID, name, false, p.isUser, p.isImported));
        }
    }

    /**
     * {@code l} carrying room {@code roomName}'s live size, settings tag and Copies blocks — what the
     * [-] N [+] rows, the Walls button and the Copies rows draw from. {@code roomName} is a Dimensions
     * room's name or a staged room's ({@link games.brennan.dungeontrain.editor.workbench.WorkbenchRooms}).
     */
    private static Label withRoomFacts(Label l, String roomName, CarriageDims dims) {
        Vec3i size = PortalRoomSizes.sizeOf(roomName, dims);
        // Resolved rather than passed through raw, so the row shows the mode the room will
        // actually behave as even when the tag on disk is absent or misspelt.
        String mode = games.brennan.dungeontrain.portal.PortalRoomSettings.of(roomName).toTag();
        // The Copies blocks travel with the label so the two rows can draw their icons without
        // a packet of their own: the rows already live on this panel, and each is one short id,
        // empty for every room that is not repeating a block.
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(mode);
        boolean single = settings.effectiveCopies().repeatsOneBlock();
        games.brennan.dungeontrain.portal.PortalRoomCopiesVariant palettes = single
            ? games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.forRoom(roomName, settings.copies())
            : games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.empty();
        String copiesFloorBlock = palettes.iconBlockId(
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.Plane.FLOOR);
        String copiesRoofBlock = palettes.iconBlockId(
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.Plane.ROOF);
        // As the stamp will lay it: clamped to the room, so the row never promises a depth
        // the roof would not survive.
        int copiesFloorHeight = games.brennan.dungeontrain.portal.PortalRoomSinglePlanes
            .floorHeightFor(palettes, size);
        return new Label(l.worldPos(), l.name(), l.weight(), l.category(),
            l.modelId(), l.modelName(), l.inPlot(), l.isUser(), l.isImported(),
            size.getX(), size.getZ(), size.getY(), mode, copiesFloorBlock, copiesRoofBlock,
            copiesFloorHeight);
    }

    /** {@code l} carrying a box size and no room settings — a stairs platform's label. */
    private static Label withSizeOnly(Label l, Vec3i size) {
        return new Label(l.worldPos(), l.name(), l.weight(), l.category(),
            l.modelId(), l.modelName(), l.inPlot(), l.isUser(), l.isImported(),
            size.getX(), size.getZ(), size.getY(), games.brennan.dungeontrain.net.EditorPlotLabelsPacket.NO_MODE,
            "", "", 1);
    }

    private static void addTrackKindLabels(List<Label> out, TrackKind kind, CarriageDims dims) {
        addTrackKindLabels(out, kind, dims, EditorCategory.TRACKS);
    }

    private static void addTrackKindLabels(List<Label> out, TrackKind kind, CarriageDims dims,
                                           EditorCategory owner) {
        String category = owner.name();
        // The modelId is the kind tag (e.g. "tile", "pillar_bottom", "portal_room")
        // — that's what the existing weight commands key on. modelName is the
        // bare variant name segment.
        String modelId = kind.id();
        for (String name : TrackVariantRegistry.namesFor(kind)) {
            // Per-name footprint: a portal room is as long as its author made it, so the label
            // anchor has to follow the individual plot rather than a kind-wide size.
            Vec3i footprint = TrackSidePlots.footprint(kind, name, dims);
            BlockPos origin = TrackSidePlots.plotOrigin(kind, name, dims);
            int w = TrackVariantWeights.weightFor(kind, name);
            Provenance p = provenanceOf(
                games.brennan.dungeontrain.track.variant.TrackVariantStore.fileFor(kind, name));
            out.add(new Label(anchorAbove(origin, footprint),
                TrackVariantWeights.nameFor(kind, name), w, category, modelId, name,
                false, p.isUser, p.isImported));
        }
    }

    /**
     * Resolve the {@code (isUser, isImported)} provenance pair for the
     * variant whose canonical user-folder file is {@code file}. Falls
     * through to {@code (false, false)} (bundled) when neither tier has
     * the file.
     *
     * <p>{@code file} is always the {@code user/...} path — the canonical
     * "where would a save land" location for this variant. The method
     * splits the path into {@code (subSlug, basenameWithExt)} relative
     * to the user-content root and delegates to
     * {@link UserContentPaths#provenanceOf(String, String)}, which checks
     * {@code user/} first and then every imported package directory.</p>
     */
    static Provenance provenanceOf(java.nio.file.Path file) {
        java.nio.file.Path userRoot = UserContentPaths.root();
        java.nio.file.Path relPath;
        try {
            relPath = userRoot.relativize(file);
        } catch (IllegalArgumentException unrelated) {
            // file lives outside user-root (e.g. dev-mode source-tree write) —
            // treat as user-only (no imported overlay).
            return new Provenance(java.nio.file.Files.isRegularFile(file), false);
        }
        if (relPath.getNameCount() == 0) return new Provenance(false, false);
        // Split into subSlug + basenameWithExt — every editor sub-tree is at
        // least one level deep (templates/foo.nbt, parts/floor/foo.nbt, …),
        // and the importer mirrors that structure.
        String filename = relPath.getFileName().toString();
        java.nio.file.Path parent = relPath.getParent();
        String subSlug = parent == null ? "" : parent.toString().replace('\\', '/');
        UserContentPaths.Provenance p = UserContentPaths.provenanceOf(subSlug, filename);
        return credited(p, hasCredit(subSlug, filename));
    }

    /**
     * Whether this template carries somebody else's byline.
     *
     * <p>A credit is filed only for work that is not the player's own — {@code BuilderRelayDownload}
     * clears it when the build is theirs and files one otherwise — so its presence IS the answer,
     * with no player to compare against (this runs where the roster is built, which has none).</p>
     */
    private static boolean hasCredit(String subSlug, String filename) {
        return games.brennan.dungeontrain.builder.relay.BuilderTemplateSource.identityOf(subSlug, filename)
                .map(id -> games.brennan.dungeontrain.builder.relay.BuildCredits
                        .get(id.kind(), id.subKind(), id.id()) != null)
                .orElse(false);
    }

    /**
     * The directory's answer, corrected by the byline.
     *
     * <p>A build downloaded from another player lands in the active package and would otherwise read
     * as the player's own from that moment on — and stay that way however much they edit it, since
     * nothing on disk said whose work it was. A credit says, and outranks the directory in that one
     * direction only: a bundled file cannot carry one, and a file already in another package is
     * imported for a reason that does not need this one.</p>
     */
    static Provenance credited(UserContentPaths.Provenance dir, boolean credited) {
        if (credited && dir == UserContentPaths.Provenance.USER) return new Provenance(false, true);
        return new Provenance(dir.isUser(), dir.isImported());
    }

    /** Lightweight pair returned by {@link #provenanceOf(java.nio.file.Path)}. Lives here so the call sites stay one line each. */
    record Provenance(boolean isUser, boolean isImported) {}

    /**
     * Anchor above the footprint top, sitting over the +X back-most block of
     * the template (Z still centred), lifted one block above the bedrock
     * cage. The cage extends one block past the footprint on every face, so
     * adding {@code footprint.y + 2} clears the top of the cage with a
     * one-block gap.
     */
    public static BlockPos anchorAbove(BlockPos origin, Vec3i footprint) {
        return new BlockPos(
            origin.getX() + footprint.getX() - 1,
            origin.getY() + footprint.getY() + 2,
            origin.getZ() + footprint.getZ() / 2
        );
    }
}
