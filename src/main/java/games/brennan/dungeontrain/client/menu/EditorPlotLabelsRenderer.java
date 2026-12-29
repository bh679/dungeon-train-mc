package games.brennan.dungeontrain.client.menu;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.EditorPlotLabelsPacket;
import games.brennan.dungeontrain.editor.PlotCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.slf4j.Logger;

import java.util.List;

/**
 * Client-side renderer for the floating editor-plot control panels. Each panel
 * is a small world-space billboard above a stamped template plot, showing the
 * model name plus interactive controls (weight arrows, save / reset / clear,
 * and template-specific buttons like Contents for carriages).
 *
 * <p>Fixed facing ({@link EditorPanelFacing#plotPanel()}): the panel faces
 * {@code -X}, toward a player standing on the plot, and holds still as the
 * camera moves rather than turning to follow it.</p>
 *
 * <p>Layout (top → bottom, only the rows applicable to the entry's category
 * are rendered):
 * <ol>
 *   <li><b>Name</b> — always.</li>
 *   <li><b>Weight</b> — when {@code weight != NO_WEIGHT}: {@code [-] xN [+]}.</li>
 *   <li><b>Actions</b> — when the entry has an actionable category
 *       (CARRIAGES / CONTENTS / TRACKS pillars/adjuncts/tunnels):
 *       {@code [Save 70%][R 15%][C 15%]}.</li>
 *   <li><b>Contents</b> — CARRIAGES only.</li>
 * </ol></p>
 *
 * <p>All layout constants are package-private so
 * {@link games.brennan.dungeontrain.client.menu.plot.EditorPlotPanelRaycast}
 * shares the same numbers — the raycast hit math and the visible cells must
 * match exactly or the wrong cell highlights / dispatches.</p>
 */
@EventBusSubscriber(
    modid = DungeonTrain.MOD_ID,
    value = Dist.CLIENT
)
public final class EditorPlotLabelsRenderer {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Cell kinds the raycast and input handler need to identify. Order doesn't
     * matter — only the values are referenced by name.
     */
    public enum CellKind {
        NONE,
        /** Name row — clicking teleports the player to this template's plot (lands on top by default). Always clickable. */
        NAME,
        /**
         * A number row — the whole row is one cell: click steps up, shift- or right-click steps
         * down, cmd-click types it ({@link games.brennan.dungeontrain.client.menu.number.NumberStepper}).
         */
        WEIGHT_NUMBER,
        ACTION_SAVE,
        ACTION_RESET,
        ACTION_CLEAR,
        BUTTON_CONTENTS,
        /** "Enter" row — clicking teleports the player INSIDE the plot (under the cage). Visible only when already inPlot. */
        BUTTON_ENTER_INSIDE,
        /** A room dimension row — one number cell, like {@link #WEIGHT_NUMBER}. */
        LENGTH_NUMBER,
        WIDTH_NUMBER,
        HEIGHT_NUMBER,
        /** The whole mode row — one button, clicking it steps to the next mode. */
        MODE_CYCLE,
        /** The seal row — only shown while the mode seals. Takes the block from the hand. */
        LOCK_HELD,
        /** The sub-mode row — only shown while the mode makes copies. */
        COPIES_CYCLE,
        /** The floor row under it — sets the floor palette from the hand. */
        COPIES_FLOOR_HELD,
        /** The Edit half of that row — opens the Block Variant menu on the floor palette. */
        COPIES_FLOOR_EDIT,
        /** The number between the floor's icon and its Edit button — how deep the floor is laid. */
        COPIES_FLOOR_HEIGHT_NUMBER,
        /** The roof row — the same two halves, aimed at the plane over the player's head. */
        COPIES_ROOF_HELD,
        COPIES_ROOF_EDIT,
        /** The furnishing row — whether the room takes a contents template, and how it is fitted. */
        ROOM_CONTENTS_CYCLE,
        /** The ground row — which row an Endless Open copy repeats as its floor. */
        GROUND_CYCLE,
        /** The Everything Below checkbox under it. */
        GROUND_BELOW_TOGGLE,
        /** The door-wall row — whether a copy carries its own wall through a corridor mouth. */
        DOOR_WALL_CYCLE,
        /** The sky row — whether the room is lit as though it stood outdoors, and under which sky. */
        ROOM_SKY_CYCLE,
        /** The fog row — Auto (the walls mode's answer), On or Off. */
        ROOM_FOG_CYCLE,
        /** The drift row — whether a Bedrock room is shared through the relay. */
        ROOM_DRIFT_CYCLE,
        /** The gravestones row — whether the room's signs name recently dead players. */
        ROOM_GRAVES_CYCLE,
        /** The entrance row — whether the entrance hallway leads back to the train. */
        ENTRANCE_CYCLE,
        /** The author-lock row — whether the room stocks its shelves from one person. */
        ROOM_BOOKS_CYCLE,
        /** The Edit half of that row — the weights and the band, which only a stocking room has. */
        ROOM_BOOKS_EDIT,
        /** The extra-corridors row — only shown while the walls repeat. */
        EXITS_CYCLE,
        /** How far apart those extra corridors go — one number cell. */
        EXIT_EVERY_NUMBER,
        /** How often the base pair's exit is walled off — one number cell. */
        EXIT_MOVE_NUMBER,
        /** Top-right {@code ↻} on the name row — face the player; shift resets to the grid. */
        FACE,
        /** Chunk frame Dimension row — one of four cells, the frame's current dimension lit. */
        FRAME_DIM_BEDROCK,
        FRAME_DIM_VOID,
        FRAME_DIM_WORLD_BORDER,
        FRAME_DIM_ENDLESS_OPEN,
        FRAME_DIM_PLANK_BRIDGE,
        /** Endless open frame's Ground row — the held half sets it from the hand, Edit opens the menu. */
        FRAME_GROUND_HELD,
        FRAME_GROUND_EDIT,
        /** Endless open frame's Door distance — one number cell. */
        FRAME_DOOR_DISTANCE_NUMBER,
        /** An Endless Open room's Door distance — one number cell. */
        DOOR_DISTANCE_NUMBER,
        /** Chunk frame Min Lv | Max Lv row — two number cells. */
        FRAME_MIN_LEVEL_NUMBER,
        FRAME_MAX_LEVEL_NUMBER,
        /** Chunk frame Phases… | Stage… row — two drill-in buttons. */
        FRAME_PHASES,
        FRAME_STAGE,
        /** Chunk frame All | None row. */
        FRAME_ROOMS_ALL,
        FRAME_ROOMS_NONE,
        /**
         * One chunk room's on/off toggle. Repeated once per room, so which room it is comes from the
         * row ({@link Hovered#row}), not the cell.
         */
        FRAME_ROOM_TOGGLE,
        /** Chunk frame Save — full-width. */
        FRAME_SAVE
    }

    /**
     * The rows a panel can show, in display order.
     *
     * <p><b>Single source of truth for the row walk.</b> Counting, hit-testing and drawing used to
     * re-derive the sequence independently with their own cursors, so a row inserted at a different
     * position in any one of them made clicks land on the wrong cell. They all consume
     * {@link #rows} now, so the three cannot drift.</p>
     */
    public enum RowKind {
        NAME, NOTE, WEIGHT, LENGTH, WIDTH, HEIGHT, MODE, LOCK, COPIES, COPIES_FLOOR, COPIES_ROOF, GROUND, GROUND_BELOW,
        DOOR_WALL,
        DOOR_OFFSET, DOOR_DISTANCE, ENTRANCE, ROOM_CONTENTS, ROOM_BOOKS, ROOM_GRAVES, ROOM_SKY, ROOM_FOG, ROOM_DRIFT, EXITS, EXIT_EVERY, EXIT_MOVE, ENTER,
        ACTION, CONTENTS,
        /**
         * The chunk frame panel's rows. {@link #FRAME_ROOM} repeats once per chunk-dimension room,
         * so a frame panel's row count follows the frame's sync snapshot
         * ({@link games.brennan.dungeontrain.client.ChunkFrameRoomsClient}); {@link #FRAME_LOADING}
         * stands in for the snapshot-backed rows until it arrives.
         */
        FRAME_DIMENSION, FRAME_GROUND, FRAME_DOOR_DISTANCE, FRAME_LEVELS, FRAME_GATE, FRAME_ROOMS_ALL,
        FRAME_ROOM, FRAME_LOADING, FRAME_SAVE
    }

    /**
     * How much of the Books row the value keeps when an Edit button shares it. Wide enough for
     * "Books: Author Mix" at the panel's text scale, leaving a button that is still comfortably
     * clickable.
     */
    private static final double BOOKS_CYCLE_SHARE = 0.72;

    /** The rows {@code entry} shows, top to bottom. */
    public static RowKind[] rows(EditorPlotLabelsPacket.Entry entry) {
        if (isFramePanel(entry)) return frameRows(entry);
        RowKind[] buf = new RowKind[RowKind.values().length];
        int n = 0;
        buf[n++] = RowKind.NAME;
        if (!entry.note().isEmpty()) buf[n++] = RowKind.NOTE;
        if (entry.weight() != EditorPlotLabelsPacket.NO_WEIGHT) buf[n++] = RowKind.WEIGHT;
        if (hasDimensionRows(entry)) {
            buf[n++] = RowKind.LENGTH;
            buf[n++] = RowKind.WIDTH;
            buf[n++] = RowKind.HEIGHT;
        }
        if (hasModeRow(entry)) buf[n++] = RowKind.MODE;
        if (hasLockRow(entry)) buf[n++] = RowKind.LOCK;
        if (hasCopiesRow(entry)) buf[n++] = RowKind.COPIES;
        if (hasCopiesBlockRow(entry)) {
            buf[n++] = RowKind.COPIES_FLOOR;
            buf[n++] = RowKind.COPIES_ROOF;
        }
        if (hasGroundRow(entry)) buf[n++] = RowKind.GROUND;
        if (hasGroundBelowRow(entry)) buf[n++] = RowKind.GROUND_BELOW;
        if (hasDoorWallRow(entry)) buf[n++] = RowKind.DOOR_WALL;
        if (hasDoorOffsetRow(entry)) buf[n++] = RowKind.DOOR_OFFSET;
        if (hasDoorDistanceRow(entry)) buf[n++] = RowKind.DOOR_DISTANCE;
        if (hasEntranceRow(entry)) buf[n++] = RowKind.ENTRANCE;
        if (hasRoomContentsRow(entry)) buf[n++] = RowKind.ROOM_CONTENTS;
        if (hasRoomBooksRow(entry)) buf[n++] = RowKind.ROOM_BOOKS;
        if (hasRoomGravesRow(entry)) buf[n++] = RowKind.ROOM_GRAVES;
        if (hasRoomSkyRow(entry)) buf[n++] = RowKind.ROOM_SKY;
        if (hasRoomFogRow(entry)) buf[n++] = RowKind.ROOM_FOG;
        if (hasRoomDriftRow(entry)) buf[n++] = RowKind.ROOM_DRIFT;
        if (hasExitsRow(entry)) buf[n++] = RowKind.EXITS;
        if (hasExitEveryRow(entry)) buf[n++] = RowKind.EXIT_EVERY;
        if (hasExitMoveRow(entry)) buf[n++] = RowKind.EXIT_MOVE;
        if (hasEnterRow(entry)) buf[n++] = RowKind.ENTER;
        if (hasActionRow(entry)) buf[n++] = RowKind.ACTION;
        if (hasContentsButton(entry)) buf[n++] = RowKind.CONTENTS;
        return java.util.Arrays.copyOf(buf, n);
    }

    // ---------- chunk frame panel ----------

    /** Whether {@code entry} is a chunk frame's panel. */
    public static boolean isFramePanel(EditorPlotLabelsPacket.Entry entry) {
        return entry.plotCategory() == PlotCategory.CHUNK_FRAMES;
    }

    /** The frame's rooms snapshot, only while the player stands in its plot (the rows that use it are in-plot only). */
    public static java.util.Optional<games.brennan.dungeontrain.net.ChunkFrameRoomsSyncPacket> frameSnapshot(
        EditorPlotLabelsPacket.Entry entry
    ) {
        if (!entry.inPlot() || !isFramePanel(entry)) return java.util.Optional.empty();
        return games.brennan.dungeontrain.client.ChunkFrameRoomsClient.snapshot(entry.modelName());
    }

    /**
     * A frame panel's rows: Name, Dimension, Weight, Min|Max, Phases|Stage, All|None, one row per
     * chunk room, Save. Everything but the name and the weight display needs the player in the plot;
     * the Dimension and room rows need the sync snapshot too, and a Loading row stands in for them
     * until it arrives.
     */
    private static RowKind[] frameRows(EditorPlotLabelsPacket.Entry entry) {
        java.util.List<RowKind> buf = new java.util.ArrayList<>();
        buf.add(RowKind.NAME);
        if (!entry.note().isEmpty()) buf.add(RowKind.NOTE);
        var snap = frameSnapshot(entry);
        if (snap.isPresent()) buf.add(RowKind.FRAME_DIMENSION);
        if (entry.weight() != EditorPlotLabelsPacket.NO_WEIGHT) buf.add(RowKind.WEIGHT);
        if (entry.inPlot()) {
            if (frameIsEndlessOpen(entry)) buf.add(RowKind.FRAME_GROUND);
            if (frameOpensDoorDistance(entry)) buf.add(RowKind.FRAME_DOOR_DISTANCE);
            buf.add(RowKind.FRAME_LEVELS);
            buf.add(RowKind.FRAME_GATE);
            if (snap.isPresent()) {
                buf.add(RowKind.FRAME_ROOMS_ALL);
                for (int i = 0; i < snap.get().rooms().size(); i++) buf.add(RowKind.FRAME_ROOM);
            } else {
                buf.add(RowKind.FRAME_LOADING);
            }
            buf.add(RowKind.FRAME_SAVE);
        }
        return buf.toArray(new RowKind[0]);
    }

    /**
     * The chunk room behind row {@code rowIdx} of a frame panel, or null when that row is not a room
     * toggle. Rooms are listed in snapshot order from the first {@link RowKind#FRAME_ROOM} row down.
     */
    public static String frameRoomAt(EditorPlotLabelsPacket.Entry entry, int rowIdx) {
        RowKind[] rows = rows(entry);
        if (rowIdx < 0 || rowIdx >= rows.length || rows[rowIdx] != RowKind.FRAME_ROOM) return null;
        int first = 0;
        while (rows[first] != RowKind.FRAME_ROOM) first++;
        var snap = frameSnapshot(entry);
        if (snap.isEmpty()) return null;
        java.util.List<String> rooms = snap.get().rooms();
        int i = rowIdx - first;
        return i < rooms.size() ? rooms.get(i) : null;
    }

    /** The Dimension row's four cells: command token and label, in display order. */
    public static final String[] FRAME_DIM_TOKENS = {"bedrock", "void", "world_border", "endless_open", "plank_bridge"};
    public static final String[] FRAME_DIM_LABELS = {"Bedrock lock", "Void", "World border", "Endless open", "Plank bridge"};
    private static final CellKind[] FRAME_DIM_CELLS = {CellKind.FRAME_DIM_BEDROCK, CellKind.FRAME_DIM_VOID,
        CellKind.FRAME_DIM_WORLD_BORDER, CellKind.FRAME_DIM_ENDLESS_OPEN, CellKind.FRAME_DIM_PLANK_BRIDGE};

    /** The Dimension row's cell at {@code hitX}: one equal cell per dimension, left to right. */
    static CellKind frameDimensionCell(double halfW, double hitX) {
        double w = halfW * 2.0;
        int n = FRAME_DIM_CELLS.length;
        int i = (int) Math.floor((hitX + halfW) / w * n);
        return FRAME_DIM_CELLS[Math.max(0, Math.min(n - 1, i))];
    }

    /** Whether the frame behind {@code entry} stands its chunk on an Endless open plain. */
    public static boolean frameIsEndlessOpen(EditorPlotLabelsPacket.Entry entry) {
        return frameSnapshot(entry).map(s -> "endless_open".equals(s.dimension())).orElse(false);
    }

    /** True when the frame stands its doors out from the chunk: Endless open and Plank bridge. */
    public static boolean frameOpensDoorDistance(EditorPlotLabelsPacket.Entry entry) {
        return frameSnapshot(entry).map(s -> "endless_open".equals(s.dimension())
            || "plank_bridge".equals(s.dimension())).orElse(false);
    }

    /** What the frame Door distance row reads, e.g. {@code "Door distance 16"}. */
    public static String frameDoorDistanceLabel(int blocks) {
        return "Door distance " + blocks;
    }

    /** Whether the room Door distance row shows: under Endless Open, the walls-open mode. */
    public static boolean hasDoorDistanceRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry) && entry.roomMode() != null
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode()).doorDistanceApplies();
    }

    /** The room Door distance row's label. */
    public static String doorDistanceLabel(String modeTag) {
        return MenuLang.t("plot.door_distance",
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).doorDistance().value());
    }

    /** The command token a Dimension cell sends, or null for any other cell. */
    public static String frameDimensionToken(CellKind cell) {
        return switch (cell) {
            case FRAME_DIM_BEDROCK -> FRAME_DIM_TOKENS[0];
            case FRAME_DIM_VOID -> FRAME_DIM_TOKENS[1];
            case FRAME_DIM_WORLD_BORDER -> FRAME_DIM_TOKENS[2];
            case FRAME_DIM_ENDLESS_OPEN -> FRAME_DIM_TOKENS[3];
            case FRAME_DIM_PLANK_BRIDGE -> FRAME_DIM_TOKENS[4];
            default -> null;
        };
    }

    /** {@code left} on the left half of the row, {@code right} on the right. */
    private static CellKind halfCell(double hitX, CellKind left, CellKind right) {
        return hitX < 0 ? left : right;
    }

    /** What a frame room toggle reads, e.g. {@code "ocean [ON]"}. */
    public static String frameRoomLabel(String room, boolean on) {
        return room + (on ? " [ON]" : " [OFF]");
    }

    /** The Stage cell's label for stage id {@code stageId} ({@code ""} = the frame's own gate). */
    public static String frameStageLabel(String stageId) {
        return "Stage: " + (stageId == null || stageId.isEmpty() ? "Custom" : stageId);
    }

    /**
     * Whether the status overlay is reporting this frame. It is pushed separately from the panel
     * snapshot, so for a tick after stepping between plots it can still describe the last one.
     */
    public static boolean statusIsFor(EditorPlotLabelsPacket.Entry entry) {
        return PlotCategory.CHUNK_FRAMES.id().equals(games.brennan.dungeontrain.client.EditorStatusHudOverlay.category())
            && entry.modelName().equals(games.brennan.dungeontrain.client.EditorStatusHudOverlay.modelName());
    }

    /**
     * Whether {@code entry} is a dimensional carriage room's panel — a Dimensions plot, or a room
     * staged in the Workbench. A Workbench panel only carries a room size and mode when its build is
     * a room, so the size / mode checks beside this keep every other staged kind out.
     */
    static boolean isRoomPanel(EditorPlotLabelsPacket.Entry entry) {
        return entry.plotCategory() == PlotCategory.PORTALS || entry.plotCategory() == PlotCategory.WORKBENCH;
    }

    /**
     * What this room does at its walls — portal rooms only, and only while the player is standing in
     * the plot, on the same reasoning as the dimension rows.
     *
     * <p>Sits directly under them because it is the same kind of fact: a property of the room's box
     * rather than of the template inside it.</p>
     */
    public static boolean hasModeRow(EditorPlotLabelsPacket.Entry entry) {
        return entry.inPlot()
            && isRoomPanel(entry)
            && !EditorPlotLabelsPacket.NO_MODE.equals(entry.roomMode());
    }

    /**
     * Length / width / height steppers — portal rooms only, and only while the player is standing
     * in the plot. A portal room is the one plot kind whose box the author chooses, so it is the
     * only one with anything to step.
     */
    public static boolean hasDimensionRows(EditorPlotLabelsPacket.Entry entry) {
        return entry.inPlot()
            && (isRoomPanel(entry) || isStairsPlatformPanel(entry))
            && entry.roomLength() != EditorPlotLabelsPacket.NO_SIZE;
    }

    /**
     * Whether {@code entry} is a stairs platform's panel — the one Tracks plot whose box the author
     * chooses. It gets the dimension rows and nothing else a room has: no walls, copies or sky.
     */
    public static boolean isStairsPlatformPanel(EditorPlotLabelsPacket.Entry entry) {
        return entry.plotCategory() == PlotCategory.TRACKS
            && STAIRS_PLATFORM_MODEL_ID.equals(entry.modelId());
    }

    /** {@code Template.Adjunct#id()} for the stairs platform — {@code "adjunct_" + PillarAdjunct id}. */
    public static final String STAIRS_PLATFORM_MODEL_ID =
        "adjunct_" + games.brennan.dungeontrain.track.PillarAdjunct.STAIRS_PLATFORM.id();

    /** The value a dimension row displays, or {@code -1} if {@code kind} is not a dimension row. */
    public static int dimensionValue(EditorPlotLabelsPacket.Entry entry, RowKind kind) {
        return switch (kind) {
            case LENGTH -> entry.roomLength();
            case WIDTH -> entry.roomWidth();
            case HEIGHT -> entry.roomHeight();
            default -> -1;
        };
    }

    /** Command token for a dimension row's axis — {@code length} / {@code width} / {@code height}. */
    public static String dimensionAxis(RowKind kind) {
        return switch (kind) {
            case LENGTH -> "length";
            case WIDTH -> "width";
            case HEIGHT -> "height";
            default -> "";
        };
    }

    /**
     * Whether the Lock row shows: only when the walls seal, since a shell is the one thing the
     * block describes.
     *
     * <p>Both sealing modes — Bedrock and Chunk Dimension — because both write the same skin;
     * see {@code PortalRoomSettings.lockApplies}. Hidden rather than dimmed elsewhere, the same way
     * the Copies row is absent under walls that make no copies.</p>
     */
    public static boolean hasLockRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry) && hasLockRowFor(entry.roomMode());
    }

    /** The same question asked of a mode tag alone — what the command menu has to hand. */
    public static boolean hasLockRowFor(String modeTag) {
        return games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).lockApplies();
    }

    /** The block this room's shell is written in, as a namespaced id. */
    public static String lockBlockId(String modeTag) {
        return games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag)
            .effectiveLock().blockId();
    }

    /**
     * What the Lock row reads where it cannot draw an icon — the command menu, which is text-only.
     *
     * <p>Names the block, unlike the Copies rows: this value is a plain id in the mode tag rather
     * than a variant list living server-side, so there is a single honest answer to print. The path
     * is dropped ({@code minecraft:obsidian} → {@code obsidian}) because the namespace is noise at
     * this width, and air reads as "nothing", the word the Block Variant menu already uses for
     * it.</p>
     */
    public static String lockLabel(String modeTag) {
        String id = lockBlockId(modeTag);
        if (games.brennan.dungeontrain.portal.PortalRoomLock.AIR_BLOCK.equals(id)) {
            return MenuLang.t("plot.lock", MenuLang.t("plot.nothing"));
        }
        int colon = id.indexOf(':');
        return MenuLang.t("plot.lock", colon < 0 ? id : id.substring(colon + 1));
    }

    /**
     * Whether the Copies row shows: only when the walls are endless, since those are the only modes
     * that append tiles for the setting to describe.
     */
    public static boolean hasCopiesRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode())
                .copiesApply();
    }

    /** What the Copies row reads, e.g. {@code "Copies: Dynamic"}. */
    public static String copiesLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomCopies copies =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).copies();
        return MenuLang.t("plot.copies",
            MenuLang.named("portal.copies", copies.kind().id(), copies.displayName()));
    }

    /**
     * Whether the Floor and Roof rows show: only while the Copies row above them says Single, the
     * one value that reads a block. The two always appear together — a tile has both planes, and an
     * author who has set only one still needs to see that the other is unset.
     *
     * <p>Hidden rather than dimmed under the other two, the same way the Copies row itself is absent
     * rather than greyed out under walls that make no copies — a block for tiles that are copies of
     * the room is a control with nothing on the other end of it.</p>
     */
    public static boolean hasCopiesBlockRow(EditorPlotLabelsPacket.Entry entry) {
        return hasCopiesRow(entry) && hasCopiesBlockRowFor(entry.roomMode());
    }

    /**
     * The same question asked of a mode tag alone — what the command menu has to hand.
     *
     * <p>{@code effectiveCopies} and not the raw value, so a room still carrying Single from before
     * its walls were changed to Endless Repetition does not show a block row for a setting that mode
     * cannot use.</p>
     */
    public static boolean hasCopiesBlockRowFor(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag);
        return settings.copiesApply() && settings.effectiveCopies().repeatsOneBlock();
    }

    /**
     * True when {@code blockId} is the empty-placeholder sentinel — the author asked for air.
     *
     * <p>Id-only because that is all the row is sent: the label packet carries one block id per
     * plane for the icon, never a state. Same blocks {@code CarriageVariantBlocks.isEmptyPlaceholder}
     * covers, which is where the sentinel is defined — the mod's {@code variant_placeholder} plus
     * the three legacy command-block kinds.</p>
     */
    public static boolean isAirSentinelId(String blockId) {
        return "dungeontrain:variant_placeholder".equals(blockId)
            || "minecraft:command_block".equals(blockId)
            || "minecraft:chain_command_block".equals(blockId)
            || "minecraft:repeating_command_block".equals(blockId);
    }

    /** Where the icon sits on a Copies plane row — right of its "Floor:" / "Roof:" label. */
    private static double copiesIconCentre(double halfW) {
        return -halfW + halfW * 0.75;
    }

    /**
     * Where the Edit half of a Copies plane row starts.
     *
     * <p>{@link #BOOKS_CYCLE_SHARE}, the same split the Books row uses, so the two read as one
     * pattern: a value on the left, a way into its editor on the right.</p>
     */
    private static double copiesEditLeft(double halfW) {
        return booksEditLeft(halfW);
    }

    /** True when {@code hitX} lands on a Copies plane row's Edit button rather than its value. */
    public static boolean copiesBlockHitIsEdit(double halfW, double hitX) {
        return hitX >= copiesEditLeft(halfW);
    }

    /**
     * Where the Floor row's depth number starts: just right of the icon's slot. The number runs
     * from here to the Edit split, so the row reads {@code Floor: [icon] [3] [Edit]}. The Roof row
     * has no number and keeps its two halves.
     */
    static double copiesFloorStepperLeft(double halfW) {
        return copiesIconCentre(halfW) + COPIES_ICON_SLOT * 0.5;
    }

    /** The Floor row's cell at {@code hitX}: held value, the depth number, or Edit. */
    public static CellKind copiesFloorCell(double halfW, double hitX) {
        if (copiesBlockHitIsEdit(halfW, hitX)) return CellKind.COPIES_FLOOR_EDIT;
        double left = copiesFloorStepperLeft(halfW);
        if (hitX < left) return CellKind.COPIES_FLOOR_HELD;
        return CellKind.COPIES_FLOOR_HEIGHT_NUMBER;
    }

    /**
     * What the Blocks row reads where it cannot draw icons — the command menu, which is text-only.
     *
     * <p>Names the gesture rather than the value. The value lives server-side and may be a variant
     * of several candidates; the plot panel shows it as an icon, and a text row that tried to would
     * either be a namespaced id forty characters long or, worse, the id in the mode tag — which
     * stops being the answer the moment a variant is authored. Saying what the row does is honest
     * at every width.</p>
     */
    public static String copiesBlockLabel(games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.Plane plane) {
        return MenuLang.t("plot.plane_held",
            MenuLang.named("portal.plane", plane.id(), plane.displayName()));
    }

    /**
     * Whether the Contents row shows: on every portal room, unlike Copies.
     *
     * <p>Furnishing is not a property of the walls — a sealed room can take a contents template as
     * readily as a repeating one — so it is gated on being a portal room at all, the same condition
     * as the Walls row, and not on what the Walls row currently says.</p>
     */
    public static boolean hasRoomContentsRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry);
    }

    /** What the Contents row reads, e.g. {@code "Contents: Fit"}. */
    public static String roomContentsLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomContents contents =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).contents();
        return MenuLang.t("plot.contents",
            MenuLang.named("portal.contents", contents.id(), contents.displayName()));
    }

    /**
     * Whether the Books row shows: on every portal room, on the same reasoning as Contents.
     *
     * <p>Not gated on the room being furnished. A room can hold books without drawing a contents
     * template — its own {@code .nbt} may have shelves stamped into it — so gating on Contents would
     * hide the control on exactly the hand-authored libraries most likely to want it.</p>
     */
    public static boolean hasRoomBooksRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry);
    }

    /** What the Books row reads, e.g. {@code "Books: Random Signature"}. */
    public static String roomBooksLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomBooks books =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).books();
        return MenuLang.t("plot.books",
            MenuLang.named("portal.books", books.kind().id(), books.displayName()));
    }

    /**
     * Whether the Sky row shows: on every portal room, on the same reasoning as Contents and Books.
     *
     * <p>Not gated on the room's walls or on what is inside it. Any room can be lit as though it
     * stood outdoors — that is a statement about the place the room is pretending to be, not about
     * how it seals or what it is furnished with.</p>
     */
    public static boolean hasRoomSkyRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry);
    }

    /** What the Sky row reads, e.g. {@code "Sky: Daylight"}. */
    public static String roomSkyLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSky sky =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).sky();
        return MenuLang.t("plot.sky", MenuLang.named("portal.sky", sky.id(), sky.displayName()));
    }

    /** Whether the Fog row shows: every portal room, on the same reasoning as Sky. */
    public static boolean hasRoomFogRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry);
    }

    /**
     * What the Fog row reads, e.g. {@code "Fog: Auto (On)"} or {@code "Fog: Off"}.
     *
     * <p>Auto shows what it resolves to under the current walls, so an author sees the effect of
     * the mode they picked without stepping the button to find out.</p>
     */
    public static String roomFogLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag);
        String label = MenuLang.t("plot.fog",
            MenuLang.named("portal.fog", settings.fog().id(), settings.fog().displayName()));
        if (settings.fog() == games.brennan.dungeontrain.portal.PortalRoomFog.AUTO) {
            label += " " + MenuLang.t(settings.fogs() ? "plot.fog_resolved_on" : "plot.fog_resolved_off");
        }
        return label;
    }

    /** Whether the Gravestones row shows: an Endless Repetition room, the one kind that can have them. */
    public static boolean hasRoomGravesRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode()).gravesApply();
    }

    /** What the Gravestones row reads, e.g. {@code "Gravestones: On"}. */
    public static String roomGravesLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomGraves graves =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).graves();
        return MenuLang.t("plot.graves", MenuLang.named("portal.graves", graves.id(), graves.displayName()));
    }

    /**
     * Whether the Drift row shows: a portal room whose walls are Bedrock — the one mode a single
     * blob can describe, and so the only one the setting means anything under. Hidden elsewhere
     * rather than shown greyed, the way the Door Wall row is under a mode with no wall to carry.
     */
    public static boolean hasRoomDriftRow(EditorPlotLabelsPacket.Entry entry) {
        if (!hasModeRow(entry)) return false;
        return games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode()).driftApplies();
    }

    /** What the Drift row reads, e.g. {@code "Drift: On"}. */
    public static String roomDriftLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag);
        return MenuLang.t("plot.drift",
            MenuLang.named("portal.drift", settings.drift().id(), settings.drift().displayName()));
    }

    /**
     * Whether the Door Wall row shows on a plot panel: a portal room, in its plot, with its walls set
     * to Endless Repetition.
     *
     * <p>Delegates to the tag-shaped test the command menu uses, so the two panels cannot come to
     * disagree about when the setting is reachable.</p>
     */
    public static boolean hasDoorWallRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry) && hasDoorWallRow(entry.roomMode());
    }

    /** Whether the Ground row shows: see {@link #hasGroundRow(String)}. */
    public static boolean hasGroundRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry) && hasGroundRow(entry.roomMode());
    }

    /** Whether the Ground row shows: only under Endless Open, the one mode it means anything in. */
    public static boolean hasGroundRow(String modeTag) {
        if (modeTag == null) return false;
        return games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).groundApplies();
    }

    /** Whether the Everything Below box shows: see {@link #hasGroundBelowRow(String)}. */
    public static boolean hasGroundBelowRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry) && hasGroundBelowRow(entry.roomMode());
    }

    /** Whether the Everything Below box shows: only with a raised ground, which has rows under it. */
    public static boolean hasGroundBelowRow(String modeTag) {
        if (modeTag == null) return false;
        return games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).effectiveGround().level()
            != games.brennan.dungeontrain.portal.PortalRoomGround.Level.BOTTOM;
    }

    /** What the Ground row reads, e.g. {@code "Ground: Door (Y 4)"}. */
    public static String groundLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag);
        games.brennan.dungeontrain.portal.PortalRoomGround ground = settings.effectiveGround();
        return MenuLang.t("plot.ground",
            MenuLang.named("portal.ground", ground.level().id(), ground.level().displayName()),
            ground.row(settings.doorHeightOffset().value()));
    }

    /** What the Everything Below row reads, a bracket checkbox like the parts rows draw. */
    public static String groundBelowLabel(String modeTag) {
        boolean below = games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag)
            .effectiveGround().below();
        return (below ? "[x] " : "[ ] ") + MenuLang.t("plot.ground_below");
    }

    /**
     * Whether the Door Wall row shows: under Endless Repetition, the one mode whose appended tiles
     * carry a wall of their own for the corridor mouth's plane to be filled from, and under Void,
     * World Border and Endless Open, which may leave that plane open.
     */
    public static boolean hasDoorWallRow(String modeTag) {
        if (modeTag == null) return false;
        return games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).doorWallApplies();
    }

    /** What the Room Walls row reads, e.g. {@code "Room Walls: Kept"}. */
    public static String doorWallLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag);
        games.brennan.dungeontrain.portal.PortalRoomDoorWall wall = settings.effectiveDoorWall();
        // A Void, World Border or Endless Open room has nothing to merge with: its Merged is the filled mouth.
        if (settings.mode().opensDoorWall() && wall == games.brennan.dungeontrain.portal.PortalRoomDoorWall.SEALED) {
            return MenuLang.t("plot.room_walls", MenuLang.named("portal.door_wall", "filled", "Filled"));
        }
        return MenuLang.t("plot.room_walls",
            MenuLang.named("portal.door_wall", wall.id(), wall.displayName()));
    }

    /**
     * Whether the Door Position row shows: any portal room, in its plot — the same reach as the
     * dimension rows, since this is a property of the room's own box rather than of its walls.
     *
     * <p>Read-only: unlike every other row here, there is no control behind it. The value is
     * whatever {@code PortalRoomDoorPointer} last set from a right-click with a door in hand, on the
     * doorway's own surface — the same surface {@link EditorDoorGhosts} ghosts. This row exists
     * purely so that value is visible without counting blocks by eye.</p>
     */
    public static boolean hasDoorOffsetRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry);
    }

    /**
     * What the Door Position row reads, e.g. {@code "Door Position: Centred, at the floor"} or
     * {@code "Door Position: +2, 3 blocks up"}.
     *
     * <p>Signed for the across component: {@link games.brennan.dungeontrain.portal.PortalRoomLayout}
     * treats that offset as a direction along {@code Z}, and "off to one side" reads better as a sign
     * than as an unlabelled magnitude an author has to remember the meaning of. The height component
     * is unsigned — it only ever moves up from the room's own floor.</p>
     */
    public static String doorOffsetLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag);
        int value = settings.doorOffset().value();
        int height = settings.doorHeightOffset().value();
        String across = value == 0 ? MenuLang.t("plot.door_centred")
            : (value > 0 ? "+" + value : Integer.toString(value));
        String up = height == 0 ? MenuLang.t("plot.door_at_floor")
            : MenuLang.plural("plot.door_up", height);
        return MenuLang.t("plot.door_position", across, up);
    }

    /**
     * Whether the Entrance row shows: any portal room, directly under Door Position — whether the
     * way in also leads back out is a question every room can answer, whatever its walls do.
     */
    public static boolean hasEntranceRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry);
    }

    /** What the Entrance row reads, e.g. {@code "Entrance: One-way"}. */
    public static String entranceLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomEntrance entrance =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).entrance();
        return MenuLang.t("plot.entrance",
            MenuLang.named("portal.entrance", entrance.id(), entrance.displayName()));
    }

    /**
     * Whether the Exits row shows: only while the walls repeat, since only an endless room has
     * anywhere to put an extra way back to the train.
     *
     * <p>Both endless modes, unlike Copies — an Endless Open room is asked the question too, it just
     * answers Off by default.</p>
     */
    public static boolean hasExitsRow(EditorPlotLabelsPacket.Entry entry) {
        return hasModeRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode())
                .exitsApply();
    }

    /** What the Exits row reads, e.g. {@code "Exits: Random"}. */
    public static String exitsLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomExits exits =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).exits();
        return MenuLang.t("plot.exits",
            MenuLang.named("portal.exits", exits.kind().id(), exits.displayName()));
    }

    /**
     * Whether the spacing stepper shows: only when Exits is showing and is laying corridors.
     *
     * <p>Absent rather than dimmed at Off, on the same reasoning the Copies row is absent under a
     * mode that makes no copies — a control with nothing on the other end of it is worse than no
     * control.</p>
     */
    public static boolean hasExitEveryRow(EditorPlotLabelsPacket.Entry entry) {
        return hasExitsRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode())
                .exits().lays();
    }

    /**
     * What the spacing stepper reads.
     *
     * <p>Worded to the reading it is under, because the same number means two different things:
     * {@code On} spaces a lattice, {@code Random} sets odds. "Every 8" and "1 in 8" are the shortest
     * honest way to say which one is in force.</p>
     */
    public static String exitEveryLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomExits exits =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).exits();
        return exits.kind() == games.brennan.dungeontrain.portal.PortalRoomExits.Kind.RANDOM
            ? MenuLang.t("plot.exit_one_in", exits.every())
            : MenuLang.t("plot.exit_every", exits.every());
    }

    /**
     * Whether the moved-exit stepper shows: only under Random.
     *
     * <p>Walling off the way straight back out is only fair when there is something unpredictable to
     * go and find. Under the lattice a player could work the walk out in advance; under Off it would
     * wall the only way onward there is.</p>
     */
    public static boolean hasExitMoveRow(EditorPlotLabelsPacket.Entry entry) {
        return hasExitsRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode())
                .exits().movesApply();
    }

    /** What the moved-exit stepper reads, e.g. {@code "Moved exit: 7/10"}. */
    public static String exitMoveLabel(String modeTag) {
        return MenuLang.t("plot.moved_exit", games.brennan.dungeontrain.portal.PortalRoomSettings
            .parse(modeTag).exits().moveChance());
    }

    /**
     * What the mode row reads, e.g. {@code "Walls: Endless Open"}.
     *
     * <p>Resolved through {@code PortalRoomMode.parse}, which is total, so a tag hand-edited into
     * {@code weights.json} that nothing recognises shows the default the room will actually behave as
     * rather than the misspelling.</p>
     */
    public static String modeLabel(String modeTag) {
        games.brennan.dungeontrain.portal.PortalRoomMode mode =
            games.brennan.dungeontrain.portal.PortalRoomSettings.parse(modeTag).mode();
        return MenuLang.t("plot.walls", MenuLang.named("portal.mode", mode.id(), mode.displayName()));
    }

    /** Short prefix drawn to the left of a dimension row's number. */
    public static String dimensionLabel(RowKind kind) {
        return switch (kind) {
            case LENGTH -> MenuLang.t("common.dim_l");
            case WIDTH -> MenuLang.t("common.dim_w");
            case HEIGHT -> MenuLang.t("common.dim_h");
            default -> "";
        };
    }

    /** Where the player's crosshair is currently pointing. */
    public record Hovered(int entryIndex, CellKind cell, int row) {
        public static final Hovered NONE = new Hovered(-1, CellKind.NONE, -1);

        /** A hit whose row does not matter — every cell but a repeated one. */
        public Hovered(int entryIndex, CellKind cell) {
            this(entryIndex, cell, -1);
        }
    }

    /** Same composite as PartPositionMenuRenderer.PANEL_QUAD. */
    private static final RenderType PANEL_QUAD = RenderType.create(
        DungeonTrain.MOD_ID + ":editor_plot_label_quad",
        DefaultVertexFormat.POSITION_COLOR,
        VertexFormat.Mode.QUADS,
        256,
        false,
        true,
        RenderType.CompositeState.builder()
            .setShaderState(MenuRenderStates.SHADER_POSITION_COLOR)
            .setTransparencyState(MenuRenderStates.TRANSPARENCY_TRANSLUCENT)
            .setCullState(MenuRenderStates.CULL_DISABLED)
            .setDepthTestState(MenuRenderStates.DEPTH_LEQUAL)
            .setWriteMaskState(MenuRenderStates.WRITE_COLOR_ONLY)
            .createCompositeState(false)
    );

    /** Glyph→world scale. Vanilla nameplate is 0.025 — bumped for editor reading. */
    static final double TEXT_SCALE = 0.025;
    /** Height of one row (world units). */
    static final double ROW_H = 0.30;
    /** Min half-width so a 24-row panel still fits the "Save"/"Contents" button labels. */
    public static final double MIN_HALF_W = 0.85;
    /** Horizontal padding inside each row. */
    static final double PAD_X = 0.10;

    /**
     * Icon edge length and slot pitch on the Copies Block row, in panel-local units.
     *
     * <p>Matched to {@code StagePanelMenuRenderer}'s strip so the two read as one control at two
     * sizes rather than as two controls.</p>
     */
    public static final double COPIES_ICON_SIZE = ROW_H * 0.8;
    public static final double COPIES_ICON_SLOT = ROW_H;


    /** Backdrop fill for the whole panel. */
    private static final int BACKDROP_COLOR = 0xC8000000;
    /** Tint fill behind the hovered cell — copied from the part menu's hover yellow. */
    private static final int HOVER_COLOR = 0x60FFCC33;
    /** Subtle row separator. */
    private static final int ROW_SEP_COLOR = 0x40FFFFFF;
    /** Soft tint behind the action / contents buttons so they look pressable. */
    private static final int BUTTON_BG = 0x40FFEEBB;
    /** The selected cell of a pick-one row — the keyboard menu's amber "this is the one you're on". */
    private static final int LIT_BG = 0x80FFAA33;
    /** A toggle that is on — the keyboard menu's toggle green. */
    private static final int ON_BG = 0x8040AA40;
    /** Green border drawn around the panel when the player is inside a bundled-template plot. */
    private static final int BORDER_COLOR_BUNDLED = 0xFF55FF55;
    /** Blue border drawn around the panel when the player is inside a user-authored plot. */
    private static final int BORDER_COLOR_USER = 0xFF5599FF;
    /** Orange border drawn around the panel when the player is inside an imported plot (file came from a package extracted into the user folder and not yet edited locally). */
    private static final int BORDER_COLOR_IMPORTED = 0xFFFF9933;
    /**
     * Border thickness in world units. Sits OUTSIDE the panel's
     * {@code ±halfW / ±halfH} bounding rectangle so it never overlaps the
     * dark backdrop fill — visually a frame around the panel.
     */
    private static final double BORDER_THICKNESS = 0.04;

    private static final int NAME_COLOR = 0xFFFFFFFF;
    private static final int WEIGHT_COLOR = 0xFFFFEEBB;
    /** The note row's band: a pale wash of the weight colour. */
    private static final int NOTE_BG = 0x28FFEEBB;
    private static final int BUTTON_TEXT_COLOR = 0xFFFFFFFF;
    private static final int BUTTON_TEXT_DIM_COLOR = 0xFFAAAAAA;
    /** The Copies Block row's "nothing here yet" hint — dimmer than a value. */
    private static final int LABEL_COLOR = 0xFFAAAAAA;

    private static volatile List<EditorPlotLabelsPacket.Entry> CACHE = List.of();
    private static volatile Hovered HOVERED = Hovered.NONE;

    private EditorPlotLabelsRenderer() {}

    /**
     * Wipe the renderer cache on world quit. Without this, the static
     * {@link #CACHE} survives across worlds in the integrated server — quit
     * to title with floating editor labels onscreen, open a different world,
     * and the panels keep rendering until the server pushes a new snapshot
     * (which it won't, if the new world has no editor state). Symmetric with
     * {@link games.brennan.dungeontrain.client.EditorStatusHudOverlay#onLoggingOut}.
     */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        applySnapshot(EditorPlotLabelsPacket.empty());
    }

    /** Called from the packet handler on the client thread. */
    public static void applySnapshot(EditorPlotLabelsPacket packet) {
        if (packet.isEmpty()) {
            CACHE = List.of();
            HOVERED = Hovered.NONE;
            LOGGER.info("[DungeonTrain] EditorPlotLabels: snapshot cleared");
            return;
        }
        List<EditorPlotLabelsPacket.Entry> entries = List.copyOf(packet.entries());
        CACHE = entries;
        EditorPlotLabelsPacket.Entry first = entries.get(0);
        LOGGER.info("[DungeonTrain] EditorPlotLabels: client received {} entries (first: '{}' weight={} @ {})",
            entries.size(), first.name(), first.weight(), first.worldPos());
    }

    /** Read by the raycast / input handler. */
    public static List<EditorPlotLabelsPacket.Entry> entries() {
        return CACHE;
    }

    /** Read the latest hover (set by the raycast each frame). */
    public static Hovered hovered() {
        return HOVERED;
    }

    /** Set by the raycast each frame. */
    public static void setHovered(Hovered h) {
        HOVERED = h == null ? Hovered.NONE : h;
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        // Master "Editor Menus" toggle — hide all world-space editor panels when off.
        if (!games.brennan.dungeontrain.client.EditorStatusHudOverlay.isEditorMenusVisible()) return;
        List<EditorPlotLabelsPacket.Entry> snapshot = CACHE;
        if (snapshot.isEmpty()) return;

        // Refresh hover from the camera frame so the highlight tracks the
        // crosshair without a one-tick lag, mirroring PartPositionMenuRenderer.
        // Not inside a TV/mirror pass: Vista swaps the main camera there, so hover would be lost.
        if (!games.brennan.dungeontrain.compat.vista.VistaRenderPass.isNestedRender()) {
            games.brennan.dungeontrain.client.menu.plot.EditorPlotPanelRaycast.updateHovered();
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        Hovered hovered = HOVERED;
        for (int i = 0; i < snapshot.size(); i++) {
            // Auto hides the other plots' panels while the player is standing in one. Indices stay
            // the snapshot's own, because they are the hover contract with EditorPlotPanelRaycast —
            // which skips the same entries, so nothing hidden is hoverable either.
            if (!games.brennan.dungeontrain.client.EditorMenusModeState.isPanelVisible(snapshot, i)) continue;
            EditorPlotLabelsPacket.Entry entry = snapshot.get(i);
            BlockPos pos = entry.worldPos();
            Vec3 anchor = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            // ...and Auto also drops whatever is too far off to be what you're working on.
            if (!games.brennan.dungeontrain.client.EditorMenusModeState.withinRange(anchor, cam)) continue;
            CellKind hitCell = (hovered.entryIndex == i) ? hovered.cell : CellKind.NONE;
            int hitRow = (hovered.entryIndex == i) ? hovered.row : -1;
            // A frame panel's settings rows draw from the frame's sync snapshot; keep it fresh
            // while the player stands in the plot (throttled, and pushed after every edit anyway).
            if (entry.inPlot() && isFramePanel(entry)) {
                games.brennan.dungeontrain.client.ChunkFrameRoomsClient.requestThrottled(entry.modelName());
            }
            // Queued, not drawn here: the layer draws every menu on top of the world, nearest last.
            WorldPanelLayer.submit(anchor,
                () -> drawPanel(ps, buffer, font, cam, anchor, entry, hitCell, hitRow));
        }
    }

    /**
     * Compute the half-width of {@code entry}'s panel in world units. Same
     * formula used by the renderer and the raycast so cell rectangles agree.
     *
     * <p><b>Every row that can outgrow the panel has to be measured here.</b> The width used to come
     * from the name alone, on the assumption that {@link #MIN_HALF_W} covered every other row — true
     * while the longest was "Contents". The Walls row broke it: a variant called {@code default} is
     * six characters and "Walls: Endless Repetition" is twenty-five, so the label spilled out past
     * both edges of the backdrop. Taking the widest of the two means the panel fits whatever it
     * actually has to say, and the raycast reads the same figure so the cells stay under what is
     * drawn.</p>
     */
    public static double halfWidth(EditorPlotLabelsPacket.Entry entry, Font font) {
        return halfWidth(entry, font::width);
    }

    /**
     * {@link #halfWidth(EditorPlotLabelsPacket.Entry, Font)} against any text measurer.
     *
     * <p>Exists for the same reason {@code cellAt} has an explicit-halfWidth overload: the
     * {@link Font} is the one part of this that cannot run headless, and the width rule is worth a
     * test of its own now that more than the name feeds it.</p>
     */
    public static double halfWidth(EditorPlotLabelsPacket.Entry entry,
                                   java.util.function.ToIntFunction<String> measure) {
        // The name stays centred, so the face button's square is reserved on both sides of it.
        double w = Math.max(MIN_HALF_W * 2.0,
            measure.applyAsInt(entry.name()) * TEXT_SCALE + 2 * PAD_X + 2 * EditorPanelFacing.BUTTON_W);
        if (!entry.note().isEmpty()) {
            w = Math.max(w, measure.applyAsInt(entry.note()) * TEXT_SCALE + 2 * PAD_X);
        }
        if (hasModeRow(entry)) {
            w = Math.max(w, measure.applyAsInt(modeLabel(entry.roomMode())) * TEXT_SCALE + 2 * PAD_X);
        }
        if (hasLockRow(entry)) {
            // Label and one icon — no Edit button, so it is the Copies plane row minus a third.
            w = Math.max(w, measure.applyAsInt(MenuLang.t("plot.lock_prefix")) * TEXT_SCALE + 3 * PAD_X + COPIES_ICON_SLOT);
        }
        if (hasCopiesRow(entry)) {
            w = Math.max(w, measure.applyAsInt(copiesLabel(entry.roomMode())) * TEXT_SCALE + 2 * PAD_X);
        }
        if (hasCopiesBlockRow(entry)) {
            // Label, one icon, and an Edit button — the same three-part shape the Books row has.
            w = Math.max(w, (measure.applyAsInt(MenuLang.t("plot.block_prefix")) + measure.applyAsInt(MenuLang.t("common.edit"))) * TEXT_SCALE
                + 4 * PAD_X + COPIES_ICON_SLOT);
        }
        if (hasExitsRow(entry)) {
            w = Math.max(w, measure.applyAsInt(exitsLabel(entry.roomMode())) * TEXT_SCALE + 2 * PAD_X);
        }
        if (hasExitMoveRow(entry)) {
            // The longest of the portal-room labels after Walls — the arrows either side leave it
            // only the middle third, so the panel has to be sized for it or it clips.
            w = Math.max(w, measure.applyAsInt(exitMoveLabel(entry.roomMode())) * 3 * TEXT_SCALE
                + 2 * PAD_X);
        }
        if (isFramePanel(entry) && entry.inPlot()) {
            w = Math.max(w, frameWidth(entry, measure));
        }
        return w / 2.0;
    }

    /**
     * The full width a frame panel's own rows need: the widest of its three-cell row, its half-cell
     * rows and its room toggles, each cell with padding on both sides.
     */
    private static double frameWidth(EditorPlotLabelsPacket.Entry entry,
                                     java.util.function.ToIntFunction<String> measure) {
        int third = 0;
        for (String label : FRAME_DIM_LABELS) third = Math.max(third, measure.applyAsInt(label));
        double w = FRAME_DIM_LABELS.length * (third * TEXT_SCALE + 2 * PAD_X);
        int half = Math.max(measure.applyAsInt("Max Lv all"), measure.applyAsInt("Phases…"));
        half = Math.max(half, measure.applyAsInt(frameStageLabel(
            statusIsFor(entry) ? games.brennan.dungeontrain.client.EditorStatusHudOverlay.stageId() : "")));
        w = Math.max(w, 2 * (half * TEXT_SCALE + 2 * PAD_X));
        var snap = frameSnapshot(entry);
        if (snap.isPresent()) {
            for (String room : snap.get().rooms()) {
                w = Math.max(w, measure.applyAsInt(frameRoomLabel(room, false)) * TEXT_SCALE + 2 * PAD_X);
            }
        }
        return w;
    }

    /**
     * Number of rows visible for {@code entry}. Always ≥ 1 (name).
     *
     * <p>The weight DISPLAY row stays visible whenever the entry has a weight
     * pool, so a player flying along the row can still see each plot's pick
     * weight at a glance. The interactive arrows + the action / contents
     * rows only render when {@code entry.inPlot()} is true — the player has
     * to step into a cage to edit it.</p>
     */
    public static int rowCount(EditorPlotLabelsPacket.Entry entry) {
        return rows(entry).length;
    }

    /** "Enter" row — visible only when the player is already inside this plot. */
    public static boolean hasEnterRow(EditorPlotLabelsPacket.Entry entry) {
        // Not a frame: its Enter would go through the action packet, which frames have no handler for.
        return entry.inPlot() && !entry.category().isEmpty() && !isFramePanel(entry);
    }

    public static double halfHeight(EditorPlotLabelsPacket.Entry entry) {
        return rowCount(entry) * ROW_H / 2.0;
    }

    /**
     * True when the entry should show the Save/Reset/Clear action row —
     * requires both an actionable category AND the player being inside this
     * specific plot.
     */
    public static boolean hasActionRow(EditorPlotLabelsPacket.Entry entry) {
        if (!entry.inPlot()) return false;
        return PlotCategory.fromId(entry.category())
            .filter(PlotCategory::hasActionRow)
            .isPresent();
    }

    /**
     * Contents button — opens the per-template allow-list. Gated on the player being inside the
     * plot, and on there being a pool for the toggles to steer.
     *
     * <p>Carriages always have one. A portal room only has one <b>while its Contents setting is
     * on</b>: with it Off the room draws nothing, so an allow-list would be a screen full of
     * toggles that change nothing. The setting rides in the room's own mode tag, already on the
     * entry, so the button appears and disappears as the Contents row above it is cycled.</p>
     */
    public static boolean hasContentsButton(EditorPlotLabelsPacket.Entry entry) {
        if (!entry.inPlot()) return false;
        if (entry.plotCategory() == PlotCategory.CARRIAGES) return true;
        return hasRoomContentsRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode())
                .contents().furnishes();
    }

    /** True when the weight arrows (interactive [-] / [+]) should render and accept clicks. */
    public static boolean hasWeightArrows(EditorPlotLabelsPacket.Entry entry) {
        return entry.inPlot() && entry.weight() != EditorPlotLabelsPacket.NO_WEIGHT;
    }

    /**
     * Build a cylindrical-billboard basis facing {@code cam} from {@code anchor}.
     * Returns {@code [right, up, normal]}. The editor menus no longer use it —
     * they hold a fixed facing ({@link EditorPanelFacing}); only the door-ghost
     * labels still billboard.
     */
    public static Vec3[] basis(Vec3 anchor, Vec3 cam) {
        Vec3 toCam = cam.subtract(anchor);
        Vec3 horiz = new Vec3(toCam.x, 0, toCam.z);
        Vec3 normal = horiz.lengthSqr() < 1.0e-6 ? new Vec3(0, 0, 1) : horiz.normalize();
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 right = up.cross(normal).normalize();
        return new Vec3[]{right, up, normal};
    }

    /**
     * Map a panel-local hit at {@code (hitX, hitY)} to a {@link CellKind}.
     * Returns {@link CellKind#NONE} if the hit lies outside any clickable cell.
     */
    public static CellKind cellAt(EditorPlotLabelsPacket.Entry entry, Font font,
                                  double hitX, double hitY) {
        return cellAt(entry, halfWidth(entry, font), hitX, hitY);
    }

    /**
     * {@link #cellAt(EditorPlotLabelsPacket.Entry, Font, double, double)} with the panel's
     * half-width supplied directly.
     *
     * <p>Split out because the half-width is the one part of the hit math that needs a
     * {@link Font} — everything below it is pure arithmetic over the row list, which is exactly
     * the part worth testing.</p>
     */
    /** The row index (0 = name) under panel-local {@code hitY}, or -1 off the panel. */
    public static int rowIndexAt(EditorPlotLabelsPacket.Entry entry, double hitY) {
        double halfH = halfHeight(entry);
        if (hitY < -halfH || hitY > halfH) return -1;
        int row = (int) Math.floor((halfH - hitY) / ROW_H);
        return row < 0 || row >= rowCount(entry) ? -1 : row;
    }

    public static CellKind cellAt(EditorPlotLabelsPacket.Entry entry, double halfW,
                                  double hitX, double hitY) {
        double halfH = halfHeight(entry);
        if (hitX < -halfW || hitX > halfW || hitY < -halfH || hitY > halfH) return CellKind.NONE;

        RowKind[] rows = rows(entry);
        // Row 0 is the topmost (name); subsequent rows go down.
        // y range for row N: [halfH - (N+1)*ROW_H, halfH - N*ROW_H].
        int rowFromTop = (int) Math.floor((halfH - hitY) / ROW_H);
        if (rowFromTop < 0 || rowFromTop >= rows.length) return CellKind.NONE;
        if (rowFromTop == 0 && hitX >= halfW - EditorPanelFacing.BUTTON_W) return CellKind.FACE;

        return switch (rows[rowFromTop]) {
            // Name — clickable teleport target, except on parts plots, which have an empty
            // category and stay non-interactive to match their lack of action buttons.
            case NAME -> entry.category().isEmpty() ? CellKind.NONE : CellKind.NAME;
            case NOTE -> CellKind.NONE;
            // Weight is always visible (display only) but its arrows are clickable only from
            // inside the plot.
            case WEIGHT -> hasWeightArrows(entry) ? CellKind.WEIGHT_NUMBER : CellKind.NONE;
            // The number between the arrows types that row's axis on its own — the panel has no
            // keyboard entry of its own, and stepping from 13 to 48 is thirty-five taps.
            case LENGTH -> CellKind.LENGTH_NUMBER;
            case WIDTH -> CellKind.WIDTH_NUMBER;
            case HEIGHT -> CellKind.HEIGHT_NUMBER;
            // One button rather than a stepper: there are three modes, and naming the one you want
            // costs no more clicks than aiming at an arrow for it.
            case MODE -> CellKind.MODE_CYCLE;
            // One cell, no Edit half: the value is a block id, and turning it into a variant would
            // mean a shell of mixed blocks, which is not what a seal is for.
            case LOCK -> CellKind.LOCK_HELD;
            case COPIES -> CellKind.COPIES_CYCLE;
            case COPIES_FLOOR -> copiesFloorCell(halfW, hitX);
            case COPIES_ROOF -> copiesBlockHitIsEdit(halfW, hitX)
                ? CellKind.COPIES_ROOF_EDIT : CellKind.COPIES_ROOF_HELD;
            case GROUND -> CellKind.GROUND_CYCLE;
            case GROUND_BELOW -> CellKind.GROUND_BELOW_TOGGLE;
            case DOOR_WALL -> CellKind.DOOR_WALL_CYCLE;
            // Read-only — there is nothing to click. The door offset is detected from a placed door,
            // not dialled in here; see PortalRoomDoorDetection.
            case DOOR_OFFSET -> CellKind.NONE;
            case DOOR_DISTANCE -> CellKind.DOOR_DISTANCE_NUMBER;
            case ENTRANCE -> CellKind.ENTRANCE_CYCLE;
            case ROOM_CONTENTS -> CellKind.ROOM_CONTENTS_CYCLE;
            case ROOM_BOOKS -> roomBooksRowCell(entry, hitX, halfW);
            case ROOM_SKY -> CellKind.ROOM_SKY_CYCLE;
            case ROOM_FOG -> CellKind.ROOM_FOG_CYCLE;
            case ROOM_DRIFT -> CellKind.ROOM_DRIFT_CYCLE;
            case ROOM_GRAVES -> CellKind.ROOM_GRAVES_CYCLE;
            case EXITS -> CellKind.EXITS_CYCLE;
            case EXIT_EVERY -> CellKind.EXIT_EVERY_NUMBER;
            case EXIT_MOVE -> CellKind.EXIT_MOVE_NUMBER;
            case ENTER -> CellKind.BUTTON_ENTER_INSIDE;
            case ACTION -> actionRowCell(hitX, halfW);
            case CONTENTS -> CellKind.BUTTON_CONTENTS;
            case FRAME_DIMENSION -> frameDimensionCell(halfW, hitX);
            case FRAME_GROUND -> copiesBlockHitIsEdit(halfW, hitX)
                ? CellKind.FRAME_GROUND_EDIT : CellKind.FRAME_GROUND_HELD;
            case FRAME_DOOR_DISTANCE -> CellKind.FRAME_DOOR_DISTANCE_NUMBER;
            case FRAME_LEVELS -> halfCell(hitX, CellKind.FRAME_MIN_LEVEL_NUMBER, CellKind.FRAME_MAX_LEVEL_NUMBER);
            case FRAME_GATE -> halfCell(hitX, CellKind.FRAME_PHASES, CellKind.FRAME_STAGE);
            case FRAME_ROOMS_ALL -> halfCell(hitX, CellKind.FRAME_ROOMS_ALL, CellKind.FRAME_ROOMS_NONE);
            case FRAME_ROOM -> CellKind.FRAME_ROOM_TOGGLE;
            case FRAME_LOADING -> CellKind.NONE;
            case FRAME_SAVE -> CellKind.FRAME_SAVE;
        };
    }

    /**
     * The Books row is one button while the room stocks nothing, and two once it does — the value on
     * the left, an Edit button on the right for the weights and the author band.
     *
     * <p>Inline rather than a row of its own: the dials belong to the value beside them, and a room
     * that stocks nothing should not grow a row for settings that mean nothing.</p>
     */
    private static CellKind roomBooksRowCell(EditorPlotLabelsPacket.Entry entry, double hitX, double halfW) {
        if (!hasBookEditButton(entry)) return CellKind.ROOM_BOOKS_CYCLE;
        return hitX < booksEditLeft(halfW) ? CellKind.ROOM_BOOKS_CYCLE : CellKind.ROOM_BOOKS_EDIT;
    }

    /** Where the Edit half of the Books row starts. */
    private static double booksEditLeft(double halfW) {
        return -halfW + BOOKS_CYCLE_SHARE * (halfW * 2.0);
    }

    /** True when the Books row carries its Edit button — only a room that stocks an author has dials. */
    public static boolean hasBookEditButton(EditorPlotLabelsPacket.Entry entry) {
        return hasRoomBooksRow(entry)
            && games.brennan.dungeontrain.portal.PortalRoomSettings.parse(entry.roomMode())
                .books().weightsApply();
    }

    private static CellKind actionRowCell(double hitX, double halfW) {
        double w = halfW * 2.0;
        // Save 70%, Reset 15%, Clear 15% — left-to-right.
        double saveR = -halfW + 0.70 * w;
        double resetR = -halfW + 0.85 * w;
        if (hitX < saveR) return CellKind.ACTION_SAVE;
        if (hitX < resetR) return CellKind.ACTION_RESET;
        return CellKind.ACTION_CLEAR;
    }

    // ---------- rendering ----------

    private static void drawPanel(
        PoseStack ps, MultiBufferSource buffer, Font font,
        Vec3 cam, Vec3 anchor,
        EditorPlotLabelsPacket.Entry entry, CellKind hovered, int hoveredRow
    ) {
        Vec3[] b = EditorPanelFacing.basis(entry.worldPos(), anchor, cam);
        Vec3 right = b[0], up = b[1], normal = b[2];

        ps.pushPose();
        ps.translate(anchor.x - cam.x, anchor.y - cam.y, anchor.z - cam.z);
        Matrix3f basis = new Matrix3f(
            (float) right.x, (float) right.y, (float) right.z,
            (float) up.x, (float) up.y, (float) up.z,
            (float) normal.x, (float) normal.y, (float) normal.z
        );
        ps.mulPose(new Quaternionf().setFromNormalized(basis));

        // Same world-space scale used by every other in-world menu — applied
        // here so the panel shrinks/grows uniformly with the X menu, parts
        // panel, and block-variant menu. Matched on the input side by
        // {@link games.brennan.dungeontrain.client.menu.plot.EditorPlotPanelRaycast}.
        float worldScale = (float) ClientDisplayConfig.getWorldspaceScale();
        if (worldScale != 1.0f) {
            ps.scale(worldScale, worldScale, worldScale);
        }

        double halfW = halfWidth(entry, font);
        double halfH = halfHeight(entry);

        // Whole-panel backdrop.
        drawQuad(ps, buffer, -halfW, -halfH, halfW, halfH, BACKDROP_COLOR);

        // Green border when the player is inside this plot — sits OUTSIDE
        // the backdrop's ±halfW/±halfH rectangle as a frame, so it never
        // overlaps the dark panel fill. Top and bottom span the full
        // border-extended width; left and right fill only the gap between
        // them so the four quads don't double up at the corners.
        if (entry.inPlot()) {
            double t = BORDER_THICKNESS;
            // Provenance priority: imported (orange) > user-saved (blue) > bundled (green).
            // Imported wins because the file is still on the "as you received it"
            // mtime — once the player edits, isImported flips false and the
            // panel naturally falls through to the blue user tint.
            int borderColor;
            if (entry.isImported()) {
                borderColor = BORDER_COLOR_IMPORTED;
            } else if (entry.isUser()) {
                borderColor = BORDER_COLOR_USER;
            } else {
                borderColor = BORDER_COLOR_BUNDLED;
            }
            // top (full width incl. corners)
            drawQuad(ps, buffer, -halfW - t, halfH, halfW + t, halfH + t, borderColor);
            // bottom (full width incl. corners)
            drawQuad(ps, buffer, -halfW - t, -halfH - t, halfW + t, -halfH, borderColor);
            // left (between top + bottom)
            drawQuad(ps, buffer, -halfW - t, -halfH, -halfW, halfH, borderColor);
            // right (between top + bottom)
            drawQuad(ps, buffer, halfW, -halfH, halfW + t, halfH, borderColor);
        }

        // One pass over the shared row list, so what is drawn and what cellAt hit-tests cannot
        // disagree about which row is where.
        double topY = halfH;
        RowKind[] rowKinds = rows(entry);
        for (int rowIdx = 0; rowIdx < rowKinds.length; rowIdx++) {
            RowKind rowKind = rowKinds[rowIdx];
            double rTop = topY - rowIdx * ROW_H;
            double rBot = rTop - ROW_H;
            double rCY = (rTop + rBot) / 2.0;

            switch (rowKind) {
                case NAME -> {
                    // Hover-highlight when the player is aiming at it and the row is
                    // teleport-clickable (i.e. the entry has a category).
                    double faceLeft = halfW - EditorPanelFacing.BUTTON_W;
                    if (hovered == CellKind.NAME) {
                        drawQuad(ps, buffer, -halfW + 0.005, rBot + 0.005,
                            faceLeft - 0.005, rTop - 0.005, HOVER_COLOR);
                    }
                    drawCenteredText(ps, buffer, font, entry.name(), 0, rCY, NAME_COLOR);
                    drawQuad(ps, buffer, faceLeft, rBot, halfW, rTop, EditorPanelFacing.BUTTON_BG);
                    if (hovered == CellKind.FACE) {
                        drawQuad(ps, buffer, faceLeft + 0.005, rBot + 0.005,
                            halfW - 0.005, rTop - 0.005, HOVER_COLOR);
                    }
                    drawCenteredText(ps, buffer, font, EditorPanelFacing.BUTTON_GLYPH,
                        faceLeft + EditorPanelFacing.BUTTON_W / 2.0, rCY, EditorPanelFacing.BUTTON_COLOR);
                }
                // Note — a read-only line under the name, e.g. which pool slot a contents group shares.
                case NOTE -> {
                    drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                    drawQuad(ps, buffer, -halfW + 0.005, rBot + 0.005, halfW - 0.005, rTop - 0.005, NOTE_BG);
                    drawCenteredText(ps, buffer, font, entry.note(), 0, rCY, WEIGHT_COLOR);
                }
                // Weight — display always when there's a weight pool; arrows only when inside
                // the plot (the player has to step into the cage to edit).
                case WEIGHT -> {
                    drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                    if (hasWeightArrows(entry)) {
                        drawNumberCell(ps, buffer, halfW, rTop, rBot, hovered == CellKind.WEIGHT_NUMBER);
                    }
                    drawCenteredText(ps, buffer, font, "×" + entry.weight(), 0, rCY, WEIGHT_COLOR);
                }
                // Room size — portal rooms only. One number cell, like weight.
                case LENGTH, WIDTH, HEIGHT -> {
                    CellKind cell = switch (rowKind) {
                        case LENGTH -> CellKind.LENGTH_NUMBER;
                        case WIDTH -> CellKind.WIDTH_NUMBER;
                        default -> CellKind.HEIGHT_NUMBER;
                    };
                    drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                    drawNumberCell(ps, buffer, halfW, rTop, rBot, hovered == cell);
                    drawCenteredText(ps, buffer, font,
                        dimensionLabel(rowKind) + " " + dimensionValue(entry, rowKind),
                        0, rCY, WEIGHT_COLOR);
                }
                // Mode — full-width button showing what this room does at its walls; clicking steps
                // to the next one. Sits under the dimension rows because it is the same kind of
                // fact: a property of the room's box rather than of the template inside it.
                case MODE -> {
                    drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                    int bg = hovered == CellKind.MODE_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, modeLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Lock — the block this room's shell is written in, present only while it seals.
                // Clicking takes what the author is holding; an empty hand means no shell at all.
                case LOCK -> {
                    int bg = hovered == CellKind.LOCK_HELD ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawLeftText(ps, buffer, font, MenuLang.t("plot.lock_prefix"), -halfW + PAD_X, rCY, WEIGHT_COLOR);
                    String lockBlock = lockBlockId(entry.roomMode());
                    if (games.brennan.dungeontrain.portal.PortalRoomLock.AIR_BLOCK.equals(lockBlock)) {
                        // No shell at all. Drawing air would be an empty slot the author could not
                        // tell from an unset one, so it says so in the word the Copies rows use.
                        drawLeftText(ps, buffer, font, MenuLang.t("plot.nothing"), copiesIconCentre(halfW) - PAD_X,
                            rCY, WEIGHT_COLOR);
                    } else {
                        MenuBlockIcons.drawBlockIcon(ps, buffer, lockBlock, copiesIconCentre(halfW),
                            rCY, COPIES_ICON_SIZE);
                    }
                }
                // Copies — the sub-mode under Walls, present only while the walls repeat the room.
                case COPIES -> {
                    int bg = hovered == CellKind.COPIES_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, copiesLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Floor and Roof — the two variants Single repeats, as icons. Clicking a row takes
                // what the author is holding (a block, or a variant copied from a cell); its Edit
                // half opens the Block Variant menu on that plane alone.
                case COPIES_FLOOR -> {
                    drawCopiesPlaneRow(ps, buffer, font, halfW, rBot, rTop, rCY,
                        hovered, MenuLang.t("plot.floor_prefix"), entry.copiesFloorBlock(),
                        CellKind.COPIES_FLOOR_HELD, CellKind.COPIES_FLOOR_EDIT);
                    drawCopiesFloorHeight(ps, buffer, font, halfW, rBot, rTop, rCY, hovered,
                        entry.copiesFloorHeight());
                }
                case COPIES_ROOF -> drawCopiesPlaneRow(ps, buffer, font, halfW, rBot, rTop, rCY,
                    hovered, MenuLang.t("plot.roof_prefix"), entry.copiesRoofBlock(),
                    CellKind.COPIES_ROOF_HELD, CellKind.COPIES_ROOF_EDIT);
                // Contents — whether this room is furnished from the contents pool, and how a
                // furnishing smaller than the room is fitted into it. Off by default.
                case ROOM_CONTENTS -> {
                    int bg = hovered == CellKind.ROOM_CONTENTS_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, roomContentsLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Books — whether this room stocks its shelves from one author. Off by default, and
                // once it is not, the row carries an Edit button for the weights and the author band.
                case ROOM_BOOKS -> {
                    if (hasBookEditButton(entry)) {
                        double split = booksEditLeft(halfW);
                        int valueBg = hovered == CellKind.ROOM_BOOKS_CYCLE ? HOVER_COLOR : BUTTON_BG;
                        int editBg = hovered == CellKind.ROOM_BOOKS_EDIT ? HOVER_COLOR : BUTTON_BG;
                        drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, split - 0.005, rTop - 0.005, valueBg);
                        drawQuad(ps, buffer, split + 0.005, rBot + 0.005, halfW - 0.01, rTop - 0.005, editBg);
                        drawCenteredText(ps, buffer, font, roomBooksLabel(entry.roomMode()),
                            (-halfW + split) / 2.0, rCY, WEIGHT_COLOR);
                        drawCenteredText(ps, buffer, font, MenuLang.t("common.edit"),
                            (split + halfW) / 2.0, rCY, BUTTON_TEXT_COLOR);
                    } else {
                        int bg = hovered == CellKind.ROOM_BOOKS_CYCLE ? HOVER_COLOR : BUTTON_BG;
                        drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                        drawCenteredText(ps, buffer, font, roomBooksLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                    }
                }
                // Ground — which row an Endless Open copy repeats as its floor. Same one-cell cycle
                // as Sky; the checkbox under it is one cell too.
                case GROUND -> {
                    int bg = hovered == CellKind.GROUND_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, groundLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                case GROUND_BELOW -> {
                    int bg = hovered == CellKind.GROUND_BELOW_TOGGLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, groundBelowLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Door Wall — whether the copies standing against the portal carriages carry their
                // own end wall through the corridor mouth's plane. Sealed by default, which is what
                // every room did before the setting existed.
                case DOOR_WALL -> {
                    int bg = hovered == CellKind.DOOR_WALL_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, doorWallLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Door Position — read-only. Detected from a door the author placed one column
                // outside the room box, on the doorway's own surface (PortalRoomDoorDetection), not
                // set here — so there is nothing to draw but the text.
                case DOOR_OFFSET ->
                    drawCenteredText(ps, buffer, font, doorOffsetLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                // Entrance — whether the way in also leads back out. Same one-cell cycle as Sky.
                case ENTRANCE -> {
                    int bg = hovered == CellKind.ENTRANCE_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, entranceLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Sky — whether this room is lit as though it stood outdoors, and under which sky.
                // Off by default, which is every room lit only by whatever its own build gives it.
                case ROOM_SKY -> {
                    int bg = hovered == CellKind.ROOM_SKY_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, roomSkyLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Fog — Auto (what the walls say), On or Off. Same one-cell cycle as Sky above it.
                case ROOM_FOG -> {
                    int bg = hovered == CellKind.ROOM_FOG_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, roomFogLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Gravestones — whether the room's signs name recently dead players. Same one-cell cycle.
                case ROOM_GRAVES -> {
                    int bg = hovered == CellKind.ROOM_GRAVES_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, roomGravesLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Drift — whether this locked room is shared through the relay. Same one-cell cycle.
                case ROOM_DRIFT -> {
                    int bg = hovered == CellKind.ROOM_DRIFT_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, roomDriftLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // Exits — how many extra ways back to the train this room scatters through its
                // copies. Only an endless room has anywhere to put one.
                case EXITS -> {
                    int bg = hovered == CellKind.EXITS_CYCLE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, exitsLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                // How far apart those go. One number cell, like the dimension rows.
                case EXIT_EVERY -> {
                    drawNumberCell(ps, buffer, halfW, rTop, rBot, hovered == CellKind.EXIT_EVERY_NUMBER);
                    drawCenteredText(ps, buffer, font, exitEveryLabel(entry.roomMode()),
                        0, rCY, WEIGHT_COLOR);
                }
                // How often this room walls off the base pair's exit, so the only ways onward are
                // the copies. Random only — the lattice is predictable enough to walk.
                case EXIT_MOVE -> {
                    drawNumberCell(ps, buffer, halfW, rTop, rBot, hovered == CellKind.EXIT_MOVE_NUMBER);
                    drawCenteredText(ps, buffer, font, exitMoveLabel(entry.roomMode()),
                        0, rCY, WEIGHT_COLOR);
                }
                // Enter — full-width button, visible only when the player is already inside the
                // plot. Clicking dispatches EditorPlotActionPacket(ENTER_INSIDE) so the player
                // teleports to the plot floor (the default teleport lands on top).
                case ENTER -> {
                    drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                    int bg = hovered == CellKind.BUTTON_ENTER_INSIDE ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, MenuLang.t("editor.enter"), 0, rCY, BUTTON_TEXT_COLOR);
                }
                case ACTION -> drawActionRow(ps, buffer, font, halfW, rTop, rBot, rCY, hovered);
                case CONTENTS -> {
                    int bg = hovered == CellKind.BUTTON_CONTENTS ? HOVER_COLOR : BUTTON_BG;
                    drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                    drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005, bg);
                    drawCenteredText(ps, buffer, font, MenuLang.t("editor.contents"), 0, rCY, BUTTON_TEXT_COLOR);
                }
                // How far out along the plain the corridors stand. One number cell.
                case DOOR_DISTANCE -> {
                    drawNumberCell(ps, buffer, halfW, rTop, rBot, hovered == CellKind.DOOR_DISTANCE_NUMBER);
                    drawCenteredText(ps, buffer, font, doorDistanceLabel(entry.roomMode()), 0, rCY, WEIGHT_COLOR);
                }
                case FRAME_DIMENSION, FRAME_GROUND, FRAME_DOOR_DISTANCE, FRAME_LEVELS, FRAME_GATE,
                     FRAME_ROOMS_ALL, FRAME_ROOM, FRAME_LOADING, FRAME_SAVE ->
                    drawFrameRow(ps, buffer, font, entry, rowKind, rowIdx, halfW, rTop, rBot, rCY,
                        hovered, hoveredRow);
            }
        }

        ps.popPose();
    }

    /** One row of a chunk frame panel. */
    private static void drawFrameRow(
        PoseStack ps, MultiBufferSource buffer, Font font, EditorPlotLabelsPacket.Entry entry,
        RowKind rowKind, int rowIdx, double halfW, double rTop, double rBot, double rCY,
        CellKind hovered, int hoveredRow
    ) {
        var snap = frameSnapshot(entry);
        boolean status = statusIsFor(entry);
        switch (rowKind) {
            case FRAME_DIMENSION -> {
                drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                String current = snap.map(games.brennan.dungeontrain.net.ChunkFrameRoomsSyncPacket::dimension).orElse("");
                double w = halfW * 2.0;
                int n = FRAME_DIM_CELLS.length;
                for (int c = 0; c < n; c++) {
                    double l = -halfW + c * w / n;
                    double r = -halfW + (c + 1) * w / n;
                    boolean lit = FRAME_DIM_TOKENS[c].equals(current);
                    drawFrameCell(ps, buffer, font, l, r, rTop, rBot, rCY, FRAME_DIM_LABELS[c],
                        hovered == FRAME_DIM_CELLS[c], lit ? LIT_BG : BUTTON_BG);
                }
            }
            // The block the plain is laid in: the held half sets it from the hand, Edit opens the
            // Block Variant menu — the same row an Endless Open room's Floor is.
            case FRAME_GROUND -> drawCopiesPlaneRow(ps, buffer, font, halfW, rBot, rTop, rCY, hovered,
                "Ground:", snap.map(games.brennan.dungeontrain.net.ChunkFrameRoomsSyncPacket::groundBlock).orElse(""),
                CellKind.FRAME_GROUND_HELD, CellKind.FRAME_GROUND_EDIT);
            case FRAME_DOOR_DISTANCE -> {
                drawNumberCell(ps, buffer, halfW, rTop, rBot, hovered == CellKind.FRAME_DOOR_DISTANCE_NUMBER);
                drawCenteredText(ps, buffer, font, frameDoorDistanceLabel(snap.map(
                    games.brennan.dungeontrain.net.ChunkFrameRoomsSyncPacket::doorDistance).orElse(0)),
                    0, rCY, WEIGHT_COLOR);
            }
            case FRAME_LEVELS -> {
                drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                int min = games.brennan.dungeontrain.client.EditorStatusHudOverlay.minLevel();
                int max = games.brennan.dungeontrain.client.EditorStatusHudOverlay.maxLevel();
                String minText = "Min Lv " + (status ? Integer.toString(min) : "…");
                String maxText = "Max Lv " + (status ? (max < 0 ? "all" : Integer.toString(max)) : "…");
                drawFrameCell(ps, buffer, font, -halfW, 0, rTop, rBot, rCY, minText,
                    hovered == CellKind.FRAME_MIN_LEVEL_NUMBER, BUTTON_BG);
                drawFrameCell(ps, buffer, font, 0, halfW, rTop, rBot, rCY, maxText,
                    hovered == CellKind.FRAME_MAX_LEVEL_NUMBER, BUTTON_BG);
            }
            case FRAME_GATE -> {
                String stage = status ? games.brennan.dungeontrain.client.EditorStatusHudOverlay.stageId() : "";
                drawFrameCell(ps, buffer, font, -halfW, 0, rTop, rBot, rCY, "Phases…",
                    hovered == CellKind.FRAME_PHASES, BUTTON_BG);
                drawFrameCell(ps, buffer, font, 0, halfW, rTop, rBot, rCY, frameStageLabel(stage),
                    hovered == CellKind.FRAME_STAGE, stage.isEmpty() ? BUTTON_BG : LIT_BG);
            }
            case FRAME_ROOMS_ALL -> {
                drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                boolean all = snap.map(games.brennan.dungeontrain.net.ChunkFrameRoomsSyncPacket::all).orElse(false);
                boolean none = snap.map(s -> s.selected().isEmpty()).orElse(false);
                drawFrameCell(ps, buffer, font, -halfW, 0, rTop, rBot, rCY, "All",
                    hovered == CellKind.FRAME_ROOMS_ALL, all ? LIT_BG : BUTTON_BG);
                drawFrameCell(ps, buffer, font, 0, halfW, rTop, rBot, rCY, "None",
                    hovered == CellKind.FRAME_ROOMS_NONE, none ? LIT_BG : BUTTON_BG);
            }
            case FRAME_ROOM -> {
                String room = frameRoomAt(entry, rowIdx);
                if (room == null) return;
                boolean on = snap.map(s -> s.selected().contains(room)).orElse(false);
                drawFrameCell(ps, buffer, font, -halfW, halfW, rTop, rBot, rCY, frameRoomLabel(room, on),
                    hovered == CellKind.FRAME_ROOM_TOGGLE && hoveredRow == rowIdx, on ? ON_BG : BUTTON_BG);
            }
            case FRAME_LOADING -> drawCenteredText(ps, buffer, font, "Loading…", 0, rCY, LABEL_COLOR);
            case FRAME_SAVE -> {
                drawQuad(ps, buffer, -halfW, rTop - 0.005, halfW, rTop + 0.005, ROW_SEP_COLOR);
                drawFrameCell(ps, buffer, font, -halfW, halfW, rTop, rBot, rCY, MenuLang.t("common.save"),
                    hovered == CellKind.FRAME_SAVE, BUTTON_BG);
            }
            default -> {}
        }
    }

    /** One button spanning {@code [left, right]} of a row: its fill (hover wins over {@code bg}) and its label. */
    private static void drawFrameCell(
        PoseStack ps, MultiBufferSource buffer, Font font,
        double left, double right, double rTop, double rBot, double rCY,
        String label, boolean hovered, int bg
    ) {
        drawQuad(ps, buffer, left + 0.01, rBot + 0.005, right - 0.01, rTop - 0.005, hovered ? HOVER_COLOR : bg);
        drawCenteredText(ps, buffer, font, label, (left + right) / 2.0, rCY, BUTTON_TEXT_COLOR);
    }

    /**
     * The button behind a number row — the weight row and every dimension / exit row. The whole
     * row is the one cell, so it lights whole on hover; the caller draws the label over it.
     */
    private static void drawNumberCell(
        PoseStack ps, MultiBufferSource buffer, double halfW,
        double rTop, double rBot, boolean hovered
    ) {
        drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, halfW - 0.01, rTop - 0.005,
            hovered ? HOVER_COLOR : BUTTON_BG);
    }

    /** The {@code [Save 70%][R 15%][C 15%]} row. */
    private static void drawActionRow(
        PoseStack ps, MultiBufferSource buffer, Font font, double halfW,
        double aTop, double aBot, double aCY, CellKind hovered
    ) {
        {
            double w = halfW * 2.0;
            double saveR = -halfW + 0.70 * w;
            double resetR = -halfW + 0.85 * w;
            double saveCX = (-halfW + saveR) / 2.0;
            double resetCX = (saveR + resetR) / 2.0;
            double clearCX = (resetR + halfW) / 2.0;

            // Row separator (top edge).
            drawQuad(ps, buffer, -halfW, aTop - 0.005, halfW, aTop + 0.005, ROW_SEP_COLOR);

            // Faint button backgrounds so they look pressable, brighten on hover.
            int saveBg = hovered == CellKind.ACTION_SAVE ? HOVER_COLOR : BUTTON_BG;
            int resetBg = hovered == CellKind.ACTION_RESET ? HOVER_COLOR : BUTTON_BG;
            int clearBg = hovered == CellKind.ACTION_CLEAR ? HOVER_COLOR : BUTTON_BG;
            drawQuad(ps, buffer, -halfW + 0.01, aBot + 0.005, saveR - 0.005, aTop - 0.005, saveBg);
            drawQuad(ps, buffer, saveR + 0.005, aBot + 0.005, resetR - 0.005, aTop - 0.005, resetBg);
            drawQuad(ps, buffer, resetR + 0.005, aBot + 0.005, halfW - 0.01, aTop - 0.005, clearBg);

            drawCenteredText(ps, buffer, font, MenuLang.t("common.save"), saveCX, aCY, BUTTON_TEXT_COLOR);
            drawCenteredText(ps, buffer, font, MenuLang.t("plot.reset_short"), resetCX, aCY, BUTTON_TEXT_COLOR);
            drawCenteredText(ps, buffer, font, MenuLang.t("plot.clear_short"), clearCX, aCY, BUTTON_TEXT_COLOR);
        }
    }

    /**
     * One Copies plane row: its label and icon on the left, an Edit button on the right.
     *
     * <p>Floor and Roof are the same row bar their label, their icon and which two cells they
     * report — written once so the two cannot drift apart in geometry, which is what the hit-test
     * assumes when it splits both of them at {@link #copiesEditLeft}.</p>
     */
    /**
     * The Floor row's depth number, drawn over the value half's right end — the one cell
     * {@link #copiesFloorCell} answers for there. Its own quad separates it from the held-value
     * cell to its left, so a click on the number is visibly not a click on the icon.
     */
    private static void drawCopiesFloorHeight(
        PoseStack ps, MultiBufferSource buffer, Font font,
        double halfW, double rBot, double rTop, double rCY,
        CellKind hovered, int height
    ) {
        double left = copiesFloorStepperLeft(halfW);
        double right = copiesEditLeft(halfW) - 0.005;
        drawQuad(ps, buffer, left, rBot + 0.005, right, rTop - 0.005,
            hovered == CellKind.COPIES_FLOOR_HEIGHT_NUMBER ? HOVER_COLOR : BUTTON_BG);
        drawCenteredText(ps, buffer, font, Integer.toString(height), (left + right) / 2.0, rCY, WEIGHT_COLOR);
    }

    private static void drawCopiesPlaneRow(
        PoseStack ps, MultiBufferSource buffer, Font font,
        double halfW, double rBot, double rTop, double rCY,
        CellKind hovered, String label, String block,
        CellKind heldCell, CellKind editCell
    ) {
        double split = copiesEditLeft(halfW);
        int valueBg = hovered == heldCell ? HOVER_COLOR : BUTTON_BG;
        drawQuad(ps, buffer, -halfW + 0.01, rBot + 0.005, split - 0.005, rTop - 0.005, valueBg);
        drawLeftText(ps, buffer, font, label, -halfW + PAD_X, rCY, WEIGHT_COLOR);

        if (block.isEmpty()) {
            // Nothing set yet: say what to do rather than showing an empty slot.
            drawLeftText(ps, buffer, font, MenuLang.t("plot.hold_one"), copiesIconCentre(halfW) - PAD_X,
                rCY, LABEL_COLOR);
        } else if (isAirSentinelId(block)) {
            // The plane is authored as air. Drawing the sentinel's own icon would put a command
            // block in the author's roof row, which is a block they never chose; the Block Variant
            // menu calls this entry "nothing" and so does this row.
            drawLeftText(ps, buffer, font, MenuLang.t("plot.nothing"), copiesIconCentre(halfW) - PAD_X,
                rCY, WEIGHT_COLOR);
        } else {
            MenuBlockIcons.drawBlockIcon(ps, buffer, block, copiesIconCentre(halfW),
                rCY, COPIES_ICON_SIZE);
        }

        int editBg = hovered == editCell ? HOVER_COLOR : BUTTON_BG;
        drawQuad(ps, buffer, split + 0.005, rBot + 0.005, halfW - 0.01, rTop - 0.005, editBg);
        drawCenteredText(ps, buffer, font, MenuLang.t("common.edit"), (split + halfW) / 2.0, rCY, BUTTON_TEXT_COLOR);
    }

    /** {@link #drawCenteredText} anchored at its left edge — what a row with a strip beside it needs. */
    private static void drawLeftText(
        PoseStack ps, MultiBufferSource buffer, Font font,
        String text, double worldX, double worldY, int colour
    ) {
        ps.pushPose();
        ps.translate(worldX, worldY, 0.001f);
        float scale = (float) TEXT_SCALE;
        ps.scale(scale, -scale, scale);
        float y = -font.lineHeight / 2f;
        Matrix4f mat = ps.last().pose();
        font.drawInBatch(text, 0, y, colour, false, mat, buffer,
            games.brennan.dungeontrain.client.menu.WorldPanelLayer.textMode(), 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    private static void drawCenteredText(
        PoseStack ps, MultiBufferSource buffer, Font font,
        String text, double worldX, double worldY, int colour
    ) {
        ps.pushPose();
        ps.translate(worldX, worldY, 0.001f);
        float scale = (float) TEXT_SCALE;
        ps.scale(scale, -scale, scale);
        int textWidth = font.width(text);
        float x = -textWidth / 2f;
        float y = -font.lineHeight / 2f;
        Matrix4f mat = ps.last().pose();
        font.drawInBatch(text, x, y, colour, false, mat, buffer,
            games.brennan.dungeontrain.client.menu.WorldPanelLayer.textMode(), 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    private static void drawQuad(
        PoseStack ps, MultiBufferSource buffer,
        double x1, double y1, double x2, double y2, int argb
    ) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        VertexConsumer vc = buffer.getBuffer(PANEL_QUAD);
        Matrix4f mat = ps.last().pose();
        vc.addVertex(mat, (float) x1, (float) y1, (float) 0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y1, (float) 0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y2, (float) 0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, (float) y2, (float) 0).setColor(r, g, b, a);
    }
}
