package games.brennan.dungeontrain.client.menu.blockvariant;

import games.brennan.dungeontrain.editor.VariantGrowth;
import games.brennan.dungeontrain.editor.GrowthShapes;
import games.brennan.dungeontrain.client.menu.MenuLang;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.MenuRenderStates;
import games.brennan.dungeontrain.client.menu.PanelIconBatch;
import games.brennan.dungeontrain.client.menu.PrefabTabState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.editor.RedstoneToggle;
import games.brennan.dungeontrain.editor.VariantConnect;
import games.brennan.dungeontrain.editor.VariantVillager;
import games.brennan.dungeontrain.editor.RotationApplier;
import games.brennan.dungeontrain.editor.VariantActive;
import games.brennan.dungeontrain.editor.VariantRotation;
import games.brennan.dungeontrain.net.BlockVariantSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.List;

/**
 * World-space renderer for {@link BlockVariantMenu}. Mirrors
 * {@link games.brennan.dungeontrain.client.menu.parts.PartPositionMenuRenderer}
 * with two tweaks: a 5-cell toolbar (Copy / Add / Remove / Clear / X)
 * instead of 4, and a per-row Lock column instead of side-mode.
 *
 * <p>Drawn during {@link RenderLevelStageEvent.Stage#AFTER_TRANSLUCENT_BLOCKS}.
 * The cell label shows the block id's path segment (e.g. "stone_bricks"
 * from "minecraft:stone_bricks") to keep the row narrow; full id is shown
 * in the search screen.</p>
 */
@EventBusSubscriber(
    modid = DungeonTrain.MOD_ID,
    value = Dist.CLIENT
)
public final class BlockVariantMenuRenderer {

    static final RenderType PANEL_QUAD = RenderType.create(
        DungeonTrain.MOD_ID + ":block_variant_menu_quad",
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

    static final double ROW_HEIGHT = 0.30;
    static final double HEADER_HEIGHT = 0.32;
    static final double TOOLBAR_HEIGHT = 0.32;
    /** A grid column = name cell + If + weight + (optional) X. */
    static final double COLUMN_WIDTH = 2.05;
    /** Multi-cell toolbar (Copy/Save/Add/Lock/Remove/Clear/X) needs more width. */
    static final double MIN_PANEL_WIDTH = 3.2;

    /**
     * Wider minimum for a repeating room, where the toolbar carries two more cells and one of
     * them reads "Not copies". At 3.2 the nine labels run into each other.
     *
     * <p>Read through {@link #minPanelWidth()} rather than directly, so the renderer and the
     * raycaster cannot end up sizing the same panel differently — the failure that would put every
     * click one cell off. Same shape as {@code PartPositionMenuRenderer.DOOR_MIN_PANEL_WIDTH}.</p>
     */
    static final double COPY_SETTINGS_MIN_PANEL_WIDTH = 4.6;

    /**
     * Extra minimum width while the Span button is on the toolbar (door / bed / tall-plant cells):
     * one more toolbar cell, and room for the five-option strip it opens.
     */
    static final double SPAN_EXTRA_PANEL_WIDTH = 0.5;

    /**
     * Extra minimum width while the Rot pill is on the toolbar (any cell in a lock group): one more
     * toolbar cell, sized so "Rot Free" fits at full text scale (it overran into Remove without it,
     * Gate 2 screenshot). Longer translations shrink to their cell instead ({@link #drawCenteredTextFit}).
     */
    static final double ROT_EXTRA_PANEL_WIDTH = 0.9;

    /** The minimum width this opening of the panel draws at — see {@link #COPY_SETTINGS_MIN_PANEL_WIDTH}. */
    static double minPanelWidth() {
        double base = BlockVariantMenu.copySettingsSupported() ? COPY_SETTINGS_MIN_PANEL_WIDTH : MIN_PANEL_WIDTH;
        if (BlockVariantMenu.lockId() > 0) base += ROT_EXTRA_PANEL_WIDTH;
        return BlockVariantMenu.spanButtonShown() ? base + SPAN_EXTRA_PANEL_WIDTH : base;
    }

    static final double X_CELL_WIDTH = 0.30;
    static final double WEIGHT_CELL_WIDTH = 0.40;
    /** If pill width — "If" or a target and value count such as "G3:2". Every row has one. */
    static final double COND_CELL_WIDTH = 0.38;
    /** Per-cell width for a mob row's difficulty min / max cells (matches the weight cell). */
    static final double DIFF_CELL_WIDTH = 0.40;
    /** ~20% of {@link #COLUMN_WIDTH} so the L/R/O pill segments are comfortable click targets. */
    static final double ROT_MODE_CELL_WIDTH = 0.34;
    static final double ROT_DIRS_CELL_WIDTH = 0.32;
    /** T/R/B pill width — matches the L/R/O pill so the two read as a pair on stairs/trapdoors. */
    static final double HALF_MODE_CELL_WIDTH = 0.34;
    /**
     * On/R/Off pill width — the redstone-toggle control for trapdoors, doors, gates, levers, copper bulbs. Wider than
     * the single-letter T/R/B pill because "Off" is three glyphs: at the shared width the labels
     * overran into the neighbouring pill (Gate 2 screenshot, v0.928.1).
     */
    /**
     * One cell showing the row's On / R / Off and cycling on click — a three-segment pill used to
     * crowd latching rows (trapdoors, doors, levers) until their name and icon had no room left.
     */
    static final double ACTIVE_MODE_CELL_WIDTH = 0.28;
    /** Def/Auto/Lock pill width — the fence / wall / pane connect-mode control (four-glyph-max labels). */
    static final double CONNECT_CELL_WIDTH = 0.96;
    /** Grow pill width — "Grow" or a column range such as "↓12-32". */
    static final double GROWTH_CELL_WIDTH = 0.62;
    /** Villager row's J / R / N pill: one letter, so a thin cell in place of the Grow slot. */
    static final double VILLAGER_MODE_CELL_WIDTH = 0.16;
    /** N/E/S/W locked-arm toggles width — shown beside the connect pill on a Lock row. */
    static final double ARMS_CELL_WIDTH = 0.72;
    /** Inset of the connect pill's segments inside its cell — shared with the raycaster's segment maths. */
    static final double CONNECT_PILL_INSET = 0.01;
    static final double TEXT_SCALE = 0.012;
    static final double POPUP_BUTTON_SIZE = 0.20;
    static final double ICON_SIZE = 0.22;
    static final double ICON_LEFT_PAD = 0.03;
    static final double ICON_TEXT_GAP = 0.05;
    /** Cumulative left-pad for the row text once an icon takes the leading slot. */
    static final double NAME_TEXT_LEFT_OFFSET = ICON_LEFT_PAD + ICON_SIZE + ICON_TEXT_GAP;

    private BlockVariantMenuRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!BlockVariantMenu.isActiveWorldspace()) return;
        if (BlockVariantMenu.localPos() == null) return;

        BlockVariantMenu.layoutChild(ClientDisplayConfig.getWorldspaceScale());
        // Not inside a TV/mirror pass: Vista swaps the main camera there, so hover would be lost.
        if (!games.brennan.dungeontrain.compat.vista.VistaRenderPass.isNestedRender()) {
            BlockVariantMenuRaycast.updateHovered();
        }

        // The main panel, then the group panel stacked above it when one is open.
        for (BlockVariantMenu.Panel panel : BlockVariantMenu.openPanels()) {
            BlockVariantMenu.withPanel(panel, () -> renderCurrentPanel(event));
        }
    }

    /** Draw the panel {@link BlockVariantMenu} currently points at, hung at its own anchor. */
    private static void renderCurrentPanel(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        Vec3 anchor = BlockVariantMenu.anchorPos();
        Vec3 right = BlockVariantMenu.anchorRight();
        Vec3 up = BlockVariantMenu.anchorUp();
        Vec3 normal = BlockVariantMenu.anchorNormal();

        ps.pushPose();
        ps.translate(anchor.x - cam.x, anchor.y - cam.y, anchor.z - cam.z);
        Matrix3f basis = new Matrix3f(
            (float) right.x, (float) right.y, (float) right.z,
            (float) up.x, (float) up.y, (float) up.z,
            (float) normal.x, (float) normal.y, (float) normal.z
        );
        ps.mulPose(new Quaternionf().setFromNormalized(basis));

        // Same world-space scale the X menu uses — applied to the whole panel
        // (cells, labels, hover tints) so the editor menu shrinks/grows
        // uniformly. Matched on the input side by {@link BlockVariantMenuRaycast}.
        float worldScale = (float) ClientDisplayConfig.getWorldspaceScale();
        if (worldScale != 1.0f) {
            ps.scale(worldScale, worldScale, worldScale);
        }

        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        drawPanel(ps, buffer, font, null);

        buffer.endBatch(PANEL_QUAD);
        // Flush remaining queued render types (item-icon textures, glint,
        // font batches) so they draw with correct depth ordering against
        // the world. Items use multiple internal RenderTypes that the
        // explicit PANEL_QUAD flush above doesn't cover.
        buffer.endBatch();
        ps.popPose();
    }

    /**
     * The active panel's outer size in panel-local units.
     *
     * <p>Only the screen-space host needs this — it has to know how big the panel is before it
     * can centre and scale it, where the world-space path just draws outward from an anchor.
     * Uses the same row/column math the draw bodies below do.</p>
     */
    record PanelSize(double panelW, double panelH) {}

    static PanelSize panelSize() {
        int n;
        if (BlockVariantMenu.screen() == BlockVariantMenu.Screen.ROOT) {
            n = BlockVariantMenu.entries().size();
        } else {
            n = Math.min(BlockVariantMenu.filteredBlockIds().size(),
                BlockVariantMenu.ROWS_PER_COLUMN * 4);
        }
        int colCount = Math.max(1, (n + BlockVariantMenu.ROWS_PER_COLUMN - 1) / BlockVariantMenu.ROWS_PER_COLUMN);
        double panelW = Math.max(minPanelWidth(), colCount * COLUMN_WIDTH);
        int displayedRows = Math.max(1, Math.min(n, BlockVariantMenu.ROWS_PER_COLUMN));
        return new PanelSize(panelW, HEADER_HEIGHT + TOOLBAR_HEIGHT + displayedRows * ROW_HEIGHT);
    }

    /**
     * The rectangle {@code {left, right, bottom, top}} of the option popup that is open on the root
     * panel, in panel-local units, or {@code null} when none is. Built from the same rows
     * {@link #drawRoot} draws, in the same order of precedence, so the screen-space host makes room
     * for exactly what will be drawn.
     */
    @Nullable
    static double[] openPopupRect() {
        if (BlockVariantMenu.screen() != BlockVariantMenu.Screen.ROOT) return null;
        PanelSize size = panelSize();
        double panelW = size.panelW();
        double halfH = size.panelH() / 2.0;
        List<BlockVariantSyncPacket.Entry> entries = BlockVariantMenu.entries();
        double[] rect = null;
        if (BlockVariantMenu.spanPopupOpen()) {
            rect = SpanPopupLayout.rect(SpanPopupLayout.rows(panelW, halfH));
        }
        int growthRow = BlockVariantMenu.growthPopupRow();
        BlockState growthState = growthRow >= 0
            ? BlockVariantMenu.parseState(entries.get(growthRow).stateString()) : null;
        if (growthState != null) {
            BlockVariantMenu.SlotPopup slot = BlockVariantMenu.slotPopup(entries.get(growthRow), growthState, panelW, halfH);
            List<GrowthPopupLayout.Row> rows = slot != null ? slot.rows()
                : GrowthPopupLayout.rows(VariantGrowth.fromInt(entries.get(growthRow).growth()), growthState, panelW, halfH);
            rect = union(rect, GrowthPopupLayout.rect(rows));
        }
        int condRow = BlockVariantMenu.condPopupRow();
        if (condRow >= 0) {
            rect = union(rect, GrowthPopupLayout.rect(ConditionPopupLayout.rows(entries.get(condRow), panelW, halfH)));
        }
        return rect;
    }

    /** The smallest rectangle holding both; either may be {@code null}. */
    @Nullable
    private static double[] union(@Nullable double[] a, double[] b) {
        if (a == null) return b;
        return new double[] {Math.min(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3])};
    }

    /**
     * Draw the active panel — the entry point the screen-space host calls.
     *
     * @param icons non-null in screen-space, where item icons are batched for the host to replay
     *              through vanilla's GUI item path rather than drawn inline. See
     *              {@link games.brennan.dungeontrain.client.menu.PanelIconBatch}.
     */
    static void drawPanel(PoseStack ps, MultiBufferSource buffer, Font font,
                          @Nullable PanelIconBatch icons) {
        if (BlockVariantMenu.screen() == BlockVariantMenu.Screen.ROOT) {
            drawRoot(ps, buffer, font, icons);
        } else {
            drawSearch(ps, buffer, font, icons);
        }
    }

    private static void drawRoot(PoseStack ps, MultiBufferSource buffer, Font font,
                                 @Nullable PanelIconBatch icons) {
        List<BlockVariantSyncPacket.Entry> entries = BlockVariantMenu.entries();
        int n = entries.size();
        int colCount = Math.max(1, (n + BlockVariantMenu.ROWS_PER_COLUMN - 1) / BlockVariantMenu.ROWS_PER_COLUMN);
        double panelW = Math.max(minPanelWidth(), colCount * COLUMN_WIDTH);
        int displayedRows = Math.min(n, BlockVariantMenu.ROWS_PER_COLUMN);
        if (displayedRows == 0) displayedRows = 1;
        double gridH = displayedRows * ROW_HEIGHT;
        double panelH = HEADER_HEIGHT + TOOLBAR_HEIGHT + gridH;
        double halfW = panelW / 2.0;
        double halfH = panelH / 2.0;
        boolean removeMode = BlockVariantMenu.removeMode();
        BlockVariantMenu.Hit hovered = BlockVariantMenu.hovered();

        // Backdrop
        drawQuad(ps, buffer, -halfW, -halfH, halfW, halfH, 0xC8000000);

        // Header — show the cell's local position + lock-id so the player can confirm what they're editing.
        double headerCY = halfH - HEADER_HEIGHT / 2.0;
        drawQuad(ps, buffer, -halfW, halfH - HEADER_HEIGHT, halfW, halfH, 0x40FFEEBB);
        net.minecraft.core.BlockPos local = BlockVariantMenu.localPos();
        int cellLockId = BlockVariantMenu.lockId();
        String lockLabel = cellLockId > 0 ? "  ·  " + MenuLang.t("block_variant.lock_n", cellLockId) : "";
        String headerLabel = local == null
            ? MenuLang.t("block_variant.title")
            : MenuLang.t("block_variant.title_at", local.getX() + "," + local.getY() + "," + local.getZ()) + lockLabel;
        drawCenteredText(ps, buffer, font, headerLabel, 0, headerCY, 0xFFFFEEBB);

        // Toolbar — Copy | Save | Add | Lock | (Reroll) | Remove | Clear | X. The Reroll cell is
        // there only for a template that repeats; see BlockVariantMenu.toolbarCells().
        double toolbarTop = halfH - HEADER_HEIGHT;
        double toolbarBottom = toolbarTop - TOOLBAR_HEIGHT;
        double toolbarCY = (toolbarTop + toolbarBottom) / 2.0;
        List<BlockVariantMenu.CellKind> toolbar = BlockVariantMenu.toolbarCells();
        games.brennan.dungeontrain.editor.VariantCopyRoll copyRoll = BlockVariantMenu.copyRoll();
        games.brennan.dungeontrain.editor.VariantCopyScope copyScope = BlockVariantMenu.copyScope();
        double cellW = panelW / toolbar.size();
        for (int i = 0; i < toolbar.size(); i++) {
            double xL = -halfW + i * cellW;
            double xR = xL + cellW;
            BlockVariantMenu.CellKind cellKind = toolbar.get(i);
            boolean isHover = hovered.kind() == cellKind;
            int tint;
            if (cellKind == BlockVariantMenu.CellKind.REMOVE && removeMode) {
                tint = isHover ? 0xC0FF6666 : 0x80AA4040;
            } else if (cellKind == BlockVariantMenu.CellKind.CLOSE) {
                tint = isHover ? 0xC0FF8080 : 0x40FF6060;
            } else if (cellKind == BlockVariantMenu.CellKind.COPY) {
                tint = isHover ? 0xB033FFCC : 0x40339999;
            } else if (cellKind == BlockVariantMenu.CellKind.SAVE) {
                tint = isHover ? 0xB033CCFF : 0x40337799;
            } else if (cellKind == BlockVariantMenu.CellKind.LOCK) {
                if (cellLockId > 0) {
                    // Locked cell — warm orange to make active state obvious.
                    tint = isHover ? 0xC0FFAA55 : 0x80CC7733;
                } else {
                    tint = isHover ? 0xC0AAAAAA : 0x60777777;
                }
            } else if (cellKind == BlockVariantMenu.CellKind.ROT_LOCK) {
                // Grey at the default (one rotation for the group), lit teal once the group rolls
                // rotation per cell — the non-default state is the one worth seeing across the panel.
                tint = BlockVariantMenu.rotationFree()
                    ? (isHover ? 0xC066E0B8 : 0x8033AA88)
                    : (isHover ? 0xC0AAAAAA : 0x60777777);
            } else if (cellKind == BlockVariantMenu.CellKind.COPY_ROLL) {
                // Same treatment as Lock: lit when the cell overrides its room, grey when it is
                // simply following it — which is the thing worth seeing from across the panel.
                tint = copyRoll.isDefault()
                    ? (isHover ? 0xC0AAAAAA : 0x60777777)
                    : (isHover ? 0xC066DDFF : 0x803388AA);
            } else if (cellKind == BlockVariantMenu.CellKind.SPAN) {
                // Lit once the author picks a span; grey while it follows the first row. Held lit
                // while its option strip is open so the strip reads as coming from it.
                tint = BlockVariantMenu.spanExplicit() || BlockVariantMenu.spanPopupOpen()
                    ? (isHover ? 0xC0D98CFF : 0x808A4FB3)
                    : (isHover ? 0xC0AAAAAA : 0x60777777);
            } else if (cellKind == BlockVariantMenu.CellKind.COPY_SCOPE) {
                // Lit in either restricted scope — the cell is somewhere other than everywhere,
                // which is the thing worth seeing at a glance from across the panel.
                tint = copyScope.isDefault()
                    ? (isHover ? 0xC0AAAAAA : 0x60777777)
                    : (isHover ? 0xC0CC99FF : 0x80775599);
            } else {
                tint = isHover ? 0xB0FFCC33 : 0x30FFFFFF;
            }
            drawQuad(ps, buffer, xL + 0.01, toolbarBottom + 0.005,
                xR - 0.01, toolbarTop - 0.005, tint);
            String label = switch (cellKind) {
                case COPY -> MenuLang.t("common.copy");
                case SAVE -> MenuLang.t("common.save");
                case ADD -> MenuLang.t("common.add");
                // Lock label shows current cell lock-id: "-" unlocked, or
                // the digit (e.g. "2") when locked. Cycles to next free
                // when 0, back to 0 when set.
                case LOCK -> cellLockId > 0 ? Integer.toString(cellLockId) : "-";
                // "Exact" is the word the room's own Copies setting uses for repeating one roll,
                // so the cell says whether it is following that or breaking from it.
                case ROT_LOCK -> MenuLang.t(BlockVariantMenu.rotationFree()
                    ? "block_variant.rotation_free" : "block_variant.rotation_locked");
                case COPY_ROLL -> copyRoll.displayName();
                case COPY_SCOPE -> copyScope.displayName();
                case SPAN -> SpanPopupLayout.shortLabel(BlockVariantMenu.resolvedSpan());
                case REMOVE -> MenuLang.t(removeMode ? "common.cancel" : "common.remove");
                case CLEAR -> MenuLang.t("common.clear");
                case CLOSE -> "X";
                default -> "";
            };
            int colour = isHover ? 0xFF000000 : 0xFFFFFFFF;
            // Shrunk to its cell when a translation runs long, so it never paints over a neighbour.
            drawCenteredTextFit(ps, buffer, font, label, (xL + xR) / 2.0, toolbarCY, colour,
                cellW - TOOLBAR_LABEL_PAD);
        }

        // Grid
        double colActualW = panelW / colCount;
        double gridTop = toolbarBottom;
        for (int i = 0; i < n; i++) {
            int col = i / BlockVariantMenu.ROWS_PER_COLUMN;
            int row = i % BlockVariantMenu.ROWS_PER_COLUMN;
            double colXL = -halfW + col * colActualW;
            double colXR = colXL + colActualW;
            double rowTop = gridTop - row * ROW_HEIGHT;
            double rowBottom = rowTop - ROW_HEIGHT;
            double rowCY = (rowTop + rowBottom) / 2.0;

            int rowTint = (i % 2 == 0) ? 0x20FFFFFF : 0x10FFFFFF;
            drawQuad(ps, buffer, colXL + 0.01, rowBottom + 0.005,
                colXR - 0.01, rowTop - 0.005, rowTint);

            BlockVariantSyncPacket.Entry entry = entries.get(i);

            // Cell layout right-to-left:
            //   [X]  (rightmost, remove-mode only)
            //   [Weight]
            //   [RotDirs]   (only when block is rotatable AND mode != RANDOM)
            //   [RotMode]   (only when block is rotatable)
            //   [HalfMode]  (only when block has SLAB_TYPE or HALF)
            //   [ActiveMode] (only on latching blocks — RedstoneToggle.canToggle)
            //   [Name] (fills the remaining left)
            double xCellW = removeMode ? X_CELL_WIDTH : 0.0;
            BlockState parsed = BlockVariantMenu.parseState(entry.stateString());
            // Mob entries have no rotation property in the block sense — the
            // state is the empty-placeholder sentinel (rotatable in its legacy
            // command-block form), so suppress the rotation cells explicitly
            // to avoid an irrelevant FACING editor on a mob row.
            // A group-reference row owns none of these: rotation, half and
            // difficulty all come from whatever entry the referenced group
            // resolves to, so the cells collapse (matching the raycaster).
            boolean concrete = !entry.isMob() && !entry.isGroupRef();
            boolean rotatable = parsed != null && concrete && RotationApplier.canRotate(parsed);
            boolean halfable = parsed != null && concrete && RotationApplier.canFlip(parsed);
            boolean toggleable = parsed != null && concrete && RedstoneToggle.canToggle(parsed);
            boolean connectable = parsed != null && concrete && BlockVariantMenu.connectSupported()
                && VariantConnect.canConnect(parsed);
            VariantRotation.Mode rowMode = decodeMode(entry.rotMode());
            boolean showDirs = rotatable && rowMode != VariantRotation.Mode.RANDOM;
            double weightCellR = colXR - xCellW;
            double weightCellL = weightCellR - WEIGHT_CELL_WIDTH;
            double condCellR = weightCellL;
            double condCellL = condCellR - COND_CELL_WIDTH;
            double rotDirsCellR = condCellL;
            double rotDirsCellL = showDirs ? rotDirsCellR - ROT_DIRS_CELL_WIDTH : rotDirsCellR;
            double rotModeCellR = rotDirsCellL;
            double rotModeCellL = rotatable ? rotModeCellR - ROT_MODE_CELL_WIDTH : rotModeCellR;
            double halfModeCellR = rotModeCellL;
            double halfModeCellL = halfable ? halfModeCellR - HALF_MODE_CELL_WIDTH : halfModeCellR;
            double activeModeCellR = halfModeCellL;
            double activeModeCellL = toggleable ? activeModeCellR - ACTIVE_MODE_CELL_WIDTH : activeModeCellR;
            double connectCellR = activeModeCellL;
            double connectCellL = connectable ? connectCellR - CONNECT_CELL_WIDTH : connectCellR;
            boolean showArms = connectable
                && VariantConnect.Mode.fromOrdinal(entry.connectMode() & 0xFF) == VariantConnect.Mode.LOCK;
            double armsCellR = connectCellL;
            double armsCellL = showArms ? armsCellR - ARMS_CELL_WIDTH : armsCellR;
            // A painting row puts its Painting pill in the Grow slot (a painting never grows).
            boolean painting = concrete && BlockVariantMenu.growthSupported()
                && BlockVariantMenu.isPaintingRow(entry, parsed);
            // Candle and flower pot rows do the same with their Candles / Plant pills.
            boolean slotRow = (concrete && BlockVariantMenu.growthSupported()
                && BlockVariantMenu.usesGrowSlot(entry, parsed))
                || BlockVariantMenu.isSlimeRow(entry) || BlockVariantMenu.isWhiteCushionRow(entry);
            boolean villagerRow = BlockVariantMenu.isVillagerRow(entry);
            boolean playerMobRow = BlockVariantMenu.isPlayerMobRow(entry);
            boolean growable = (parsed != null && concrete && BlockVariantMenu.growthSupported()
                && GrowthShapes.canGrow(parsed)) || slotRow || villagerRow || playerMobRow;
            double growthCellR = armsCellL;
            double growthCellL = !growable ? growthCellR
                : growthCellR - (villagerRow ? VILLAGER_MODE_CELL_WIDTH : GROWTH_CELL_WIDTH);
            // Difficulty min/max cells (mob rows only) sit between the name and
            // weight, reusing the space the rotation/half cells leave free on a
            // mob row. They collapse to zero width on block rows, so nameCellR
            // is unchanged there.
            boolean showDiff = entry.isMob();
            double diffMaxCellR = growthCellL;
            double diffMaxCellL = showDiff ? diffMaxCellR - DIFF_CELL_WIDTH : diffMaxCellR;
            double diffMinCellR = diffMaxCellL;
            double diffMinCellL = showDiff ? diffMinCellR - DIFF_CELL_WIDTH : diffMinCellR;
            double nameCellL = colXL;
            double nameCellR = diffMinCellL;

            // Name highlight + icon + label
            boolean nameHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_NAME && hovered.index() == i;
            // The group row whose menu is stacked above this panel stays tinted while it is open.
            boolean shownAbove = !BlockVariantMenu.isChildPanel() && entry.isGroupRef()
                && entry.groupRef() == BlockVariantMenu.childLockId();
            if (shownAbove && !nameHover) {
                drawQuad(ps, buffer, nameCellL + 0.01, rowBottom + 0.005,
                    nameCellR - 0.005, rowTop - 0.005, 0x40FFB000);
            }
            if (nameHover) {
                drawQuad(ps, buffer, nameCellL + 0.01, rowBottom + 0.005,
                    nameCellR - 0.005, rowTop - 0.005, 0x60FFCC33);
            }
            // Mob entries render the spawn-egg icon + a "(mob)" suffix so
            // they're visually distinct from the empty-placeholder
            // sentinel and from regular block entries.
            if (entry.isMob()) {
                if (BlockVariantMenu.isCushionRow(entry)) {
                    drawIconStack(ps, buffer, cushionIconStack(entry), nameCellL, rowCY, icons);
                } else {
                    drawMobIcon(ps, buffer, entry.entityId(), nameCellL, rowCY, icons);
                }
            } else if (isPinnedRef(entry) && games.brennan.dungeontrain.client.menu.BlockStateIcon.canDraw(parsed)) {
                // An item icon is always the default facing; a reference pinned to a facing
                // draws its (already turned) placeholder from the block model instead.
                drawTurnedBlockIcon(ps, buffer, parsed, nameCellL, rowCY, icons);
            } else {
                drawBlockIcon(ps, buffer, entry.stateString(), nameCellL, rowCY, icons);
            }
            // Linked rows show the loot-prefab id instead of the block path
            // so two rows backed by the same block (e.g. two barrels linked
            // to different templates) read distinctly. Dangling links — the
            // prefab is gone from the registry — render red as a warning.
            String linkedId = entry.linkedLootPrefabId();
            String label;
            int labelColour;
            if (entry.isGroupRef()) {
                // v9 reference row — the block icon drawn above is only the
                // placeholder, so the label says what the row actually means.
                // A dead reference (group deleted, or the row was pasted into
                // a template that has no such group) renders red, the same
                // warning a dangling loot-prefab link gets.
                // A reference pinned to a facing (GroupRefFacing) names it, so one group added
                // once per facing reads as distinct rows; the icon is already the turned block.
                String facing = refFacingLabel(entry, parsed);
                label = facing.isEmpty()
                    ? MenuLang.t("block_variant.group_ref", entry.groupRef())
                    : MenuLang.t("block_variant.group_ref_facing", entry.groupRef(), facing);
                labelColour = entry.groupRefLive()
                    ? (nameHover ? 0xFF000000 : 0xFF7FD4FF)
                    : (nameHover ? 0xFF660000 : 0xFFFF5555);
            } else if (entry.isMob()) {
                // Decorative entities (armor stands) read oddly as "(mob)", so
                // use the bare path; living mobs keep the "(mob)" suffix.
                boolean decorative = games.brennan.dungeontrain.editor.EntityVariantApplicator
                    .ID_ARMOR_STAND.equals(entry.entityId()) || BlockVariantMenu.isCushionRow(entry);
                String base = decorative ? entityPathLabel(entry.entityId()) : mobLabel(entry.entityId());
                if (linkedId != null) {
                    // Equipped entity (armor stand + loadout) — show
                    // "<entity>: <prefab>" so two loadouts read distinctly. A
                    // dangling link (prefab gone) renders red like block rows.
                    label = MenuLang.t("common.name_value", base, linkedId);
                    boolean dangling = !PrefabTabState.findLootItems(linkedId).isPresent();
                    labelColour = dangling
                        ? (nameHover ? 0xFF660000 : 0xFFFF5555)
                        : (nameHover ? 0xFF000000 : 0xFFE39DFF);
                } else {
                    // An edited player mob row reads by the name the author gave it.
                    String mobName = BlockVariantMenu.playerMobName(entry);
                    label = mobName == null ? base : MenuLang.t("common.name_value", base, mobName);
                    labelColour = nameHover ? 0xFF000000 : 0xFFE39DFF;
                }
            } else if (linkedId != null) {
                label = linkedId;
                boolean dangling = !PrefabTabState.findLootItems(linkedId).isPresent();
                if (dangling) {
                    labelColour = nameHover ? 0xFF660000 : 0xFFFF5555;
                } else {
                    labelColour = nameHover ? 0xFF000000 : 0xFFFFD477;
                }
            } else if (painting && BlockVariantMenu.painting(entry).on()) {
                // "painting · kebab" / "painting · random" — the pill already shows the size.
                games.brennan.dungeontrain.editor.VariantPainting p = BlockVariantMenu.painting(entry);
                String picture = p.image() == null
                    ? MenuLang.t("block_variant.painting_random") : p.image().getPath();
                label = MenuLang.t("common.name_value", shortenStateLabel(entry.stateString()), picture);
                labelColour = nameHover ? 0xFF000000 : 0xFFFFFFFF;
            } else if (BlockVariantMenu.isSignRow(entry, parsed)
                && !BlockVariantMenu.signText(entry).firstLine().isEmpty()) {
                // "oak_wall_sign: Mind the gap" — the text is what tells two sign rows apart.
                label = MenuLang.t("common.name_value", shortenStateLabel(entry.stateString()),
                    "\"" + BlockVariantMenu.signText(entry).firstLine() + "\"");
                // Cut to the name cell so the quoted text never runs under the row's pills. When the
                // name and text don't both fit, the text wins: it is what tells sign rows apart (the
                // icon already shows the block).
                int room = (int) ((nameCellR - nameCellL - NAME_TEXT_LEFT_OFFSET) / TEXT_SCALE) - 2;
                if (font.width(label) > room) {
                    label = "\"" + BlockVariantMenu.signText(entry).firstLine() + "\"";
                }
                if (font.width(label) > room) {
                    label = font.plainSubstrByWidth(label, Math.max(0, room - font.width("…"))) + "…";
                }
                labelColour = nameHover ? 0xFF000000 : 0xFFFFFFFF;
            } else {
                label = shortenStateLabel(entry.stateString());
                labelColour = nameHover ? 0xFF000000 : 0xFFFFFFFF;
            }
            drawLeftText(ps, buffer, font, label,
                nameCellL + NAME_TEXT_LEFT_OFFSET, rowCY, labelColour);

            // Rotation cells
            if (rotatable) {
                drawRotationCells(ps, buffer, font, i, entry,
                    rotModeCellL, rotModeCellR, rotDirsCellL, rotDirsCellR,
                    rowBottom, rowTop, rowCY, hovered, showDirs);
            }

            // Half-mode pill (slabs / stairs / trapdoors)
            if (halfable) {
                drawHalfModeCell(ps, buffer, font, i, entry,
                    halfModeCellL, halfModeCellR, rowBottom, rowTop, rowCY, hovered);
            }

            // Redstone-toggle pill (trapdoors / doors / gates / levers / copper bulbs)
            if (toggleable) {
                drawActiveModeCell(ps, buffer, font, i, entry,
                    activeModeCellL, activeModeCellR, rowBottom, rowTop, rowCY, hovered);
            }

            // Connect-mode pill (fences / walls / panes)
            if (connectable) {
                drawConnectCell(ps, buffer, font, i, entry,
                    connectCellL, connectCellR, rowBottom, rowTop, rowCY, hovered);
            }
            // Locked-arm toggles (Lock rows)
            if (showArms) {
                drawArmsCell(ps, buffer, font, i, VariantConnect.armMask(parsed),
                    armsCellL, armsCellR, rowBottom, rowTop, rowCY, hovered);
            }

            // Grow pill (vines / ladders / bamboo / dripstone …)
            if (villagerRow) {
                drawVillagerModeCell(ps, buffer, font, i, entry,
                    growthCellL, growthCellR, rowBottom, rowTop, rowCY, hovered);
            } else if (playerMobRow) {
                drawPlayerMobEditCell(ps, buffer, font, i,
                    growthCellL, growthCellR, rowBottom, rowTop, rowCY, hovered);
            } else if (slotRow) {
                drawSlotCell(ps, buffer, font, i, entry, parsed,
                    growthCellL, growthCellR, rowBottom, rowTop, rowCY, hovered);
            } else if (growable) {
                drawGrowthCell(ps, buffer, font, i, entry, parsed,
                    growthCellL, growthCellR, rowBottom, rowTop, rowCY, hovered);
            }

            // Difficulty band cells (mob rows only)
            if (showDiff) {
                drawDifficultyCells(ps, buffer, font, i, entry,
                    diffMinCellL, diffMinCellR, diffMaxCellL, diffMaxCellR,
                    rowBottom, rowTop, rowCY, hovered);
            }

            drawConditionCell(ps, buffer, font, i, entry, condCellL, condCellR, rowBottom, rowTop, rowCY, hovered);

            // Weight cell
            boolean weightHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_WEIGHT && hovered.index() == i;
            int weightTint = weightHover ? 0xC0FFCC33 : 0x40FFFFFF;
            drawQuad(ps, buffer, weightCellL + 0.005, rowBottom + 0.005,
                weightCellR - 0.005, rowTop - 0.005, weightTint);
            drawCenteredText(ps, buffer, font, Integer.toString(entry.weight()),
                (weightCellL + weightCellR) / 2.0, rowCY,
                weightHover ? 0xFF000000 : 0xFFFFFFFF);

            // Remove [X]
            if (removeMode) {
                double xCellL = colXR - X_CELL_WIDTH;
                double xCellR = colXR;
                boolean xHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_REMOVE_X && hovered.index() == i;
                int xTint = xHover ? 0xC0FF4040 : 0x80AA2020;
                drawQuad(ps, buffer, xCellL + 0.005, rowBottom + 0.005,
                    xCellR - 0.005, rowTop - 0.005, xTint);
                drawCenteredText(ps, buffer, font, "X",
                    (xCellL + xCellR) / 2.0, rowCY, 0xFFFFFFFF);
            }

            // A waterlogged row looks like its dry block in the icon, so it carries a blue dot at the
            // icon's top-left. Drawn last in the row: on a crowded row (a trapdoor's Off/half cells)
            // the other cells overlap the icon, and the dot has to sit on top of them.
            if (!entry.isMob() && parsed != null && games.brennan.dungeontrain.editor.VariantWaterlog.isWaterlogged(parsed)) {
                drawWaterloggedDot(ps, buffer, nameCellL, rowCY);
            }
        }

        // Span option strip, floating just above the panel.
        if (BlockVariantMenu.spanPopupOpen()) {
            drawSpanPopup(ps, buffer, font, panelW, halfH, hovered);
        }

        // Grow popup, floating just above the panel like the Span strip.
        int growthRow = BlockVariantMenu.growthPopupRow();
        if (growthRow >= 0) {
            BlockState growthState = BlockVariantMenu.parseState(entries.get(growthRow).stateString());
            BlockVariantMenu.SlotPopup slot = growthState == null ? null
                : BlockVariantMenu.slotPopup(entries.get(growthRow), growthState, panelW, halfH);
            if (slot != null && slot.kind() == BlockVariantMenu.CellKind.SLIME_OPTION) {
                games.brennan.dungeontrain.editor.VariantSlime slime = BlockVariantMenu.slime(entries.get(growthRow));
                drawPopupRows(ps, buffer, font, slot.rows(), slot.kind(), hovered,
                    (row, i) -> SlimePopupLayout.isSelected(slime, row, i));
            } else if (slot != null && slot.kind() == BlockVariantMenu.CellKind.SIGN_OPTION) {
                BlockVariantSyncPacket.Entry signEntry = entries.get(growthRow);
                games.brennan.dungeontrain.editor.VariantSign sign = signEntry.signOptions();
                boolean waxed = BlockVariantMenu.signText(signEntry).waxed();
                drawPopupRows(ps, buffer, font, slot.rows(), slot.kind(), hovered,
                    (row, i) -> SignPopupLayout.isSelected(sign, waxed, row, i));
                drawSignToggleIcons(ps, buffer, slot.rows(), icons);
            } else if (slot != null && slot.kind() == BlockVariantMenu.CellKind.BED_COLOUR_OPTION) {
                drawBedColourPopup(ps, buffer, font, slot.rows(),
                    BlockVariantMenu.bedColours(entries.get(growthRow)), hovered);
            } else if (slot != null) {
                drawPopupRows(ps, buffer, font, slot.rows(), slot.kind(), hovered);
            } else if (growthState != null) {
                drawGrowthPopup(ps, buffer, font, entries.get(growthRow), growthState, panelW, halfH, hovered);
            }
        }

        // If popup, floating just above the panel like the Grow popup.
        int condRow = BlockVariantMenu.condPopupRow();
        if (condRow >= 0) {
            BlockVariantSyncPacket.Entry condEntry = entries.get(condRow);
            List<GrowthPopupLayout.Row> condRows = ConditionPopupLayout.rows(condEntry, panelW, halfH);
            drawPopupRows(ps, buffer, font, condRows, BlockVariantMenu.CellKind.COND_OPTION, hovered,
                (row, i) -> ConditionPopupLayout.isSelected(condEntry, row, i));
            // Both modes toggle their offered blocks, so no click removes one outright.
            drawConditionBlockStrip(ps, buffer, font, condRows, ConditionPopupLayout.strip(condEntry),
                false, hovered, icons);
        }

        // OPTIONS popup is drawn last so it shadows the row underneath.
        int popupRow = BlockVariantMenu.rotPopupRowIndex();
        if (popupRow >= 0 && popupRow < n) {
            drawRotationOptionsPopup(ps, buffer, font, popupRow, entries.get(popupRow),
                colActualW, gridTop, halfW, hovered);
        }
    }

    /**
     * The Span popup: the visible sections of {@link SpanPopupLayout}, each a label and its
     * buttons, the cell's current (resolved) choice highlighted in every section.
     */
    private static void drawSpanPopup(PoseStack ps, MultiBufferSource buffer, Font font,
                                      double panelW, double halfH, BlockVariantMenu.Hit hovered) {
        List<SpanPopupLayout.Row> rows = SpanPopupLayout.rows(panelW, halfH);
        double[] r = SpanPopupLayout.rect(rows);
        drawQuad(ps, buffer, r[0], r[2], r[1], r[3], 0xE0202020);
        for (SpanPopupLayout.Row row : rows) {
            double bBot = row.bottom() + 0.02;
            double bTop = row.top() - 0.02;
            double cy = (bBot + bTop) / 2.0;
            drawLeftText(ps, buffer, font, row.label(), row.left() + SpanPopupLayout.PAD + 0.03, cy, 0xFFCCCCCC);
            for (int i = 0; i < row.buttons().length; i++) {
                double bL = row.buttonLeft(i);
                double bR = bL + row.buttonWidth();
                boolean selected = i == row.selected();
                boolean hover = hovered.kind() == BlockVariantMenu.CellKind.SPAN_OPTION
                    && hovered.secondary() == SpanPopupLayout.encode(row.section(), i);
                int tint = selected
                    ? (hover ? 0xC0D98CFF : 0x808A4FB3)
                    : (hover ? 0x60AAAAAA : 0x30777777);
                drawQuad(ps, buffer, bL + 0.005, bBot, bR - 0.005, bTop, tint);
                drawCenteredText(ps, buffer, font, row.buttons()[i], (bL + bR) / 2.0, cy,
                    selected || hover ? 0xFFFFFFFF : 0xFFAAAAAA);
            }
        }
    }

    /**
     * The Grow pill: "Grow" when off, the column range (e.g. {@code ↓2-5}) in green when on, lit
     * while its popup is open.
     */
    private static void drawGrowthCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                       int rowIndex, BlockVariantSyncPacket.Entry entry, BlockState parsed,
                                       double cellL, double cellR,
                                       double rowBottom, double rowTop, double rowCY,
                                       BlockVariantMenu.Hit hovered) {
        VariantGrowth growth = VariantGrowth.fromInt(entry.growth());
        boolean hover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_GROWTH && hovered.index() == rowIndex;
        boolean open = BlockVariantMenu.growthPopupRow() == rowIndex;
        int tint = growth.on()
            ? (hover || open ? 0xC055CC66 : 0x80338844)
            : (hover || open ? 0x60AAAAAA : 0x30777777);
        drawQuad(ps, buffer, cellL + 0.01, rowBottom + 0.02, cellR - 0.01, rowTop - 0.02, tint);
        drawCenteredText(ps, buffer, font, GrowthPopupLayout.shortLabel(growth, parsed),
            (cellL + cellR) / 2.0, rowCY, growth.on() || hover ? 0xFFFFFFFF : 0xFF888888);
    }

    /**
     * The If popup's block list: one icon per value, left to right, in the slots
     * {@link #drawPopupRows} already tinted. Hovering a slot shows the ✕ that clicking it does.
     * Air (an empty-hand value) has no item, so it reads as a dash.
     */
    private static void drawConditionBlockStrip(PoseStack ps, MultiBufferSource buffer, Font font,
                                                List<GrowthPopupLayout.Row> rows,
                                                List<net.minecraft.resources.ResourceLocation> blocks,
                                                boolean clickRemoves,
                                                BlockVariantMenu.Hit hovered, @Nullable PanelIconBatch icons) {
        for (GrowthPopupLayout.Row row : rows) {
            if (row.section() != ConditionPopupLayout.SECTION_BLOCKS) continue;
            double cy = (row.bottom() + row.top()) / 2.0;
            for (int i = 0; i < blocks.size(); i++) {
                double bL = row.buttonLeft(i);
                double bR = bL + row.buttonWidth();
                boolean hover = hovered.kind() == BlockVariantMenu.CellKind.COND_OPTION
                    && hovered.secondary() == GrowthPopupLayout.encode(row.section(), i);
                if (hover && clickRemoves) {
                    drawCenteredText(ps, buffer, font, "✕", (bL + bR) / 2.0, cy, 0xFFFF6060);
                    continue;
                }
                ItemStack stack = conditionIcon(blocks.get(i));
                if (stack == null) {
                    drawCenteredText(ps, buffer, font, "∅", (bL + bR) / 2.0, cy, 0xFFFFFFFF);
                    continue;
                }
                double size = Math.min(ICON_SIZE, row.buttonWidth() * 0.8);
                double centerX = (bL + bR) / 2.0;
                if (icons != null) {
                    icons.add(ps, stack, centerX, cy, size);
                    continue;
                }
                Minecraft mc = Minecraft.getInstance();
                ps.pushPose();
                ps.translate(centerX, cy, 0.002);
                ps.scale((float) size, (float) size, (float) size);
                mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.GUI, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, ps, buffer, mc.level, 0);
                ps.popPose();
            }
        }
    }

    /** The Sign popup's icon row: the honeycomb (wax) and book-and-quill (edit text) over their buttons. */
    private static void drawSignToggleIcons(PoseStack ps, MultiBufferSource buffer,
                                            List<GrowthPopupLayout.Row> rows, @Nullable PanelIconBatch icons) {
        for (GrowthPopupLayout.Row row : rows) {
            if (row.section() != SignPopupLayout.SECTION_TOGGLES) continue;
            double cy = (row.bottom() + row.top()) / 2.0;
            drawPopupIcon(ps, buffer, row, SignPopupLayout.TOGGLE_WAX, new ItemStack(Items.HONEYCOMB), cy, icons);
            drawPopupIcon(ps, buffer, row, SignPopupLayout.TOGGLE_EDIT, new ItemStack(Items.WRITABLE_BOOK), cy, icons);
        }
    }

    private static void drawPopupIcon(PoseStack ps, MultiBufferSource buffer, GrowthPopupLayout.Row row, int i,
                                      ItemStack stack, double cy, @Nullable PanelIconBatch icons) {
        double size = Math.min(ICON_SIZE, row.buttonWidth() * 0.8);
        double centerX = row.buttonLeft(i) + row.buttonWidth() / 2.0;
        if (icons != null) {
            icons.add(ps, stack, centerX, cy, size);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ps.pushPose();
        ps.translate(centerX, cy, 0.002);
        ps.scale((float) size, (float) size, (float) size);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.GUI, LightTexture.FULL_BRIGHT,
            OverlayTexture.NO_OVERLAY, ps, buffer, mc.level, 0);
        ps.popPose();
    }

    /** The item a condition value shows as; {@code null} for air. Liquids show their bucket. */
    @Nullable
    private static ItemStack conditionIcon(net.minecraft.resources.ResourceLocation id) {
        net.minecraft.world.level.block.Block block =
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id);
        if (block == null || block == net.minecraft.world.level.block.Blocks.AIR) return null;
        Item item = block.asItem();
        if (item == null || item == Items.AIR) {
            Item bucket = games.brennan.dungeontrain.editor.VariantLiquids.bucketIcon(block.defaultBlockState());
            if (bucket != null) item = bucket;
        }
        return new ItemStack(item == null || item == Items.AIR ? Items.BARRIER : item);
    }

    /**
     * The If pill: "If" in grey when the row always joins the roll, the target and value count in
     * purple when it is gated, red when its group target no longer exists. Lit while its popup is open.
     */
    private static void drawConditionCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                          int rowIndex, BlockVariantSyncPacket.Entry entry,
                                          double cellL, double cellR,
                                          double rowBottom, double rowTop, double rowCY,
                                          BlockVariantMenu.Hit hovered) {
        boolean hover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_COND && hovered.index() == rowIndex;
        boolean open = BlockVariantMenu.condPopupRow() == rowIndex;
        boolean set = ConditionPopupLayout.isSet(entry.condition());
        int tint = !set ? (hover || open ? 0x60AAAAAA : 0x30777777)
            : !entry.conditionLive() ? (hover || open ? 0xC0FF4040 : 0x80AA2020)
            : (hover || open ? 0xC0D98CFF : 0x808A4FB3);
        drawQuad(ps, buffer, cellL + 0.01, rowBottom + 0.02, cellR - 0.01, rowTop - 0.02, tint);
        drawCenteredText(ps, buffer, font, ConditionPopupLayout.shortLabel(entry.condition()),
            (cellL + cellR) / 2.0, rowCY, set || hover ? 0xFFFFFFFF : 0xFF888888);
    }

    /**
     * The pill a painting, candle, flower pot, respawn anchor, white bed or chest row shows in the
     * Grow slot: its key word when off, a short read-out ({@code 2×1}, {@code Rnd}, {@code ×3}, a plant,
     * {@code 1-4}, {@code 3 col}) in green when on, lit while
     * its popup is open — the Grow pill's look.
     */
    private static void drawSlotCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                     int rowIndex, BlockVariantSyncPacket.Entry entry, BlockState parsed,
                                     double cellL, double cellR,
                                     double rowBottom, double rowTop, double rowCY,
                                     BlockVariantMenu.Hit hovered) {
        boolean on;
        String label;
        if (BlockVariantMenu.isWhiteCushionRow(entry)) {
            games.brennan.dungeontrain.editor.VariantBedColours colours = BlockVariantMenu.bedColours(entry);
            on = !colours.isDefault();
            label = BedColourPopupLayout.shortLabel(colours);
        } else if (BlockVariantMenu.isSlimeRow(entry)) {
            games.brennan.dungeontrain.editor.VariantSlime slime = BlockVariantMenu.slime(entry);
            on = !slime.isDefault();
            label = SlimePopupLayout.shortLabel(slime);
        } else if (BlockVariantMenu.isPaintingRow(entry, parsed)) {
            games.brennan.dungeontrain.editor.VariantPainting painting = BlockVariantMenu.painting(entry);
            on = painting.on();
            label = PaintingPopupLayout.shortLabel(painting);
        } else if (BlockVariantMenu.isCandleRow(entry, parsed)) {
            games.brennan.dungeontrain.editor.VariantCandles candles = BlockVariantMenu.candles(entry);
            on = !candles.isDefault();
            label = CandlePopupLayout.shortLabel(candles);
        } else if (BlockVariantMenu.isAnchorRow(entry, parsed)) {
            games.brennan.dungeontrain.editor.VariantCharges charges = BlockVariantMenu.charges(entry);
            on = !charges.isDefault();
            label = ChargePopupLayout.shortLabel(charges);
        } else if (BlockVariantMenu.isWhiteBedRow(entry, parsed)) {
            games.brennan.dungeontrain.editor.VariantBedColours colours = BlockVariantMenu.bedColours(entry);
            on = !colours.isDefault();
            label = BedColourPopupLayout.shortLabel(colours);
        } else if (BlockVariantMenu.isSignRow(entry, parsed)) {
            games.brennan.dungeontrain.editor.VariantSign sign = entry.signOptions();
            on = !sign.isDefault();
            label = SignPopupLayout.shortLabel(sign);
        } else if (BlockVariantMenu.isTrapRow(entry, parsed)) {
            on = entry.trapped() > 0;
            label = on ? MenuLang.t("block_variant.trap_pct", entry.trapped()) : MenuLang.t("block_variant.trap");
        } else {
            games.brennan.dungeontrain.editor.VariantPot pot = BlockVariantMenu.pot(entry);
            on = pot.on();
            label = PotPopupLayout.shortLabel(pot);
        }
        boolean hover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_GROWTH && hovered.index() == rowIndex;
        boolean open = BlockVariantMenu.growthPopupRow() == rowIndex;
        int tint = on
            ? (hover || open ? 0xC055CC66 : 0x80338844)
            : (hover || open ? 0x60AAAAAA : 0x30777777);
        drawQuad(ps, buffer, cellL + 0.01, rowBottom + 0.02, cellR - 0.01, rowTop - 0.02, tint);
        drawCenteredText(ps, buffer, font, label,
            (cellL + cellR) / 2.0, rowCY, on || hover ? 0xFFFFFFFF : 0xFF888888);
    }

    /**
     * The Colours popup: {@link #drawPopupRows}' tinted buttons (lit = enabled) with each dye's
     * swatch inset over its button and a tick on the enabled ones.
     */
    private static void drawBedColourPopup(PoseStack ps, MultiBufferSource buffer, Font font,
                                           List<GrowthPopupLayout.Row> rows,
                                           games.brennan.dungeontrain.editor.VariantBedColours colours,
                                           BlockVariantMenu.Hit hovered) {
        drawPopupRows(ps, buffer, font, rows, BlockVariantMenu.CellKind.BED_COLOUR_OPTION, hovered,
            (row, i) -> BedColourPopupLayout.isSelected(colours, row, i));
        for (GrowthPopupLayout.Row row : rows) {
            double bBot = row.bottom() + 0.04;
            double bTop = row.top() - 0.04;
            double cy = (bBot + bTop) / 2.0;
            for (int i = 0; i < row.buttons().length; i++) {
                double bL = row.buttonLeft(i) + 0.025;
                double bR = row.buttonLeft(i) + row.buttonWidth() - 0.025;
                if (BedColourPopupLayout.isStageSection(row.section())) {
                    // Stage colour: the editor stage's own accent when one is in scope, numbered either way.
                    net.minecraft.world.item.DyeColor stage = BedColourPopupLayout.stageColour(i);
                    int fill = stage == null ? 0xFF555555 : BedColourPopupLayout.swatchColour(stage);
                    int ink = stage == null ? 0xFFFFFFFF : BedColourPopupLayout.tickColour(stage);
                    drawQuad(ps, buffer, bL, bBot, bR, bTop, fill);
                    drawCenteredText(ps, buffer, font, (colours.hasStage(i) ? "✔ " : "") + (i + 1),
                        (bL + bR) / 2.0, cy, ink);
                    continue;
                }
                net.minecraft.world.item.DyeColor dye = BedColourPopupLayout.colour(row.section(), i);
                drawQuad(ps, buffer, bL, bBot, bR, bTop, BedColourPopupLayout.swatchColour(dye));
                if (colours.has(dye)) {
                    drawCenteredText(ps, buffer, font, "✔", (bL + bR) / 2.0, cy, BedColourPopupLayout.tickColour(dye));
                }
            }
        }
    }

    /** The Grow popup: the visible sections of {@link GrowthPopupLayout} for one row. */
    private static void drawGrowthPopup(PoseStack ps, MultiBufferSource buffer, Font font,
                                        BlockVariantSyncPacket.Entry entry, BlockState state,
                                        double panelW, double halfH, BlockVariantMenu.Hit hovered) {
        drawPopupRows(ps, buffer, font,
            GrowthPopupLayout.rows(VariantGrowth.fromInt(entry.growth()), state, panelW, halfH),
            BlockVariantMenu.CellKind.GROWTH_OPTION, hovered);
    }

    /**
     * A Grow-style popup: labelled rows of toggle buttons, single number cells (Grow Min / Max) or
     * the painting popup's {@code − n +} choice steppers, above the panel.
     */
    private static void drawPopupRows(PoseStack ps, MultiBufferSource buffer, Font font,
                                      List<GrowthPopupLayout.Row> rows, BlockVariantMenu.CellKind optionKind,
                                      BlockVariantMenu.Hit hovered) {
        drawPopupRows(ps, buffer, font, rows, optionKind, hovered, (row, i) -> i == row.selected());
    }

    /** {@link #drawPopupRows} with the lit buttons decided by {@code isSelected} — for multi-select rows. */
    private static void drawPopupRows(PoseStack ps, MultiBufferSource buffer, Font font,
                                      List<GrowthPopupLayout.Row> rows, BlockVariantMenu.CellKind optionKind,
                                      BlockVariantMenu.Hit hovered,
                                      java.util.function.BiPredicate<GrowthPopupLayout.Row, Integer> isSelected) {
        double[] r = GrowthPopupLayout.rect(rows);
        drawQuad(ps, buffer, r[0], r[2], r[1], r[3], 0xE0202020);
        for (GrowthPopupLayout.Row row : rows) {
            double bBot = row.bottom() + 0.02;
            double bTop = row.top() - 0.02;
            double cy = (bBot + bTop) / 2.0;
            drawLeftText(ps, buffer, font, row.label(), row.left() + GrowthPopupLayout.PAD + 0.03, cy, 0xFFCCCCCC);
            // The If popup's block strip is a row of icon buttons, never a − n + stepper.
            boolean stepper = row.selected() < 0
                && !(optionKind == BlockVariantMenu.CellKind.COND_OPTION
                    && row.section() != ConditionPopupLayout.SECTION_GROUP);
            for (int i = 0; i < row.buttons().length; i++) {
                double bL = row.buttonLeft(i);
                double bR = bL + row.buttonWidth();
                // The middle of a painting − n + stepper is a read-out, not a button. A lone
                // number cell (Grow Min / Max) is a button: it is the number itself.
                boolean value = stepper && row.buttons().length == 3 && i == PaintingPopupLayout.STEPPER_VALUE;
                boolean selected = isSelected.test(row, i);
                boolean hover = !value && hovered.kind() == optionKind
                    && hovered.secondary() == GrowthPopupLayout.encode(row.section(), i);
                int tint = value ? 0x00000000
                    : selected ? (hover ? 0xC0D98CFF : 0x808A4FB3)
                    : (hover ? 0x60AAAAAA : 0x30777777);
                if (!value) drawQuad(ps, buffer, bL + 0.005, bBot, bR - 0.005, bTop, tint);
                drawCenteredText(ps, buffer, font, row.buttons()[i], (bL + bR) / 2.0, cy,
                    selected || hover || value ? 0xFFFFFFFF : 0xFFAAAAAA);
            }
        }
    }

    /**
     * Draw the per-row rotation cells: a 3-state mode pill (L/R/O) and a
     * direction cell whose content depends on mode (label / dot / count).
     */
    private static void drawRotationCells(PoseStack ps, MultiBufferSource buffer, Font font,
                                          int rowIndex, BlockVariantSyncPacket.Entry entry,
                                          double modeL, double modeR, double dirsL, double dirsR,
                                          double rowBottom, double rowTop, double rowCY,
                                          BlockVariantMenu.Hit hovered, boolean showDirs) {
        VariantRotation.Mode mode = decodeMode(entry.rotMode());
        int dirMask = entry.rotDirMask() & VariantRotation.ALL_SLOTS_MASK;

        boolean modeHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_ROT_MODE && hovered.index() == rowIndex;
        boolean dirsHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_ROT_DIRS && hovered.index() == rowIndex;

        // Mode pill — three mini-segments, the active one highlighted.
        double pillBot = rowBottom + 0.02;
        double pillTop = rowTop - 0.02;
        double segW = (modeR - modeL - 0.02) / 3.0;
        for (int seg = 0; seg < 3; seg++) {
            double sL = modeL + 0.01 + seg * segW;
            double sR = sL + segW - 0.005;
            boolean active = seg == mode.ordinal();
            int tint;
            if (active) {
                // Warm/cool/accent depending on mode, brighter on hover.
                tint = switch (seg) {
                    case 0 -> modeHover ? 0xC0FFAA55 : 0x80CC7733; // LOCK orange
                    case 1 -> modeHover ? 0xC066AAFF : 0x8033679B; // RANDOM blue
                    default -> modeHover ? 0xC0AA66FF : 0x80663399; // OPTIONS purple
                };
            } else {
                tint = modeHover ? 0x60AAAAAA : 0x30777777;
            }
            drawQuad(ps, buffer, sL, pillBot, sR, pillTop, tint);
            String label = switch (seg) {
                case 0 -> MenuLang.t("block_variant.mode_lock");
                case 1 -> MenuLang.t("block_variant.mode_random");
                default -> MenuLang.t("block_variant.mode_options");
            };
            drawCenteredText(ps, buffer, font, label,
                (sL + sR) / 2.0, rowCY,
                active ? 0xFFFFFFFF : 0xFF888888);
        }

        // Direction cell — hidden entirely when mode is RANDOM (no
        // per-direction concept, so the cell would just take space).
        if (!showDirs) return;
        int dirsTint = dirsHover ? 0xC0FFCC33 : 0x40FFFFFF;
        drawQuad(ps, buffer, dirsL + 0.005, rowBottom + 0.005,
            dirsR - 0.005, rowTop - 0.005, dirsTint);
        BlockState parsed = BlockVariantMenu.parseState(entry.stateString());
        String dirsLabel = switch (mode) {
            case LOCK -> dirMask == 0 || parsed == null
                ? "?" : RotationApplier.slotLabel(parsed, Integer.numberOfTrailingZeros(dirMask));
            case OPTIONS -> Integer.bitCount(dirMask) + "/"
                + (parsed == null ? 6 : RotationApplier.slotCount(parsed));
            default -> "";
        };
        drawCenteredText(ps, buffer, font, dirsLabel,
            (dirsL + dirsR) / 2.0, rowCY,
            dirsHover ? 0xFF000000 : 0xFFFFFFFF);
    }

    /**
     * Floating popup anchored above the row's direction cell — the
     * {@link RotationPopupLayout} grid of direction toggle buttons used in
     * OPTIONS mode (3×2 faces, or a 3×3 compass rose for heads / banners /
     * signs). Buttons reflect selection state and only toggle directions
     * valid for this block's rotation property.
     */
    private static void drawRotationOptionsPopup(PoseStack ps, MultiBufferSource buffer, Font font,
                                                 int rowIndex, BlockVariantSyncPacket.Entry entry,
                                                 double colActualW, double gridTop, double halfW,
                                                 BlockVariantMenu.Hit hovered) {
        BlockState parsed = BlockVariantMenu.parseState(entry.stateString());
        if (parsed == null) return;
        int validMask = RotationApplier.validDirMask(parsed);
        int dirMask = entry.rotDirMask() & VariantRotation.ALL_SLOTS_MASK;

        int[][] grid = RotationPopupLayout.grid(parsed);
        double[] popup = RotationPopupLayout.bounds(grid, rowIndex, colActualW, gridTop, halfW);

        // Backdrop
        drawQuad(ps, buffer, popup[0], popup[1], popup[2], popup[3], 0xE0202020);

        for (int gy = 0; gy < grid.length; gy++) {
            for (int gx = 0; gx < grid[gy].length; gx++) {
                int slot = grid[gy][gx];
                if (slot < 0) continue;
                int bit = 1 << slot;
                boolean valid = (validMask & bit) != 0;
                boolean selected = (dirMask & bit) != 0;
                boolean btnHover = hovered.kind() == BlockVariantMenu.CellKind.ROT_DIR_OPTION
                    && hovered.index() == rowIndex && hovered.secondary() == slot;

                double[] b = RotationPopupLayout.button(popup, gx, gy);
                double bL = b[0], bBot = b[1], bR = b[2], bTop = b[3];

                int tint;
                if (!valid) {
                    tint = 0x40404040;
                } else if (selected) {
                    tint = btnHover ? 0xD066FF99 : 0xA033CC66;
                } else {
                    tint = btnHover ? 0xC0AAAAAA : 0x60777777;
                }
                drawQuad(ps, buffer, bL, bBot, bR, bTop, tint);
                int textColour = valid ? 0xFFFFFFFF : 0xFF666666;
                drawCenteredText(ps, buffer, font, RotationApplier.slotLabel(parsed, slot),
                    (bL + bR) / 2.0, (bTop + bBot) / 2.0, textColour);
            }
        }
    }

    /**
     * Draw the per-row half-mode pill — T/R/B (Top / Random / Bottom) for
     * blocks with SLAB_TYPE or HALF. Distinct tints from the rotation pill
     * (amber/blue/teal) so the two read as separate controls when both are
     * shown on stairs / trapdoors.
     */
    private static void drawHalfModeCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                         int rowIndex, BlockVariantSyncPacket.Entry entry,
                                         double cellL, double cellR,
                                         double rowBottom, double rowTop, double rowCY,
                                         BlockVariantMenu.Hit hovered) {
        games.brennan.dungeontrain.editor.VariantHalf.Mode mode = decodeHalfMode(entry.halfMode());
        boolean modeHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_HALF_MODE && hovered.index() == rowIndex;

        double pillBot = rowBottom + 0.02;
        double pillTop = rowTop - 0.02;
        double segW = (cellR - cellL - 0.02) / 3.0;
        for (int seg = 0; seg < 3; seg++) {
            double sL = cellL + 0.01 + seg * segW;
            double sR = sL + segW - 0.005;
            boolean active = seg == mode.ordinal();
            int tint;
            if (active) {
                tint = switch (seg) {
                    case 0 -> modeHover ? 0xC0FFCC55 : 0x80CC9933; // TOP amber
                    case 1 -> modeHover ? 0xC066AAFF : 0x8033679B; // RANDOM blue (shared with rotation R)
                    default -> modeHover ? 0xC066CCAA : 0x80339977; // BOTTOM teal
                };
            } else {
                tint = modeHover ? 0x60AAAAAA : 0x30777777;
            }
            drawQuad(ps, buffer, sL, pillBot, sR, pillTop, tint);
            String label = switch (seg) {
                case 0 -> MenuLang.t("block_variant.plane_top");
                case 1 -> MenuLang.t("block_variant.plane_random");
                default -> MenuLang.t("block_variant.plane_bottom");
            };
            drawCenteredText(ps, buffer, font, label,
                (sL + sR) / 2.0, rowCY,
                active ? 0xFFFFFFFF : 0xFF888888);
        }
    }

    /**
     * Draw the per-row redstone-toggle pill — On / R / Off (Active / Random /
     * Inactive) for blocks with a signal-driven property (see
     * {@link RedstoneToggle#propertyFor}). Red for active so it reads as
     * "powered", the shared blue for random, grey-teal for inactive.
     */
    private static void drawActiveModeCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                           int rowIndex, BlockVariantSyncPacket.Entry entry,
                                           double cellL, double cellR,
                                           double rowBottom, double rowTop, double rowCY,
                                           BlockVariantMenu.Hit hovered) {
        VariantActive.Mode mode = decodeActiveMode(entry.activeMode());
        boolean modeHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_ACTIVE_MODE && hovered.index() == rowIndex;
        // One cell, the current setting in its colour; a click steps On → R → Off (the input handler).
        int tint = switch (mode) {
            case ACTIVE -> modeHover ? 0xC0FF6655 : 0x80CC3322;   // powered red
            case RANDOM -> modeHover ? 0xC066AAFF : 0x8033679B;   // shared blue
            case INACTIVE -> modeHover ? 0xC099AAAA : 0x80557777; // slate
        };
        drawQuad(ps, buffer, cellL + 0.01, rowBottom + 0.02, cellR - 0.01, rowTop - 0.02, tint);
        String label = switch (mode) {
            case ACTIVE -> MenuLang.t("block_variant.active_on");
            case RANDOM -> MenuLang.t("block_variant.active_random");
            case INACTIVE -> MenuLang.t("block_variant.active_off");
        };
        drawCenteredText(ps, buffer, font, label, (cellL + cellR) / 2.0, rowCY, 0xFFFFFFFF);
    }

    /**
     * Draw a villager row's job-mode pill — J / R / N (Job / Random / Nitwit) — in the Grow slot.
     * Amber for Job (the default), the shared blue for Random, muted green for Nitwit. A click steps
     * J → R → N (the input handler).
     */
    private static void drawVillagerModeCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                             int rowIndex, BlockVariantSyncPacket.Entry entry,
                                             double cellL, double cellR,
                                             double rowBottom, double rowTop, double rowCY,
                                             BlockVariantMenu.Hit hovered) {
        VariantVillager.Mode mode = VariantVillager.Mode.fromOrdinal(entry.villagerMode() & 0xFF);
        boolean hover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_VILLAGER_MODE && hovered.index() == rowIndex;
        int tint = switch (mode) {
            case JOB -> hover ? 0xC0D0A040 : 0x808A6A2B;     // amber
            case RANDOM -> hover ? 0xC066AAFF : 0x8033679B;  // shared blue
            case NITWIT -> hover ? 0xC07FA07F : 0x804D6B4D;  // muted green
        };
        // No inset: the pill fills its whole cell.
        drawQuad(ps, buffer, cellL, rowBottom, cellR, rowTop, tint);
        String label = switch (mode) {
            case JOB -> MenuLang.t("block_variant.villager_job");
            case RANDOM -> MenuLang.t("block_variant.villager_random");
            case NITWIT -> MenuLang.t("block_variant.villager_nitwit");
        };
        drawCenteredText(ps, buffer, font, label, (cellL + cellR) / 2.0, rowCY, 0xFFFFFFFF);
    }

    /** Draw a player mob row's Edit pill in the Grow slot; a click opens the player mob screen. */
    private static void drawPlayerMobEditCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                              int rowIndex, double cellL, double cellR,
                                              double rowBottom, double rowTop, double rowCY,
                                              BlockVariantMenu.Hit hovered) {
        boolean hover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_PLAYER_MOB_EDIT && hovered.index() == rowIndex;
        drawQuad(ps, buffer, cellL, rowBottom, cellR, rowTop, hover ? 0xC066AAFF : 0x8033679B);
        drawCenteredText(ps, buffer, font, MenuLang.t("block_variant.player_mob_edit"),
            (cellL + cellR) / 2.0, rowCY, 0xFFFFFFFF);
    }

    /**
     * Which of {@code segs} equal segments of a pill spanning {@code [cellL, cellR]} the x
     * coordinate {@code hitX} falls in — shared by the connect and arms pills here and in
     * {@link BlockVariantMenuRaycast}, so drawing and clicking agree.
     */
    static int segmentAt(double hitX, double cellL, double cellR, int segs) {
        double segW = (cellR - cellL - 2 * CONNECT_PILL_INSET) / segs;
        int seg = (int) Math.floor((hitX - cellL - CONNECT_PILL_INSET) / segW);
        return Math.max(0, Math.min(segs - 1, seg));
    }

    /**
     * Draw the three-segment connect-mode pill {@code [Def][Auto][Lock]} for fences, walls and
     * panes (see {@link VariantConnect.Mode}). Each segment selects its mode directly. Slate for
     * Default, blue for Auto, amber for Lock.
     */
    private static void drawConnectCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                        int rowIndex, BlockVariantSyncPacket.Entry entry,
                                        double cellL, double cellR,
                                        double rowBottom, double rowTop, double rowCY,
                                        BlockVariantMenu.Hit hovered) {
        VariantConnect.Mode mode = VariantConnect.Mode.fromOrdinal(entry.connectMode() & 0xFF);
        VariantConnect.Mode[] modes = VariantConnect.Mode.values();
        double pillBot = rowBottom + 0.02;
        double pillTop = rowTop - 0.02;
        double segW = (cellR - cellL - 2 * CONNECT_PILL_INSET) / modes.length;
        for (int seg = 0; seg < modes.length; seg++) {
            double sL = cellL + CONNECT_PILL_INSET + seg * segW;
            double sR = sL + segW - 0.005;
            boolean selected = seg == mode.ordinal();
            boolean hover = hovered.index() == rowIndex
                && hovered.kind() == BlockVariantMenu.CONNECT_SEGMENTS[seg];
            int tint;
            if (selected) {
                tint = switch (modes[seg]) {
                    case AUTO -> hover ? 0xC066AAFF : 0x8033679B; // blue (joins itself)
                    case LOCK -> hover ? 0xC0FFBB55 : 0x80B07A22; // amber (held)
                    default -> hover ? 0xC099AAAA : 0x80557777;   // slate (as captured)
                };
            } else {
                tint = hover ? 0x60AAAAAA : 0x30777777;
            }
            drawQuad(ps, buffer, sL, pillBot, sR, pillTop, tint);
            String label = switch (modes[seg]) {
                case AUTO -> MenuLang.t("block_variant.connect_auto");
                case LOCK -> MenuLang.t("block_variant.connect_lock");
                default -> MenuLang.t("block_variant.connect_default");
            };
            drawCenteredText(ps, buffer, font, label, (sL + sR) / 2.0, rowCY,
                selected ? 0xFFFFFFFF : 0xFF888888);
        }
    }

    /**
     * Draw a Lock row's four arm toggles {@code [N][E][S][W]}: green when that arm is locked out,
     * dim when it is locked in. Each segment flips its own arm.
     */
    private static void drawArmsCell(PoseStack ps, MultiBufferSource buffer, Font font,
                                     int rowIndex, int arms,
                                     double cellL, double cellR,
                                     double rowBottom, double rowTop, double rowCY,
                                     BlockVariantMenu.Hit hovered) {
        int segs = VariantConnect.ARM_BITS.length;
        double pillBot = rowBottom + 0.02;
        double pillTop = rowTop - 0.02;
        double segW = (cellR - cellL - 2 * CONNECT_PILL_INSET) / segs;
        for (int seg = 0; seg < segs; seg++) {
            double sL = cellL + CONNECT_PILL_INSET + seg * segW;
            double sR = sL + segW - 0.005;
            boolean out = (arms & VariantConnect.ARM_BITS[seg]) != 0;
            boolean hover = hovered.index() == rowIndex && hovered.kind() == BlockVariantMenu.ARM_SEGMENTS[seg];
            int tint = out
                ? (hover ? 0xC066DD77 : 0x80339944)
                : (hover ? 0x60AAAAAA : 0x30777777);
            drawQuad(ps, buffer, sL, pillBot, sR, pillTop, tint);
            String label = switch (seg) {
                case 0 -> MenuLang.t("block_variant.connect_north");
                case 1 -> MenuLang.t("block_variant.connect_east");
                case 2 -> MenuLang.t("block_variant.connect_south");
                default -> MenuLang.t("block_variant.connect_west");
            };
            drawCenteredText(ps, buffer, font, label, (sL + sR) / 2.0, rowCY,
                out ? 0xFFFFFFFF : 0xFF888888);
        }
    }

    /**
     * Draw a mob row's difficulty band: two cells {@code [min][max]} giving the
     * inclusive difficulty-tier range the egg may spawn in. {@code max} renders
     * {@code "all"} for the unbounded sentinel ({@code maxDiff < 0}). Purple
     * tint marks them as the difficulty control, distinct from the white weight
     * cell to their right. Click bumps up; shift-click bumps down (max wraps
     * {@code 0 → all}).
     */
    private static void drawDifficultyCells(PoseStack ps, MultiBufferSource buffer, Font font,
                                            int rowIndex, BlockVariantSyncPacket.Entry entry,
                                            double minL, double minR, double maxL, double maxR,
                                            double rowBottom, double rowTop, double rowCY,
                                            BlockVariantMenu.Hit hovered) {
        boolean minHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_DIFF_MIN && hovered.index() == rowIndex;
        boolean maxHover = hovered.kind() == BlockVariantMenu.CellKind.ENTRY_DIFF_MAX && hovered.index() == rowIndex;
        drawQuad(ps, buffer, minL + 0.005, rowBottom + 0.005, minR - 0.005, rowTop - 0.005,
            minHover ? 0xC0B266FF : 0x40663399);
        drawCenteredText(ps, buffer, font, Integer.toString(entry.minDiff()),
            (minL + minR) / 2.0, rowCY, minHover ? 0xFF000000 : 0xFFE39DFF);
        String maxLabel = entry.maxDiff() < 0 ? MenuLang.t("stages.all") : Integer.toString(entry.maxDiff());
        drawQuad(ps, buffer, maxL + 0.005, rowBottom + 0.005, maxR - 0.005, rowTop - 0.005,
            maxHover ? 0xC0B266FF : 0x40663399);
        drawCenteredText(ps, buffer, font, maxLabel,
            (maxL + maxR) / 2.0, rowCY, maxHover ? 0xFF000000 : 0xFFE39DFF);
    }

    /** Decode wire byte → mode enum, defaulting to RANDOM on out-of-range. */
    static VariantRotation.Mode decodeMode(byte raw) {
        int ord = raw & 0xFF;
        VariantRotation.Mode[] values = VariantRotation.Mode.values();
        if (ord < 0 || ord >= values.length) return VariantRotation.Mode.RANDOM;
        return values[ord];
    }

    /** Decode wire byte → half mode enum, defaulting to RANDOM on out-of-range. */
    static games.brennan.dungeontrain.editor.VariantHalf.Mode decodeHalfMode(byte raw) {
        int ord = raw & 0xFF;
        games.brennan.dungeontrain.editor.VariantHalf.Mode[] values =
            games.brennan.dungeontrain.editor.VariantHalf.Mode.values();
        if (ord < 0 || ord >= values.length) return games.brennan.dungeontrain.editor.VariantHalf.Mode.RANDOM;
        return values[ord];
    }

    /** Decode wire byte → active mode enum, defaulting to INACTIVE on out-of-range. */
    static VariantActive.Mode decodeActiveMode(byte raw) {
        int ord = raw & 0xFF;
        VariantActive.Mode[] values = VariantActive.Mode.values();
        if (ord < 0 || ord >= values.length) return VariantActive.Mode.INACTIVE;
        return values[ord];
    }

    private static void drawSearch(PoseStack ps, MultiBufferSource buffer, Font font,
                                   @Nullable PanelIconBatch icons) {
        List<String> filtered = BlockVariantMenu.filteredBlockIds();
        // Cap the rendered list to one column's worth so the panel doesn't
        // explode horizontally when the player hasn't typed yet (vanilla
        // has ~600+ blocks).
        int maxRows = BlockVariantMenu.ROWS_PER_COLUMN * 4;
        int n = Math.min(filtered.size(), maxRows);
        int colCount = Math.max(1, (n + BlockVariantMenu.ROWS_PER_COLUMN - 1) / BlockVariantMenu.ROWS_PER_COLUMN);
        double panelW = Math.max(minPanelWidth(), colCount * COLUMN_WIDTH);
        int displayedRows = Math.min(n, BlockVariantMenu.ROWS_PER_COLUMN);
        if (displayedRows == 0) displayedRows = 1;
        double gridH = displayedRows * ROW_HEIGHT;
        double panelH = HEADER_HEIGHT + TOOLBAR_HEIGHT + gridH;
        double halfW = panelW / 2.0;
        double halfH = panelH / 2.0;
        BlockVariantMenu.Hit hovered = BlockVariantMenu.hovered();

        drawQuad(ps, buffer, -halfW, -halfH, halfW, halfH, 0xC8000000);

        // Header: "< Back" left chip + "Add Block Variant" rest.
        double headerTop = halfH;
        double headerBottom = halfH - HEADER_HEIGHT;
        double headerCY = (headerTop + headerBottom) / 2.0;
        double backCellW = 0.6;
        double backCellL = -halfW;
        double backCellR = backCellL + backCellW;
        boolean backHover = hovered.kind() == BlockVariantMenu.CellKind.SEARCH_BACK;
        int backTint = backHover ? 0xC0FFCC33 : 0x60FFEEBB;
        drawQuad(ps, buffer, backCellL + 0.01, headerBottom + 0.005,
            backCellR - 0.005, headerTop - 0.005, backTint);
        drawCenteredText(ps, buffer, font, MenuLang.t("common.back"),
            (backCellL + backCellR) / 2.0, headerCY,
            backHover ? 0xFF000000 : 0xFFFFFFFF);
        drawQuad(ps, buffer, backCellR + 0.005, headerBottom + 0.005,
            halfW, headerTop - 0.005, 0x40FFEEBB);
        drawCenteredText(ps, buffer, font, MenuLang.t("block_variant.add_title"),
            (backCellR + halfW) / 2.0, headerCY, 0xFFFFEEBB);

        // Search field row
        double searchTop = halfH - HEADER_HEIGHT;
        double searchBottom = searchTop - TOOLBAR_HEIGHT;
        double searchCY = (searchTop + searchBottom) / 2.0;
        boolean searchHover = hovered.kind() == BlockVariantMenu.CellKind.SEARCH_FIELD;
        int searchTint = searchHover ? 0xB033FF99 : 0x60339966;
        drawQuad(ps, buffer, -halfW + 0.02, searchBottom + 0.01,
            halfW - 0.02, searchTop - 0.01, searchTint);
        String shown = MenuLang.t("common.search", BlockVariantMenu.searchBuffer()) + "_";
        drawLeftText(ps, buffer, font, shown, -halfW + 0.06, searchCY, 0xFFFFFFFF);

        double colActualW = panelW / colCount;
        double gridTop = searchBottom;
        for (int i = 0; i < n; i++) {
            int col = i / BlockVariantMenu.ROWS_PER_COLUMN;
            int row = i % BlockVariantMenu.ROWS_PER_COLUMN;
            double colXL = -halfW + col * colActualW;
            double colXR = colXL + colActualW;
            double rowTop = gridTop - row * ROW_HEIGHT;
            double rowBottom = rowTop - ROW_HEIGHT;
            double rowCY = (rowTop + rowBottom) / 2.0;
            boolean isHover = hovered.kind() == BlockVariantMenu.CellKind.SEARCH_RESULT && hovered.index() == i;
            int tint = isHover ? 0xC0FFCC33 : (i % 2 == 0 ? 0x30FFFFFF : 0x18FFFFFF);
            drawQuad(ps, buffer, colXL + 0.01, rowBottom + 0.005,
                colXR - 0.01, rowTop - 0.005, tint);
            int textColour = isHover ? 0xFF000000 : 0xFFFFFFFF;
            drawBlockIcon(ps, buffer, filtered.get(i), colXL, rowCY, icons);
            drawLeftText(ps, buffer, font, filtered.get(i),
                colXL + NAME_TEXT_LEFT_OFFSET, rowCY, textColour);
        }
    }

    /**
     * Strip {@code modid:} prefix and any blockstate properties for the
     * row label — just the path segment fits the narrow name cell. The
     * full state is preserved in the underlying entry; tooltip / search
     * still uses it.
     *
     * <p>Special-case: the empty-placeholder sentinel — the mod's
     * {@code variant_placeholder} block, or its legacy form, any vanilla
     * command-block kind (see {@code CarriageVariantBlocks.isEmptyPlaceholder})
     * — renders as {@code "nothing"} so authors immediately read it as the
     * "leave this position empty / air at spawn time" entry.</p>
     */
    static String shortenStateLabel(String stateString) {
        if (stateString == null) return "";
        if (isNothingSentinel(stateString)) {
            return MenuLang.t("plot.nothing");
        }
        // Drop properties section "[...]"
        int bracket = stateString.indexOf('[');
        String trimmed = bracket >= 0 ? stateString.substring(0, bracket) : stateString;
        int colon = trimmed.indexOf(':');
        return colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
    }

    /** Whether {@code stateString} is the empty-placeholder sentinel the editor reads as "nothing". */
    static boolean isNothingSentinel(String stateString) {
        if (stateString == null) return false;
        int bracket = stateString.indexOf('[');
        String trimmed = bracket >= 0 ? stateString.substring(0, bracket) : stateString;
        return isEmptyPlaceholderId(trimmed);
    }

    /** Id-only twin of {@code CarriageVariantBlocks.isEmptyPlaceholder} — the row is sent a state string, not a state. */
    static boolean isEmptyPlaceholderId(String blockId) {
        return blockId.equals("dungeontrain:variant_placeholder")
            || blockId.equals("minecraft:command_block")
            || blockId.equals("minecraft:chain_command_block")
            || blockId.equals("minecraft:repeating_command_block");
    }

    /**
     * Render a small inventory-style icon for the block at the start of a
     * row. Uses {@link ItemDisplayContext#GUI} so the model gets the same
     * 3-quarter transform vanilla inventory slots use. Skipped for the
     * {@code "nothing"} sentinel — its label already conveys it.
     *
     * <p>Falls back to {@link Items#BARRIER} when the block has no item
     * representation, mirroring the pattern in
     * {@link games.brennan.dungeontrain.client.VariantHoverHudOverlay}.</p>
     */
    static void drawBlockIcon(PoseStack ps, MultiBufferSource buffer, String stateString,
                              double cellLeftX, double rowCY, @Nullable PanelIconBatch icons) {
        if (stateString == null || stateString.isEmpty()) return;
        if (isNothingSentinel(stateString)) return;
        BlockState state = BlockVariantMenu.parseState(stateString);
        if (state == null) return;
        Item item = state.getBlock().asItem();
        // Fast Paintings' block has no item of its own — it is placed with the vanilla painting.
        if (games.brennan.dungeontrain.editor.PaintingPass.isPainting(state)) item = Items.PAINTING;
        // Liquids have no item form at all (WATER.asItem() is AIR), so without
        // this they would every one of them read as the BARRIER fallback. The
        // fluid's own bucket is the icon players already associate with it.
        if (item == null || item == Items.AIR) {
            Item bucket = games.brennan.dungeontrain.editor.VariantLiquids.bucketIcon(state);
            if (bucket != null) item = bucket;
        }
        ItemStack stack = (item == null || item == Items.AIR)
            ? new ItemStack(Items.BARRIER)
            : new ItemStack(item);

        drawIconStack(ps, buffer, stack, cellLeftX, rowCY, icons);
    }

    /** Shared tail of the two icon helpers: batch it in screen-space, draw it in the world. */
    private static void drawIconStack(PoseStack ps, MultiBufferSource buffer, ItemStack stack,
                                      double cellLeftX, double rowCY, @Nullable PanelIconBatch icons) {
        double centerX = cellLeftX + ICON_LEFT_PAD + ICON_SIZE / 2.0;
        if (icons != null) {
            icons.add(ps, stack, centerX, rowCY, ICON_SIZE);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ItemRenderer itemRenderer = mc.getItemRenderer();
        ps.pushPose();
        ps.translate(centerX, rowCY, 0.002);
        ps.scale((float) ICON_SIZE, (float) ICON_SIZE, (float) ICON_SIZE);
        itemRenderer.renderStatic(
            stack,
            ItemDisplayContext.GUI,
            LightTexture.FULL_BRIGHT,
            OverlayTexture.NO_OVERLAY,
            ps,
            buffer,
            mc.level,
            0
        );
        ps.popPose();
    }

    /**
     * Render a spawn-egg icon for a mob-variant row. Looks up the matching
     * {@code <namespace>:<entity>_spawn_egg} item; falls back to BARRIER
     * when the entity has no spawn egg (e.g. {@code minecraft:player}).
     */
    static void drawMobIcon(PoseStack ps, MultiBufferSource buffer, String entityId,
                            double cellLeftX, double rowCY, @Nullable PanelIconBatch icons) {
        if (entityId == null || entityId.isEmpty()) return;
        ItemStack stack = mobIconStack(entityId);
        drawIconStack(ps, buffer, stack, cellLeftX, rowCY, icons);
    }


    /**
     * A cushion row's icon: the cushion item of its colour, or a Stage Cushion when the row takes
     * only stage colours.
     */
    private static ItemStack cushionIconStack(BlockVariantSyncPacket.Entry entry) {
        games.brennan.dungeontrain.editor.VariantBedColours colours = BlockVariantMenu.bedColours(entry);
        if (BlockVariantMenu.isWhiteCushionRow(entry) && colours.colours().isEmpty()) {
            return new ItemStack(colours.hasStage(0)
                ? games.brennan.dungeontrain.registry.ModItems.STAGE_CUSHION_PRIMARY.get()
                : games.brennan.dungeontrain.registry.ModItems.STAGE_CUSHION_SECONDARY.get());
        }
        Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
            games.brennan.dungeontrain.editor.VariantCushions.itemId(BlockVariantMenu.cushionColour(entry)));
        return new ItemStack(item == null || item == Items.AIR ? Items.BARRIER : item);
    }

    /** Resolve the spawn-egg ItemStack for a given entity id; BARRIER fallback. */
    private static ItemStack mobIconStack(String entityId) {
        net.minecraft.resources.ResourceLocation eid =
            net.minecraft.resources.ResourceLocation.tryParse(entityId);
        if (eid == null) return new ItemStack(Items.BARRIER);
        net.minecraft.resources.ResourceLocation eggId =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                eid.getNamespace(), eid.getPath() + "_spawn_egg");
        Item eggItem = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(eggId);
        if (eggItem != null && eggItem != Items.AIR) return new ItemStack(eggItem);
        // No spawn egg (e.g. armor_stand, item_frame) — try the entity's own
        // item id so decorative entities show a sensible icon, not a barrier.
        Item selfItem = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(eid);
        if (selfItem != null && selfItem != Items.AIR) return new ItemStack(selfItem);
        return new ItemStack(Items.BARRIER);
    }

    /**
     * Row label for a mob entry — strip the {@code minecraft:} prefix when
     * present so the path fits the narrow name cell, and append " (mob)" so
     * the row reads distinctly from a similarly-named block.
     */
    static String mobLabel(String entityId) {
        if (entityId == null || entityId.isEmpty()) return MenuLang.t("block_variant.mob_suffix");
        int colon = entityId.indexOf(':');
        String path = colon >= 0 ? entityId.substring(colon + 1) : entityId;
        return path + " " + MenuLang.t("block_variant.mob_suffix");
    }

    /**
     * Entity id path without the namespace and without the "(mob)" suffix — for
     * decorative entities (armor stands, item frames) that read oddly as a mob.
     */
    static String entityPathLabel(String entityId) {
        if (entityId == null || entityId.isEmpty()) return "";
        int colon = entityId.indexOf(':');
        return colon >= 0 ? entityId.substring(colon + 1) : entityId;
    }

    static void drawCenteredText(PoseStack ps, MultiBufferSource buffer, Font font,
                                 String text, double worldX, double worldY, int colour) {
        ps.pushPose();
        ps.translate(worldX, worldY, 0.001f);
        float scale = (float) TEXT_SCALE;
        ps.scale(scale, -scale, scale);
        int textWidth = font.width(text);
        float x = -textWidth / 2f;
        float y = -font.lineHeight / 2f;
        Matrix4f mat = ps.last().pose();
        font.drawInBatch(text, x, y, colour, false, mat, buffer,
            Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    /** Space kept clear on each toolbar label so a shrunk label still reads as inside its cell. */
    static final double TOOLBAR_LABEL_PAD = 0.06;

    /**
     * {@link #drawCenteredText}, scaled down (never up) so the label fits {@code maxWorldWidth}.
     * Toolbar cells share the panel width equally, and several of their labels are translated.
     */
    static void drawCenteredTextFit(PoseStack ps, MultiBufferSource buffer, Font font,
                                    String text, double worldX, double worldY, int colour,
                                    double maxWorldWidth) {
        int textWidth = font.width(text);
        double full = textWidth * TEXT_SCALE;
        float scale = (float) (full > maxWorldWidth && maxWorldWidth > 0
            ? TEXT_SCALE * (maxWorldWidth / full) : TEXT_SCALE);
        ps.pushPose();
        ps.translate(worldX, worldY, 0.001f);
        ps.scale(scale, -scale, scale);
        float x = -textWidth / 2f;
        float y = -font.lineHeight / 2f;
        Matrix4f mat = ps.last().pose();
        font.drawInBatch(text, x, y, colour, false, mat, buffer,
            Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    static void drawLeftText(PoseStack ps, MultiBufferSource buffer, Font font,
                             String text, double worldX, double worldY, int colour) {
        ps.pushPose();
        ps.translate(worldX, worldY, 0.001f);
        float scale = (float) TEXT_SCALE;
        ps.scale(scale, -scale, scale);
        float y = -font.lineHeight / 2f;
        Matrix4f mat = ps.last().pose();
        font.drawInBatch(text, 0, y, colour, false, mat, buffer,
            Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    /** Water blue, opaque. */
    private static final int WATERLOGGED_DOT = 0xFF3F76E4;

    /** How wide the waterlogged dot is, in panel units. */
    private static final double WATERLOGGED_DOT_SIZE = 0.06;

    /**
     * The waterlogged mark: a small blue square at the top-left corner of a row's icon. It sits
     * mostly in the gap left of the icon, because the icons are drawn after the panel's quads and
     * would cover anything placed inside them.
     */
    static void drawWaterloggedDot(PoseStack ps, MultiBufferSource buffer, double cellLeftX, double rowCY) {
        double left = cellLeftX + ICON_LEFT_PAD - WATERLOGGED_DOT_SIZE * 0.6;
        double top = rowCY + ICON_SIZE / 2.0;
        drawQuad(ps, buffer, left, top - WATERLOGGED_DOT_SIZE, left + WATERLOGGED_DOT_SIZE, top, WATERLOGGED_DOT);
    }

    static void drawQuad(PoseStack ps, MultiBufferSource buffer,
                         double x1, double y1, double x2, double y2, int argb) {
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

    /** True for a group-reference row that pins a facing. */
    private static boolean isPinnedRef(BlockVariantSyncPacket.Entry entry) {
        return entry.isGroupRef()
            && !new VariantRotation(decodeMode(entry.rotMode()), entry.rotDirMask() & 0xFF).isDefault();
    }

    /** {@link #drawBlockIcon}'s layout, drawn from the block model so its facing shows. */
    private static void drawTurnedBlockIcon(PoseStack ps, MultiBufferSource buffer, BlockState state,
                                            double cellLeftX, double rowCY, @Nullable PanelIconBatch icons) {
        double centerX = cellLeftX + ICON_LEFT_PAD + ICON_SIZE / 2.0;
        if (icons != null) {
            icons.addBlock(ps, state, centerX, rowCY, ICON_SIZE);
            return;
        }
        games.brennan.dungeontrain.client.menu.BlockStateIcon.drawWorld(ps, buffer, state, centerX, rowCY, ICON_SIZE);
    }

    /** The facing a group-reference row pins, or "" when it pins none. */
    private static String refFacingLabel(BlockVariantSyncPacket.Entry entry, BlockState parsed) {
        VariantRotation rot = new VariantRotation(decodeMode(entry.rotMode()), entry.rotDirMask() & 0xFF);
        if (parsed == null || rot.isDefault()) return "";
        return games.brennan.dungeontrain.editor.GroupRefFacing.facingLabel(
            games.brennan.dungeontrain.editor.VariantState.ofGroupRef(entry.groupRef(), parsed).withRotation(rot));
    }
}
