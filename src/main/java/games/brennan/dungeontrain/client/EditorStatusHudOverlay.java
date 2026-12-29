package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.live.LivePillSlot;
import games.brennan.dungeontrain.client.menu.parts.PartPositionMenu;
import games.brennan.dungeontrain.editor.EditorDirtyCheck;
import games.brennan.dungeontrain.editor.PlotCategory;
import games.brennan.dungeontrain.net.EditorStatusPacket;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Client-side HUD overlay: when the player stands inside an editor plot, show
 * a top-centre bar with the current category + model name. Updated via
 * {@link games.brennan.dungeontrain.net.EditorStatusPacket} only when the
 * (category, model) pair changes, so the pipe stays quiet.
 *
 * <p>Text-only — mirrors {@link VariantHoverHudOverlay}'s no-frills rendering.
 * Mutated on the main client thread from packet handling; no synchronisation
 * needed.</p>
 */
@EventBusSubscriber(
    modid = DungeonTrain.MOD_ID,
    value = Dist.CLIENT
)
public final class EditorStatusHudOverlay {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Sentinel mirrors {@code EditorStatusPacket.NO_WEIGHT} — duplicated here to avoid coupling the client render to a server-side packet class. */
    private static final int NO_WEIGHT = -1;

    /** Current status. Empty strings = hidden. Mutated on the main client thread. */
    private static String category = "";
    private static String model = "";
    /** Command-token id for the current model — what the menu hands to {@code /dt editor ...}. May differ from {@link #model} (HUD path string) for track-side models. */
    private static String modelId = "";
    /**
     * Bare variant-name segment of the current model (e.g. {@code track2},
     * {@code stone}, {@code default}). For carriages and contents this equals
     * {@link #modelId}; for track/pillar/tunnel models it's the trailing name
     * the menu splices into {@code /dt editor tracks weight <kind> <name> ...}.
     */
    private static String modelName = "";
    private static boolean devmode = false;
    /** Current variant weight for the active model, or {@link #NO_WEIGHT} when not applicable. */
    private static int weight = NO_WEIGHT;
    /**
     * Authored size of the portal room plot the player is in, or {@link EditorStatusPacket#NO_SIZE}
     * for every other category — a portal room is the one plot kind whose box the author chooses.
     */
    private static int roomLength = EditorStatusPacket.NO_SIZE;
    private static int roomWidth = EditorStatusPacket.NO_SIZE;
    private static int roomHeight = EditorStatusPacket.NO_SIZE;
    /** What that room does at its walls, or {@link EditorStatusPacket#NO_MODE} outside a portal plot. */
    private static String roomMode = EditorStatusPacket.NO_MODE;
    /** Active model's spawn gate: min Diff-Level (default 0), max Diff-Level ({@code -1} = no upper bound), and a {@link TrainPhase#bit()} phase mask (default {@link TrainPhase#ALL_MASK}). */
    private static int minLevel = 0;
    private static int maxLevel = -1;
    private static int phaseMask = TrainPhase.ALL_MASK;
    /** Stage id the active model is linked to ({@code ""} = Custom / unlinked). Drives the chip-vs-cells choice in the keyboard gate controls. */
    private static String stageId = "";
    /** Server-reported per-player part-position auto-open menu flag. Defaults true for fresh sessions. */
    private static boolean partMenuEnabled = true;
    /**
     * Per-template editor mirror axes for the active model (any editor
     * category). Default false out of context. The X-menu's Mirror X / Y / Z
     * toggles read these.
     */
    private static boolean mirrorX = false;
    private static boolean mirrorY = false;
    private static boolean mirrorZ = false;
    private static boolean mirrorVariants = false;
    /**
     * Which axes the active CONTENTS template may be randomly flipped along at spawn, plus the
     * portal-room scope flag, as an {@link EditorStatusPacket} bitmask. The Current tab's Flip quad
     * reads these. {@link EditorStatusPacket#NO_FLIP} out of context and for every other category —
     * which is why the quad is only rendered for contents, where the mask is meaningful.
     */
    private static int flipMask = EditorStatusPacket.NO_FLIP;
    /**
     * Content ids the active carriage variant has explicitly disallowed. Empty
     * for non-carriage statuses and for carriages with no exclusions. The
     * Contents drilldown screen reads this for per-row red/green toggle state.
     */
    private static Set<String> excludedContents = Collections.emptySet();

    /**
     * Server-pushed dirty/unpromoted list rendered by
     * {@link games.brennan.dungeontrain.client.menu.UnsavedCheckScreen}. Null
     * means "no response received yet" (the screen renders a Loading row).
     * An empty list (non-null, size 0) means "scan complete, nothing dirty"
     * which the screen interprets as: bypass and dispatch the original
     * category-switch command.
     */
    private static List<EditorDirtyCheck.DirtyEntry> unsavedList = null;

    /** Server-pushed per-template diff for the changes drilldown. Keyed by (categoryId, modelId) of the latest request. */
    private static String changesCategory = "";
    private static String changesModel = "";
    private static List<EditorDirtyCheck.DiffEntry> changesList = null;

    /** Distance from the top of the screen in GUI pixels. */
    private static final int OFFSET_FROM_TOP = 8;
    /** Padding around the label text for the backdrop. */
    private static final int PAD = 4;
    /** Gap between the main status bar and the secondary weight line. */
    private static final int LINE_GAP = 2;

    private EditorStatusHudOverlay() {}

    /** Called from {@code EditorStatusPacket.handle} on the main client thread. */
    public static void setStatus(String newCategory, String newModel, String newModelId, String newModelName,
                                 boolean newDevmode, int newWeight, int newMinLevel, int newMaxLevel, int newPhaseMask,
                                 boolean newPartMenuEnabled, boolean newMirrorX, boolean newMirrorY, boolean newMirrorZ,
                                 boolean newMirrorVariants, Set<String> newExcludedContents, String newStageId,
                                 int newRoomLength, int newRoomWidth, int newRoomHeight,
                                 String newRoomMode, int newFlipMask) {
        category = newCategory == null ? "" : newCategory;
        model = newModel == null ? "" : newModel;
        modelId = newModelId == null ? "" : newModelId;
        modelName = newModelName == null ? "" : newModelName;
        devmode = newDevmode;
        weight = newWeight;
        minLevel = newMinLevel;
        maxLevel = newMaxLevel;
        phaseMask = newPhaseMask;
        stageId = newStageId == null ? "" : newStageId;
        partMenuEnabled = newPartMenuEnabled;
        mirrorX = newMirrorX;
        mirrorY = newMirrorY;
        mirrorZ = newMirrorZ;
        mirrorVariants = newMirrorVariants;
        excludedContents = (newExcludedContents == null || newExcludedContents.isEmpty())
            ? Collections.emptySet()
            : Set.copyOf(newExcludedContents);
        roomLength = newRoomLength;
        roomWidth = newRoomWidth;
        roomHeight = newRoomHeight;
        roomMode = newRoomMode == null ? EditorStatusPacket.NO_MODE : newRoomMode;
        flipMask = newFlipMask;
    }

    /** Back-compat overload from before contents carried flip options. */
    public static void setStatus(String newCategory, String newModel, String newModelId, String newModelName,
                                 boolean newDevmode, int newWeight, int newMinLevel, int newMaxLevel, int newPhaseMask,
                                 boolean newPartMenuEnabled, boolean newMirrorX, boolean newMirrorY, boolean newMirrorZ,
                                 boolean newMirrorVariants, Set<String> newExcludedContents, String newStageId,
                                 int newRoomLength, int newRoomWidth, int newRoomHeight,
                                 String newRoomMode) {
        setStatus(newCategory, newModel, newModelId, newModelName, newDevmode, newWeight, newMinLevel,
            newMaxLevel, newPhaseMask, newPartMenuEnabled, newMirrorX, newMirrorY, newMirrorZ,
            newMirrorVariants, newExcludedContents, newStageId, newRoomLength, newRoomWidth, newRoomHeight,
            newRoomMode, EditorStatusPacket.NO_FLIP);
    }

    /**
     * Authored size of the portal room the player is standing in, or
     * {@link EditorStatusPacket#NO_SIZE} for every other category — a portal room is the one plot
     * kind whose box the author chooses rather than the kind fixing it.
     */
    public static int roomLength() { return roomLength; }
    public static int roomWidth()  { return roomWidth; }
    public static int roomHeight() { return roomHeight; }

    /**
     * What the portal room the player is standing in does at its walls, or
     * {@link EditorStatusPacket#NO_MODE} for every other category.
     */
    public static String roomMode() { return roomMode; }

    public static void clear() {
        category = "";
        model = "";
        modelId = "";
        modelName = "";
        devmode = false;
        weight = NO_WEIGHT;
        minLevel = 0;
        maxLevel = -1;
        phaseMask = TrainPhase.ALL_MASK;
        stageId = "";
        partMenuEnabled = true;
        mirrorX = false;
        mirrorY = false;
        mirrorZ = false;
        mirrorVariants = false;
        excludedContents = Collections.emptySet();
        roomLength = EditorStatusPacket.NO_SIZE;
        roomWidth = EditorStatusPacket.NO_SIZE;
        roomHeight = EditorStatusPacket.NO_SIZE;
        roomMode = EditorStatusPacket.NO_MODE;
        unsavedList = null;
        clearChangesList();
    }

    /**
     * True when the editor status HUD currently has a status to display.
     * Other overlays ({@link VersionHudOverlay}) use this to step aside so
     * the editor bar isn't competing with the mod version string.
     */
    public static boolean isActive() {
        return !category.isEmpty() || !model.isEmpty();
    }

    /**
     * Current editor category id (e.g. {@code "carriages"}, {@code "portals"}), or empty string when
     * not in an editor plot. An id, never the on-screen label — see {@link #categoryLabel}.
     */
    public static String category() {
        return category;
    }

    /** Friendly path-style display string for the active model (e.g. {@code track / track2}). Empty when not in an editor plot. Use {@link #modelId()} for command construction. */
    public static String model() {
        return model;
    }

    /** Command-token id for the active model (e.g. {@code track}, {@code pillar_bottom}, {@code standard}). Empty when not in an editor plot. */
    public static String modelId() {
        return modelId;
    }

    /** Bare variant-name segment of the active model (e.g. {@code track2}, {@code stone}, {@code default}). Empty when not in an editor plot. */
    public static String modelName() {
        return modelName;
    }

    /** Server-reported devmode flag. False when not in an editor plot. */
    public static boolean isDevModeOn() {
        return devmode;
    }

    /** Current variant weight for the active carriage model, or -1 when not applicable. */
    public static int weight() {
        return weight;
    }

    /** Active model's minimum spawn Diff-Level (0 = from the start). */
    public static int minLevel() {
        return minLevel;
    }

    /** Active model's maximum spawn Diff-Level, or {@code -1} for "no upper bound". */
    public static int maxLevel() {
        return maxLevel;
    }

    /** Active model's worldgen-phase mask (one {@link TrainPhase#bit()} per phase). */
    public static int phaseMask() {
        return phaseMask;
    }

    /** Stage id the active model is linked to, or {@code ""} when it has a Custom inline gate. */
    public static String stageId() {
        return stageId;
    }

    /** True when the active model is linked to a Stage (gate cells are replaced by the Stage chip). */
    public static boolean isStageLinked() {
        return stageId != null && !stageId.isEmpty();
    }

    /** Server-reported per-player part-position auto-open menu flag. Default true. */
    public static boolean isPartMenuEnabled() {
        return partMenuEnabled;
    }

    /**
     * Master visibility flag for the editor's always-on world-space panels
     * (help board, type/variant lists, plot labels) — true in every
     * {@link games.brennan.dungeontrain.editor.EditorMenusMode} but {@code OFF}, so the single
     * "Editor Menus" X-menu row governs all editor world-space UI at once.
     *
     * <p>Reads {@link EditorMenusModeState} rather than the status packet's
     * {@code partMenuEnabled}: the status is cleared the moment the player steps out of a plot,
     * which used to reset this setting behind their back. {@code AUTO}'s per-plot narrowing is a
     * separate question — see {@link EditorMenusModeState#isPanelVisible}.</p>
     */
    public static boolean isEditorMenusVisible() {
        return EditorMenusModeState.menusVisible();
    }

    /** Editor mirror X-axis flag for the active model (X-menu toggle state). */
    public static boolean mirrorX() {
        return mirrorX;
    }

    /** Editor mirror Y-axis flag for the active model (X-menu toggle state). */
    public static boolean mirrorY() {
        return mirrorY;
    }

    /** Editor mirror Z-axis flag for the active model (X-menu toggle state). */
    public static boolean mirrorZ() {
        return mirrorZ;
    }

    /** Editor mirror-variants ("V") flag for the active model (X-menu toggle state). */
    public static boolean mirrorVariants() {
        return mirrorVariants;
    }

    /** Random-flip axis flags for the active contents template (Current tab's Flip quad state). */
    public static boolean flipX() { return (flipMask & EditorStatusPacket.FLIP_X) != 0; }
    public static boolean flipY() { return (flipMask & EditorStatusPacket.FLIP_Y) != 0; }
    public static boolean flipZ() { return (flipMask & EditorStatusPacket.FLIP_Z) != 0; }

    /** Whether the active contents template's flip roll also applies to portal-room furnishing. */
    public static boolean flipRooms() { return (flipMask & EditorStatusPacket.FLIP_ROOMS) != 0; }

    /**
     * Content ids the active carriage variant currently has disallowed.
     * Empty when not on a carriage variant or when none are excluded.
     */
    public static Set<String> excludedContents() {
        return excludedContents;
    }

    /**
     * Latest server-pushed dirty list, or {@code null} if no response has
     * been received yet (e.g. immediately after the request packet was
     * sent). The unsaved-changes screen polls this every tick rebuild.
     */
    public static List<EditorDirtyCheck.DirtyEntry> unsavedList() {
        return unsavedList;
    }

    /** Replace the dirty list. Mutated on the main client thread from {@code EditorUnsavedListPacket.handle}. */
    public static void setUnsavedList(List<EditorDirtyCheck.DirtyEntry> rows) {
        unsavedList = rows == null ? List.of() : List.copyOf(rows);
    }

    /** Clear the dirty list back to "not yet requested" state — called when the screen drills out. */
    public static void clearUnsavedList() {
        unsavedList = null;
    }

    /**
     * Latest per-template diff response. Returns the list iff the cached
     * {@code (category, model)} matches the requested pair — otherwise the
     * caller drilled into a different template before this response
     * landed and the data is stale.
     */
    public static List<EditorDirtyCheck.DiffEntry> changesListFor(String categoryId, String modelId) {
        if (categoryId.equals(changesCategory) && modelId.equals(changesModel)) {
            return changesList;
        }
        return null;
    }

    /** Replace the changes list — called from {@code EditorChangesListPacket.handle}. */
    public static void setChangesList(String categoryId, String modelId, List<EditorDirtyCheck.DiffEntry> rows) {
        changesCategory = categoryId == null ? "" : categoryId;
        changesModel = modelId == null ? "" : modelId;
        changesList = rows == null ? List.of() : List.copyOf(rows);
    }

    /** Reset cache so a re-drill always re-requests instead of showing stale data. */
    public static void clearChangesList() {
        changesCategory = "";
        changesModel = "";
        changesList = null;
    }

    /**
     * Wipe the HUD's static state when the player disconnects from a world
     * (single-player exit-to-menu fires this too). Without this, the next
     * world inherits the previous session's "Editor: …" text plus any
     * {@code [DEV]} badge until a fresh {@link games.brennan.dungeontrain.net.EditorStatusPacket}
     * arrives — which only happens once the player steps onto an editor plot.
     */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        // The part-position menu has no event-bus subscriber of its own; reset
        // it from here so every client-side editor renderer wipes in unison.
        PartPositionMenu.clearForLogout();
        games.brennan.dungeontrain.client.menu.templateblocks.TemplateBlocksMenu.clearForLogout();
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        LayeredDraw.Layer overlay = (graphics, deltaTracker) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.options.hideGui) return;
            String c = category;
            String m = model;
            boolean d = devmode;
            int w = weight;
            if (c.isEmpty() && m.isEmpty()) return;
            drawBar(graphics, mc.font, categoryLabel(c), m, d, w, graphics.guiWidth());
        };
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "editor_status"), overlay);
        LOGGER.info("Editor status HUD overlay registered");
    }

    /**
     * The bar's word for a category id — <b>Dimensions</b> for {@code portals}.
     *
     * <p>The packet carries the id because every reader but this one treats it as one: the
     * menus, the save status and the "am I already there" checks all compare it to command tokens.
     * The label is looked up only at the point of drawing, so renaming a category on screen can
     * never change what those comparisons see.</p>
     */
    static String categoryLabel(String categoryId) {
        return PlotCategory.fromId(categoryId)
            .map(c -> games.brennan.dungeontrain.client.menu.MenuLang.named("hud.category", c.id(), c.displayName()))
            .orElse(categoryId);
    }

    /** Sentinel width for {@link #barBounds(int, int, int, int)}: no weight line is drawn. */
    static final int NO_WEIGHT_LINE = -1;

    private static Component statusLabel(String categoryText, String modelText) {
        return Component.translatable("gui.dungeontrain.editor_menu.hud.status", categoryText, modelText);
    }

    private static Component weightLabel(int weightValue) {
        return Component.translatable("gui.dungeontrain.editor_menu.hud.weight", weightValue);
    }

    /** Left edge of a {@code textWidth}-wide line centred on the screen. */
    static int centredX(int screenWidth, int textWidth) {
        return (screenWidth - textWidth) / 2;
    }

    /** Top of the weight line's text, under the main bar. */
    static int weightY(int lineHeight) {
        return OFFSET_FROM_TOP + lineHeight + PAD + LINE_GAP;
    }

    /**
     * The footprint of the bar (and its weight line, backdrops included) that is on screen right
     * now, or null when nothing is drawn. Another mod's top-middle HUD box moves out from under it:
     * today Jade's look-at tooltip, shifted down by {@code compat.jade.EditorBarJadeClient}. Shares
     * the draw's own position helpers, so the two cannot disagree. Render thread only.
     */
    @Nullable
    public static LivePillSlot.Bounds barBounds(int guiWidth) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !isActive()) return null;
        int w = weight;
        return barBounds(guiWidth,
            HudText.scaledWidth(mc.font, statusLabel(categoryLabel(category), model)),
            w >= 0 ? HudText.scaledWidth(mc.font, weightLabel(w)) : NO_WEIGHT_LINE,
            HudText.scaledLineHeight(mc.font));
    }

    /** As {@link #barBounds(int)}, from measured sizes; {@code weightWidth} {@link #NO_WEIGHT_LINE} for no weight line. */
    static LivePillSlot.Bounds barBounds(int guiWidth, int textWidth, int weightWidth, int lineHeight) {
        boolean hasWeight = weightWidth >= 0;
        int widest = hasWeight ? Math.max(textWidth, weightWidth) : textWidth;
        int left = centredX(guiWidth, widest) - PAD;
        int top = hasWeight ? weightY(lineHeight) : OFFSET_FROM_TOP;
        return new LivePillSlot.Bounds(left, left + widest + 2 * PAD, top + lineHeight + PAD);
    }

    private static void drawBar(GuiGraphics graphics, Font font, String categoryText, String modelText,
                                boolean devmodeOn, int weightValue, int screenWidth) {
        Component label = statusLabel(categoryText, modelText);
        int textWidth = HudText.scaledWidth(font, label);
        int lineHeight = HudText.scaledLineHeight(font);
        int x = centredX(screenWidth, textWidth);
        int y = OFFSET_FROM_TOP;

        // Dark translucent backdrop so the text reads against any sky colour.
        graphics.fill(x - PAD, y - PAD, x + textWidth + PAD, y + lineHeight + PAD, 0x80000000);
        HudText.drawScaled(graphics, font, label, x, y, 0xFFFFFF, true);

        if (devmodeOn) {
            // Yellow [DEV] badge to the right of the status — visually obvious
            // that saves will also write-through to the source tree.
            Component devBadge = Component.translatable("gui.dungeontrain.editor_menu.hud.dev_badge");
            int badgeWidth = HudText.scaledWidth(font, devBadge);
            int bx = x + textWidth + PAD + 4;
            graphics.fill(bx - PAD, y - PAD, bx + badgeWidth + PAD, y + lineHeight + PAD, 0x80000000);
            HudText.drawScaled(graphics, font, devBadge, bx, y, 0xFFFF55, true);
        }

        if (weightValue >= 0) {
            // Second line below the main bar — shows the variant's random-pick
            // weight (0..100). Updates live as `/dt editor weight <id> <n>`
            // runs and the server pushes a new packet.
            Component weightLine = weightLabel(weightValue);
            int ww = HudText.scaledWidth(font, weightLine);
            int wx = centredX(screenWidth, ww);
            int wy = weightY(lineHeight);
            graphics.fill(wx - PAD, wy - PAD, wx + ww + PAD, wy + lineHeight + PAD, 0x80000000);
            // Weight 0 is "excluded" — tint it orange so the state is visually obvious.
            int color = weightValue == 0 ? 0xFFAA55 : 0xDDDDDD;
            HudText.drawScaled(graphics, font, weightLine, wx, wy, color, true);
        }
    }
}
