package games.brennan.dungeontrain.client.menu.containercontents;

import games.brennan.dungeontrain.client.menu.WorldPanelLayer;
import games.brennan.dungeontrain.client.menu.MenuLang;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.MenuBlockIcons;
import games.brennan.dungeontrain.client.menu.PanelIconBatch;
import games.brennan.dungeontrain.client.menu.MenuRenderStates;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.ContainerContentsSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import games.brennan.dungeontrain.editor.BookEnchants;
import games.brennan.dungeontrain.editor.ContainerContentsEnchants;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.LootPercentMode;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.List;

/**
 * World-space renderer for {@link ContainerContentsMenu}. Mirrors
 * {@link games.brennan.dungeontrain.client.menu.blockvariant.BlockVariantMenuRenderer}
 * with a 3-cell toolbar (Add / Clear / X) and a per-row layout of
 * name + count + weight + remove.
 */
@EventBusSubscriber(
    modid = DungeonTrain.MOD_ID,
    value = Dist.CLIENT
)
public final class ContainerContentsMenuRenderer {

    static final RenderType PANEL_QUAD = RenderType.create(
        DungeonTrain.MOD_ID + ":container_contents_menu_quad",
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
    /**
     * Per-entry sub-row height — hosts the 4 random-durability /
     * -enchantment cells. Deliberately shorter than {@link #ROW_HEIGHT} so the
     * vertical padding around the smaller controls reads as tight rather than
     * matching the chunkier top-strip cells.
     */
    static final double SUB_ROW_HEIGHT = 0.18;
    /** Total vertical space for one entry (top strip + sub-row). */
    static final double ENTRY_BLOCK_HEIGHT = ROW_HEIGHT + SUB_ROW_HEIGHT;
    static final double HEADER_HEIGHT = 0.32;
    static final double TOOLBAR_HEIGHT = 0.32;
    static final double LINK_ROW_HEIGHT = 0.26;
    /** Width of the unlink 'X' on the link sub-row. */
    static final double LINK_UNLINK_WIDTH = 0.30;
    static final double MIN_PANEL_WIDTH = 2.4;
    static final double X_CELL_WIDTH = 0.30;
    static final double COUNT_CELL_WIDTH = 0.40;
    static final double WEIGHT_CELL_WIDTH = 0.40;
    /** Width of the slot-override cell ("auto" / "in" / "fuel" / "out"). */
    static final double SLOT_CELL_WIDTH = 0.40;
    /** Width of the item-icon cell at the left of an entry row. */
    static final double ICON_CELL_WIDTH = 0.30;
    /** Rendered icon edge length — matches the Stages panel's row icons. */
    static final double ICON_SIZE = 0.22;
    /** Breathing room around a revealed name when a row is expanded. */
    static final double NAME_PAD = 0.08;
    static final double TEXT_SCALE = 0.012;

    /**
     * Compact width of an entry column: the icon cell plus the four fixed
     * right-hand cells. A column grows beyond this only for the widest name
     * revealed inside it (see {@link #computeLayout}).
     */
    static final double COLUMN_WIDTH =
        ICON_CELL_WIDTH + COUNT_CELL_WIDTH + WEIGHT_CELL_WIDTH + SLOT_CELL_WIDTH + X_CELL_WIDTH;

    /**
     * The ADD-search list still shows full item ids as text, so it keeps the
     * wider pre-icon column width rather than the compact grid one.
     */
    static final double SEARCH_COLUMN_WIDTH = 1.9;
    /** The % cell's width while it shows a chance ("22.1% t1"), and while hidden to a dot. */
    static final double PERCENT_CELL_WIDTH = 0.62;
    static final double PERCENT_DOT_WIDTH = 0.08;

    /** Narrowest a root-grid column draws: {@link #COLUMN_WIDTH} plus 40%, the extra going to the name area. */
    static final double MIN_COLUMN_WIDTH = COLUMN_WIDTH * 1.4;

    /** Count cell text: {@code x5} when the stack rolls from 1, {@code x2-5} once a min is set. */
    static String countLabel(ContainerContentsSyncPacket.Entry entry) {
        return entry.minCount() > 1
            ? "x" + entry.minCount() + "-" + entry.count()
            : "x" + entry.count();
    }

    /** True when the menu currently has a link sub-row to draw. */
    static boolean hasLinkRow() {
        return ContainerContentsMenu.linkedPrefabId() != null;
    }

    /** True when the target is a vault, which draws a Key row naming the item that unlocks it. */
    static boolean hasVaultKeyRow() {
        return ContainerContentsMenu.vaultKey() != null;
    }

    /** True when the target is a vault with Basic / Best tier tabs, drawn under its Key row. */
    static boolean hasTierRow() {
        return ContainerContentsMenu.tiers() != null;
    }

    /** Height of the optional rows between the header and the toolbar: link, vault key, then tier tabs. */
    static double topRowsHeight() {
        return (hasLinkRow() ? LINK_ROW_HEIGHT : 0.0) + (hasVaultKeyRow() ? LINK_ROW_HEIGHT : 0.0)
            + (hasTierRow() ? LINK_ROW_HEIGHT : 0.0);
    }

    /** Top edge of the tier tab row, below the link and Key rows. */
    static double tierRowTop(double halfH) {
        return halfH - HEADER_HEIGHT - (hasLinkRow() ? LINK_ROW_HEIGHT : 0.0)
            - (hasVaultKeyRow() ? LINK_ROW_HEIGHT : 0.0);
    }

    /** The % cell's width in the current mode. */
    static double percentCellWidth() {
        return ClientDisplayConfig.getLootPercentMode() == LootPercentMode.HIDE ? PERCENT_DOT_WIDTH : PERCENT_CELL_WIDTH;
    }

    /** The % cell's text: "22.1% t1" (tier, on a vault), "22.1%", or "." when hidden. */
    static String percentLabel(ContainerContentsSyncPacket.Entry entry) {
        LootPercentMode mode = ClientDisplayConfig.getLootPercentMode();
        if (mode == LootPercentMode.HIDE) return ".";
        int bp = mode == LootPercentMode.ALL ? entry.allPct() : entry.tierPct();
        String pct = String.format(java.util.Locale.ROOT, "%.1f%%", bp / 100.0);
        ContainerContentsSyncPacket.Tiers tiers = ContainerContentsMenu.tiers();
        return mode == LootPercentMode.TIER && tiers != null ? pct + " t" + (tiers.shown() + 1) : pct;
    }

    /** A tier's roll range for its tab: "3-5", "1", or "1-all". */
    static String tierRange(int min, int max) {
        String hi = max == ContainerContentsPool.FILL_ALL ? MenuLang.t("stages.all") : String.valueOf(max);
        return String.valueOf(min).equals(hi) ? hi : min + "-" + hi;
    }

    /** The key's item name, from the item's own translation. */
    static String vaultKeyName(String keyId) {
        ResourceLocation rl = ResourceLocation.tryParse(keyId);
        Item item = rl == null ? null : BuiltInRegistries.ITEM.get(rl);
        return item == null ? keyId : new ItemStack(item).getHoverName().getString();
    }

    private ContainerContentsMenuRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!ContainerContentsMenu.isActiveWorldspace()) return;
        if (ContainerContentsMenu.localPos() == null) return;

        // Not inside a TV/mirror pass: Vista swaps the main camera there, so hover would be lost.
        if (!games.brennan.dungeontrain.compat.vista.VistaRenderPass.isNestedRender()) {
            ContainerContentsMenuRaycast.updateHovered();
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        Vec3 anchor = ContainerContentsMenu.anchorPos();
        Vec3 right = ContainerContentsMenu.anchorRight();
        Vec3 up = ContainerContentsMenu.anchorUp();
        Vec3 normal = ContainerContentsMenu.anchorNormal();

        // Queued, not drawn here: the layer draws every menu on top of the world, nearest last.
        WorldPanelLayer.submit(anchor, () -> {
            ps.pushPose();
            ps.translate(anchor.x - cam.x, anchor.y - cam.y, anchor.z - cam.z);
            Matrix3f basis = new Matrix3f(
                (float) right.x, (float) right.y, (float) right.z,
                (float) up.x, (float) up.y, (float) up.z,
                (float) normal.x, (float) normal.y, (float) normal.z
            );
            ps.mulPose(new Quaternionf().setFromNormalized(basis));

            // Same world-space scale used by every other in-world menu —
            // matched on the input side by {@link ContainerContentsMenuRaycast}.
            float worldScale = (float) ClientDisplayConfig.getWorldspaceScale();
            if (worldScale != 1.0f) {
                ps.scale(worldScale, worldScale, worldScale);
            }

            MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

            drawPanel(ps, buffer, font, null);

            buffer.endBatch(PANEL_QUAD);
            // Item icons render through the item render types, not PANEL_QUAD —
            // flush them too before the pose pops (mirrors StagePanelMenuRenderer).
            buffer.endBatch();
            ps.popPose();
        });
    }

    /**
     * The active panel's outer size in panel-local units.
     *
     * <p>Only the screen-space host needs this — it has to know how big the panel is before it
     * can centre and scale it, where the world-space path just draws outward from an anchor.
     * Derived from the same {@link #computeLayout} the draw bodies and the raycast use, so it
     * cannot drift from what is actually drawn.</p>
     */
    record PanelSize(double panelW, double panelH) {}

    static PanelSize panelSize() {
        if (ContainerContentsMenu.screen() == ContainerContentsMenu.Screen.BOOK_ENCHANTS) {
            return BookEnchantListPanel.size();
        }
        if (ContainerContentsMenu.screen() != ContainerContentsMenu.Screen.ROOT) {
            List<String> filtered = ContainerContentsMenu.filteredItemIds();
            int maxRows = ContainerContentsMenu.ROWS_PER_COLUMN * 4;
            int n = Math.min(filtered.size(), maxRows);
            int colCount = Math.max(1, (n + ContainerContentsMenu.ROWS_PER_COLUMN - 1) / ContainerContentsMenu.ROWS_PER_COLUMN);
            double panelW = Math.max(MIN_PANEL_WIDTH, colCount * SEARCH_COLUMN_WIDTH);
            int displayedRows = Math.max(1, Math.min(n, ContainerContentsMenu.ROWS_PER_COLUMN));
            return new PanelSize(panelW, HEADER_HEIGHT + TOOLBAR_HEIGHT + displayedRows * ROW_HEIGHT);
        }
        List<ContainerContentsSyncPacket.Entry> entries = ContainerContentsMenu.entries();
        int n = entries.size();
        int colCount = Math.max(1, (n + ContainerContentsMenu.ROWS_PER_COLUMN - 1) / ContainerContentsMenu.ROWS_PER_COLUMN);
        EntryLayout layout = computeLayout(entries, colCount);
        double linkH = topRowsHeight();
        return new PanelSize(layout.panelWidth(),
            HEADER_HEIGHT + linkH + TOOLBAR_HEIGHT + layout.gridHeight());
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
        if (ContainerContentsMenu.screen() == ContainerContentsMenu.Screen.ROOT) {
            drawRoot(ps, buffer, font, icons);
        } else if (ContainerContentsMenu.screen() == ContainerContentsMenu.Screen.BOOK_ENCHANTS) {
            BookEnchantListPanel.draw(ps, buffer, font);
        } else {
            drawSearch(ps, buffer, font);
        }
    }

    private static void drawRoot(PoseStack ps, MultiBufferSource buffer, Font font,
                                 @Nullable PanelIconBatch icons) {
        List<ContainerContentsSyncPacket.Entry> entries = ContainerContentsMenu.entries();
        int n = entries.size();
        int colCount = Math.max(1, (n + ContainerContentsMenu.ROWS_PER_COLUMN - 1) / ContainerContentsMenu.ROWS_PER_COLUMN);

        // Per-entry layout — variable row height. An item that supports
        // neither random durability nor random enchantment collapses to a
        // single-strip row (no sub-row drawn). Column widths vary too: a
        // column widens to fit the longest name revealed inside it.
        EntryLayout layout = computeLayout(entries, colCount);
        double panelW = layout.panelWidth();
        double gridH = layout.gridHeight();
        double linkH = topRowsHeight();
        double panelH = HEADER_HEIGHT + linkH + TOOLBAR_HEIGHT + gridH;
        double halfW = panelW / 2.0;
        double halfH = panelH / 2.0;
        ContainerContentsMenu.Hit hovered = ContainerContentsMenu.hovered();

        // Backdrop
        drawQuad(ps, buffer, -halfW, -halfH, halfW, halfH, 0xC8000000);

        // Header
        double headerCY = halfH - HEADER_HEIGHT / 2.0;
        drawQuad(ps, buffer, -halfW, halfH - HEADER_HEIGHT, halfW, halfH, 0x4099CCFF);
        net.minecraft.core.BlockPos local = ContainerContentsMenu.localPos();
        String headerLabel = local == null
            ? MenuLang.t("container.title")
            : MenuLang.t("container.title_at", local.getX() + "," + local.getY() + "," + local.getZ());
        drawCenteredText(ps, buffer, font, headerLabel, 0, headerCY, 0xFF99CCFF);

        // Link sub-row (only when linked) — informational left, [X] unlink right.
        if (hasLinkRow()) {
            String linkId = ContainerContentsMenu.linkedPrefabId();
            double linkTop = halfH - HEADER_HEIGHT;
            double linkBottom = linkTop - LINK_ROW_HEIGHT;
            double linkCY = (linkTop + linkBottom) / 2.0;
            boolean rowHover = hovered.kind() == ContainerContentsMenu.CellKind.LINK_INDICATOR;
            // Soft gold tint to read as a status row, not a clickable button.
            int rowTint = rowHover ? 0x6099CCFF : 0x40B38B40;
            drawQuad(ps, buffer, -halfW + 0.01, linkBottom + 0.005,
                halfW - LINK_UNLINK_WIDTH - 0.005, linkTop - 0.005, rowTint);
            drawLeftText(ps, buffer, font,
                MenuLang.t("container.linked", linkId),
                -halfW + 0.06, linkCY,
                0xFFFFE07A);

            // Unlink cell.
            boolean unlinkHover = hovered.kind() == ContainerContentsMenu.CellKind.LINK_UNLINK;
            double unlinkL = halfW - LINK_UNLINK_WIDTH;
            double unlinkR = halfW;
            int unlinkTint = unlinkHover ? 0xC0FF4040 : 0x80AA2020;
            drawQuad(ps, buffer, unlinkL + 0.005, linkBottom + 0.005,
                unlinkR - 0.005, linkTop - 0.005, unlinkTint);
            drawCenteredText(ps, buffer, font, "X",
                (unlinkL + unlinkR) / 2.0, linkCY, 0xFFFFFFFF);
        }

        // Vault Key row (only on a vault) — the whole strip steps the key.
        if (hasVaultKeyRow()) {
            double keyTop = halfH - HEADER_HEIGHT - (hasLinkRow() ? LINK_ROW_HEIGHT : 0.0);
            double keyBottom = keyTop - LINK_ROW_HEIGHT;
            boolean keyHover = hovered.kind() == ContainerContentsMenu.CellKind.VAULT_KEY;
            drawQuad(ps, buffer, -halfW + 0.01, keyBottom + 0.005,
                halfW - 0.01, keyTop - 0.005, keyHover ? 0xC0FFCC55 : 0x4099AA33);
            drawCenteredText(ps, buffer, font,
                MenuLang.t("container.vault_key", vaultKeyName(ContainerContentsMenu.vaultKey())),
                0, (keyTop + keyBottom) / 2.0, keyHover ? 0xFF000000 : 0xFFFFFFFF);
        }

        // Tier tabs (only on a vault) — left half Basic, right half Best; the shown one is lit.
        if (hasTierRow()) {
            ContainerContentsSyncPacket.Tiers t = ContainerContentsMenu.tiers();
            double tabTop = tierRowTop(halfH);
            double tabBottom = tabTop - LINK_ROW_HEIGHT;
            double tabCY = (tabTop + tabBottom) / 2.0;
            String[] labels = {
                MenuLang.t("container.tier_basic", tierRange(t.basicMin(), t.basicMax())),
                MenuLang.t("container.tier_best", tierRange(t.bestMin(), t.bestMax()))};
            for (int tab = 0; tab < 2; tab++) {
                double l = tab == 0 ? -halfW : 0.0;
                double r = tab == 0 ? 0.0 : halfW;
                boolean shown = t.shown() == tab;
                boolean hover = hovered.kind() == ContainerContentsMenu.CellKind.TIER_TAB && hovered.index() == tab;
                int tint = hover ? 0xC0FFCC55 : shown ? 0xA05A8A3A : 0x40404040;
                drawQuad(ps, buffer, l + 0.01, tabBottom + 0.005, r - 0.01, tabTop - 0.005, tint);
                drawCenteredText(ps, buffer, font, labels[tab], (l + r) / 2.0, tabCY,
                    hover ? 0xFF000000 : shown ? 0xFFE9FFD9 : 0xFFAAAAAA);
            }
        }

        // Toolbar — 6 cells: Add | Save | FillMin | FillMax | Clear | X
        double toolbarTop = halfH - HEADER_HEIGHT - linkH;
        double toolbarBottom = toolbarTop - TOOLBAR_HEIGHT;
        double toolbarCY = (toolbarTop + toolbarBottom) / 2.0;
        double cellW = panelW / 6.0;
        int fmin = ContainerContentsMenu.fillMin();
        int fmax = ContainerContentsMenu.fillMax();
        int cs = ContainerContentsMenu.containerSize();
        for (int i = 0; i < 6; i++) {
            double xL = -halfW + i * cellW;
            double xR = xL + cellW;
            ContainerContentsMenu.CellKind cellKind = switch (i) {
                case 0 -> ContainerContentsMenu.CellKind.ADD;
                case 1 -> ContainerContentsMenu.CellKind.SAVE;
                case 2 -> ContainerContentsMenu.CellKind.FILL_MIN;
                case 3 -> ContainerContentsMenu.CellKind.FILL_MAX;
                case 4 -> ContainerContentsMenu.CellKind.CLEAR;
                default -> ContainerContentsMenu.CellKind.CLOSE;
            };
            boolean isHover = hovered.kind() == cellKind;
            int tint = switch (cellKind) {
                case CLOSE -> isHover ? 0xC0FF8080 : 0x40FF6060;
                case CLEAR -> isHover ? 0xC0FFAA66 : 0x40CC7733;
                case FILL_MIN, FILL_MAX -> isHover ? 0xC0FFCC55 : 0x4099AA33;
                case SAVE -> isHover ? 0xB033CCFF : 0x40337799;
                default -> isHover ? 0xB066FF99 : 0x4033CC66;
            };
            drawQuad(ps, buffer, xL + 0.01, toolbarBottom + 0.005,
                xR - 0.01, toolbarTop - 0.005, tint);
            String label = switch (cellKind) {
                case ADD -> MenuLang.t("common.add");
                case SAVE -> MenuLang.t("common.save");
                case FILL_MIN -> Integer.toString(fmin);
                case FILL_MAX -> {
                    String shown = fmax < 0 ? MenuLang.t("stages.all") : Integer.toString(fmax);
                    yield cs > 0 ? shown + "/" + cs : shown;
                }
                case CLEAR -> MenuLang.t("common.clear");
                case CLOSE -> "X";
                default -> "";
            };
            int colour = isHover ? 0xFF000000 : 0xFFFFFFFF;
            drawCenteredText(ps, buffer, font, label, (xL + xR) / 2.0, toolbarCY, colour);
        }

        // Grid
        double gridTop = toolbarBottom;
        for (int i = 0; i < n; i++) {
            int col = i / ContainerContentsMenu.ROWS_PER_COLUMN;
            double colActualW = layout.colWidth()[col];
            double colXL = -halfW + layout.colLeft()[col];
            double colXR = colXL + colActualW;
            // Top strip — name / count / weight / × (existing layout).
            double rowTop = gridTop - layout.rowDispTop[i];
            double rowBottom = rowTop - ROW_HEIGHT;
            double rowCY = (rowTop + rowBottom) / 2.0;

            int rowTint = (i % 2 == 0) ? 0x20FFFFFF : 0x10FFFFFF;
            drawQuad(ps, buffer, colXL + 0.01, rowBottom + 0.005,
                colXR - 0.01, rowTop - 0.005, rowTint);

            ContainerContentsSyncPacket.Entry entry = entries.get(i);

            // Right-to-left: [×] [slot] [weight] [count] [icon (+ name when expanded)]
            double xCellL = colXR - X_CELL_WIDTH;
            double xCellR = colXR;
            double slotR = xCellL;
            double slotL = slotR - SLOT_CELL_WIDTH;
            double weightR = slotL;
            double weightL = weightR - WEIGHT_CELL_WIDTH;
            double countR = weightL;
            double countL = countR - COUNT_CELL_WIDTH;
            double pctR = countL;
            double pctL = pctR - percentCellWidth();
            double iconL = colXL;
            double iconR = pctL;

            // Icon cell — click to reveal / hide the item name beside it. The
            // hit region spans the revealed name too, so a second click on the
            // name collapses the row again.
            boolean iconHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_ICON && hovered.index() == i;
            if (iconHover) {
                drawQuad(ps, buffer, iconL + 0.01, rowBottom + 0.005,
                    iconR - 0.005, rowTop - 0.005, 0x60FFCC33);
            }
            MenuBlockIcons.drawItemIcon(ps, buffer, entryIconId(entry),
                iconL + ICON_CELL_WIDTH / 2.0, rowCY, ICON_SIZE, icons);
            if (ContainerContentsMenu.isExpanded(i)) {
                drawLeftText(ps, buffer, font, entryLabel(entry),
                    iconL + ICON_CELL_WIDTH + NAME_PAD / 2.0, rowCY,
                    iconHover ? 0xFF000000 : 0xFFFFFFFF);
            }

            // % cell — the row's chance; click to step every row through tier / all / hidden.
            boolean pctHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_PERCENT && hovered.index() == i;
            drawQuad(ps, buffer, pctL + 0.005, rowBottom + 0.005,
                pctR - 0.005, rowTop - 0.005, pctHover ? 0xC0FFCC33 : 0x30B38B40);
            drawCenteredText(ps, buffer, font, percentLabel(entry),
                (pctL + pctR) / 2.0, rowCY, pctHover ? 0xFF000000 : 0xFFFFE07A);

            // Count cell
            boolean countHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_COUNT_PLUS && hovered.index() == i;
            int countTint = countHover ? 0xC0FFCC33 : 0x40FFFFFF;
            drawQuad(ps, buffer, countL + 0.005, rowBottom + 0.005,
                countR - 0.005, rowTop - 0.005, countTint);
            drawCenteredText(ps, buffer, font, countLabel(entry),
                (countL + countR) / 2.0, rowCY,
                countHover ? 0xFF000000 : 0xFFFFFFFF);

            // Weight cell
            boolean weightHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_WEIGHT_PLUS && hovered.index() == i;
            int weightTint = weightHover ? 0xC0FFCC33 : 0x40FFFFFF;
            drawQuad(ps, buffer, weightL + 0.005, rowBottom + 0.005,
                weightR - 0.005, rowTop - 0.005, weightTint);
            drawCenteredText(ps, buffer, font, "w" + entry.weight(),
                (weightL + weightR) / 2.0, rowCY,
                weightHover ? 0xFF000000 : 0xFFFFFFFF);

            // Slot-override button. Cycles: auto → in → fuel → out → auto.
            // The tint encodes which slot the item is pinned to so the user
            // can scan the list at a glance.
            boolean slotHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_SLOT_ASSIGN && hovered.index() == i;
            int slotOv = entry.slotOverride();
            int slotTint;
            String slotLabel;
            switch (slotOv) {
                case 0  -> { slotTint = slotHover ? 0xC066AAFF : 0x6033AACC; slotLabel = MenuLang.t("container.slot_in"); }
                case 1  -> { slotTint = slotHover ? 0xC0FFAA66 : 0x60CC7733; slotLabel = MenuLang.t("container.slot_fuel"); }
                case 2  -> { slotTint = slotHover ? 0xC066FF99 : 0x6033CC66; slotLabel = MenuLang.t("container.slot_out"); }
                default -> { slotTint = slotHover ? 0xC0AAAAAA : 0x40555555; slotLabel = MenuLang.t("container.slot_auto"); }
            }
            drawQuad(ps, buffer, slotL + 0.005, rowBottom + 0.005,
                slotR - 0.005, rowTop - 0.005, slotTint);
            drawCenteredText(ps, buffer, font, slotLabel,
                (slotL + slotR) / 2.0, rowCY,
                slotHover ? 0xFF000000 : 0xFFFFFFFF);

            // Remove ×
            boolean xHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_REMOVE_X && hovered.index() == i;
            int xTint = xHover ? 0xC0FF4040 : 0x80AA2020;
            drawQuad(ps, buffer, xCellL + 0.005, rowBottom + 0.005,
                xCellR - 0.005, rowTop - 0.005, xTint);
            drawCenteredText(ps, buffer, font, "X",
                (xCellL + xCellR) / 2.0, rowCY, 0xFFFFFFFF);

            // Sub-row — only present when at least one effect applies to this
            // item. Cells for the non-applicable effect (e.g. durability cells
            // on a book, or enchantment cells on cobblestone) are simply not
            // drawn.
            boolean showDur = layout.showDur[i];
            boolean showEnch = layout.showEnch[i];
            boolean showScale = layout.showScale[i];
            boolean showBookEnch = layout.showBookEnch[i];
            if (!layout.hasSubRow(i)) continue;

            double subTop = rowBottom;
            double subBottom = subTop - SUB_ROW_HEIGHT;
            double subCY = (subTop + subBottom) / 2.0;
            int subRowTint = (i % 2 == 0) ? 0x18FFFFFF : 0x08FFFFFF;
            drawQuad(ps, buffer, colXL + 0.01, subBottom + 0.005,
                colXR - 0.01, subTop - 0.005, subRowTint);

            double subCellW = (colActualW - 0.02) / 4.0;
            double dur1L = colXL + 0.01;
            double dur1R = dur1L + subCellW;
            double dur2L = dur1R;
            double dur2R = dur2L + subCellW;
            double ench1L = dur2R;
            double ench1R = ench1L + subCellW;
            double ench2L = ench1R;
            double ench2R = colXR - 0.01;

            if (layout.showContents[i]) {
                // Shulker box: one wide cell naming the loot prefab it is packed from. Click while holding
                // a loot prefab to pack it from that prefab, with anything else to empty it.
                boolean contentsHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_CONTENTS && hovered.index() == i;
                boolean packed = entry.contents() != null && !entry.contents().isEmpty();
                int contentsTint = contentsHover
                    ? (packed ? 0xC0CC99FF : 0xC0AAAAAA)
                    : (packed ? 0x73A06EDC : 0x40555555);
                drawQuad(ps, buffer, dur1L + 0.005, subBottom + 0.005,
                    ench2R - 0.005, subTop - 0.005, contentsTint);
                drawCenteredText(ps, buffer, font,
                    packed ? MenuLang.t("container.contents", entry.contents()) : MenuLang.t("container.contents_empty"),
                    (dur1L + ench2R) / 2.0, subCY,
                    contentsHover ? 0xFF000000 : 0xFFFFFFFF);
                continue;
            }

            if (showScale) {
                // Random-potion placeholder: scale-with-distance toggle. Potions are
                // neither damageable nor enchantable, so this is the sub-row's only cell.
                // Placeholders that can roll Luck give its right quarter to the Luck toggle.
                boolean showLuck = hasLuckToggle(entry.itemId());
                double scaleR = showLuck ? dur1R : dur2R;
                boolean scaleHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_SCALE_TOGGLE && hovered.index() == i;
                boolean scaleOn = entry.scaleWithDistance();
                int scaleTint = scaleHover
                    ? (scaleOn ? 0xC0FFCC99 : 0xC0AAAAAA)
                    : (scaleOn ? 0x60CC8833 : 0x40555555);
                drawQuad(ps, buffer, dur1L + 0.005, subBottom + 0.005,
                    scaleR - 0.005, subTop - 0.005, scaleTint);
                drawCenteredText(ps, buffer, font, MenuLang.t(scaleOn ? "container.scale_on" : "container.scale_off"),
                    (dur1L + scaleR) / 2.0, subCY,
                    scaleHover ? 0xFF000000 : 0xFFFFFFFF);

                if (showLuck) {
                    // Luck toggle: off leaves Potion of Luck and Luck II out of the pick.
                    boolean luckHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_LUCK_TOGGLE && hovered.index() == i;
                    boolean luckOn = entry.includeLuck();
                    int luckTint = luckHover
                        ? (luckOn ? 0xC066FF99 : 0xC0AAAAAA)
                        : (luckOn ? 0x6033CC66 : 0x40555555);
                    drawQuad(ps, buffer, dur2L + 0.005, subBottom + 0.005,
                        dur2R - 0.005, subTop - 0.005, luckTint);
                    drawCenteredText(ps, buffer, font, MenuLang.t(luckOn ? "container.luck_on" : "container.luck_off"),
                        (dur2L + dur2R) / 2.0, subCY,
                        luckHover ? 0xFF000000 : 0xFFFFFFFF);
                }

                // Bottle form cell: Any / Potion / Splash / Lingering, click to step.
                boolean formHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_POTION_FORM && hovered.index() == i;
                int formTint = formHover ? 0xC0FFCC33 : 0x40FFFFFF;
                drawQuad(ps, buffer, ench1L + 0.005, subBottom + 0.005,
                    ench2R - 0.005, subTop - 0.005, formTint);
                drawCenteredText(ps, buffer, font,
                    MenuLang.t("container.form", MenuLang.named("container.potion_form",
                        games.brennan.dungeontrain.editor.PotionForm.byOrdinal(entry.potionForm()).id(),
                        games.brennan.dungeontrain.editor.PotionForm.byOrdinal(entry.potionForm()).label())),
                    (ench1L + ench2R) / 2.0, subCY,
                    formHover ? 0xFF000000 : 0xFFFFFFFF);
            }

            if (showDur) {
                // Random-durability toggle.
                boolean durTogHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_RAND_DUR_TOGGLE && hovered.index() == i;
                boolean durOn = entry.randomDurability();
                int durTogTint = durTogHover
                    ? (durOn ? 0xC066FF99 : 0xC0AAAAAA)
                    : (durOn ? 0x6033CC66 : 0x40555555);
                drawQuad(ps, buffer, dur1L + 0.005, subBottom + 0.005,
                    dur1R - 0.005, subTop - 0.005, durTogTint);
                drawCenteredText(ps, buffer, font, MenuLang.t(durOn ? "container.dur_on" : "container.dur_off"),
                    (dur1L + dur1R) / 2.0, subCY,
                    durTogHover ? 0xFF000000 : 0xFFFFFFFF);

                // Random-durability chance cell.
                boolean durChanceHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_DUR_CHANCE && hovered.index() == i;
                int durChanceTint = durChanceHover ? 0xC0FFCC33 : 0x40FFFFFF;
                drawQuad(ps, buffer, dur2L + 0.005, subBottom + 0.005,
                    dur2R - 0.005, subTop - 0.005, durChanceTint);
                drawCenteredText(ps, buffer, font, entry.durabilityChance() + "%",
                    (dur2L + dur2R) / 2.0, subCY,
                    durChanceHover ? 0xFF000000 : 0xFFFFFFFF);
            }

            if (showBookEnch) {
                // A book's random-enchantment range. Off, it takes the left half (books have no
                // durability cells). On, it decides the book's enchantments, so the ordinary toggle
                // and % give way to its Level and List cells.
                boolean bookHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_BOOK_ENCH && hovered.index() == i;
                boolean bookOn = entry.hasRandomBookEnchants();
                double bookR = bookOn ? dur1R : dur2R;
                int bookTint = bookHover
                    ? (bookOn ? 0xC0CCAAFF : 0xC0AAAAAA)
                    : (bookOn ? 0x806A4A9F : 0x40555555);
                drawQuad(ps, buffer, dur1L + 0.005, subBottom + 0.005,
                    bookR - 0.005, subTop - 0.005, bookTint);
                String range = entry.bookEnchMin() == entry.bookEnchMax()
                    ? Integer.toString(entry.bookEnchMax())
                    : entry.bookEnchMin() + "-" + entry.bookEnchMax();
                drawCenteredText(ps, buffer, font,
                    bookOn ? MenuLang.t("container.book_ench", range) : MenuLang.t("container.book_ench_off"),
                    (dur1L + bookR) / 2.0, subCY,
                    bookHover ? 0xFF000000 : 0xFFFFFFFF);
                if (bookOn) {
                    boolean levelHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_BOOK_LEVEL && hovered.index() == i;
                    drawQuad(ps, buffer, dur2L + 0.005, subBottom + 0.005,
                        dur2R - 0.005, subTop - 0.005, levelHover ? 0xC0CCAAFF : 0x806A4A9F);
                    drawCenteredText(ps, buffer, font,
                        MenuLang.t("container.book_level", BookEnchants.levelLabel(entry.bookLevelMin(), entry.bookLevelMax())
                            .replace("max", MenuLang.t("container.book_level_max"))),
                        (dur2L + dur2R) / 2.0, subCY, levelHover ? 0xFF000000 : 0xFFFFFFFF);
                    boolean listHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_BOOK_LIST && hovered.index() == i;
                    boolean undecided = BookEnchantListPanel.hasUndecided(entry);
                    drawQuad(ps, buffer, ench1L + 0.005, subBottom + 0.005,
                        ench2R - 0.005, subTop - 0.005,
                        listHover ? 0xC0FFCC33 : undecided ? 0xA0B07A10 : 0x6033AACC);
                    drawCenteredText(ps, buffer, font, BookEnchantListPanel.summary(entry) + " >",
                        (ench1L + ench2R) / 2.0, subCY, listHover ? 0xFF000000 : 0xFFFFFFFF);
                }
            }

            if (showEnch && !(showBookEnch && entry.hasRandomBookEnchants())) {
                // Random-enchantment toggle.
                boolean enchTogHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_RAND_ENCH_TOGGLE && hovered.index() == i;
                boolean enchOn = entry.randomEnchantment();
                int enchTogTint = enchTogHover
                    ? (enchOn ? 0xC099CCFF : 0xC0AAAAAA)
                    : (enchOn ? 0x6033AACC : 0x40555555);
                drawQuad(ps, buffer, ench1L + 0.005, subBottom + 0.005,
                    ench1R - 0.005, subTop - 0.005, enchTogTint);
                drawCenteredText(ps, buffer, font, MenuLang.t(enchOn ? "container.ench_on" : "container.ench_off"),
                    (ench1L + ench1R) / 2.0, subCY,
                    enchTogHover ? 0xFF000000 : 0xFFFFFFFF);

                // Random-enchantment chance cell.
                boolean enchChanceHover = hovered.kind() == ContainerContentsMenu.CellKind.ENTRY_ENCH_CHANCE && hovered.index() == i;
                int enchChanceTint = enchChanceHover ? 0xC0FFCC33 : 0x40FFFFFF;
                drawQuad(ps, buffer, ench2L + 0.005, subBottom + 0.005,
                    ench2R - 0.005, subTop - 0.005, enchChanceTint);
                drawCenteredText(ps, buffer, font, entry.enchantmentChance() + "%",
                    (ench2L + ench2R) / 2.0, subCY,
                    enchChanceHover ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
    }

    /**
     * Per-entry layout for the root grid. Each entry's row height varies based
     * on whether its item supports the random-durability / random-enchantment
     * effects — items that support neither get a single-strip row, others get
     * a double-strip row with a sub-row.
     *
     * <p>{@code rowDispTop[i]} is the entry's top-edge displacement from the
     * grid's top edge (positive going down). {@code gridHeight} is the height
     * needed by the tallest column.</p>
     *
     * <p>Columns are not uniform in width: {@code colWidth[c]} is
     * {@link #COLUMN_WIDTH} plus whatever the longest name revealed in that
     * column needs, {@code colLeft[c]} is its left edge measured from the
     * panel's left edge, and {@code panelWidth} is their sum. The raycast reads
     * the same record so hover and render never disagree about where a cell
     * is.</p>
     */
    record EntryLayout(double[] rowDispTop, boolean[] showDur, boolean[] showEnch, boolean[] showScale,
                       boolean[] showBookEnch, boolean[] showContents,
                       double gridHeight, double[] colWidth, double[] colLeft, double panelWidth) {

        /** True when entry {@code i} draws a sub-row (any of its per-entry options applies). */
        boolean hasSubRow(int i) {
            return showDur[i] || showEnch[i] || showScale[i] || showBookEnch[i] || showContents[i];
        }
    }

    static EntryLayout computeLayout(List<ContainerContentsSyncPacket.Entry> entries, int colCount) {
        int n = entries.size();
        int cols = Math.max(colCount, 1);
        double[] rowDispTop = new double[n];
        boolean[] showDur = new boolean[n];
        boolean[] showEnch = new boolean[n];
        boolean[] showScale = new boolean[n];
        boolean[] showBookEnch = new boolean[n];
        boolean[] showContents = new boolean[n];
        double[] colTotalH = new double[cols];
        // Extra width each column needs for the longest name revealed inside it.
        double[] colNameW = new double[cols];
        Font font = Minecraft.getInstance().font;
        for (int i = 0; i < n; i++) {
            int col = i / ContainerContentsMenu.ROWS_PER_COLUMN;
            String id = entries.get(i).itemId();
            showDur[i] = isDamageable(id);
            showEnch[i] = isEnchantable(id);
            showScale[i] = isRandomPotionPlaceholder(id);
            showBookEnch[i] = isBook(id);
            showContents[i] = isShulkerBox(id);
            double h = (showDur[i] || showEnch[i] || showScale[i] || showBookEnch[i] || showContents[i])
                ? ENTRY_BLOCK_HEIGHT : ROW_HEIGHT;
            rowDispTop[i] = colTotalH[col];
            colTotalH[col] += h;
            if (ContainerContentsMenu.isExpanded(i)) {
                // The full row label: a book title or enchantments widen it past the item name.
                double nameW = font.width(entryLabel(entries.get(i))) * TEXT_SCALE + NAME_PAD;
                colNameW[col] = Math.max(colNameW[col], nameW);
            }
        }
        double gridH = 0;
        for (double h : colTotalH) gridH = Math.max(gridH, h);
        // Empty-state min height — keeps the panel visually anchored when the
        // pool has zero entries.
        if (gridH <= 0) gridH = ENTRY_BLOCK_HEIGHT;

        double[] colWidth = new double[cols];
        double sumW = 0;
        for (int c = 0; c < cols; c++) {
            colWidth[c] = Math.max(MIN_COLUMN_WIDTH, COLUMN_WIDTH + percentCellWidth() + colNameW[c]);
            sumW += colWidth[c];
        }
        // A narrow grid still fills MIN_PANEL_WIDTH so the header and toolbar
        // stay readable — hand the slack to the columns evenly so their right
        // edges keep lining up with the panel edge.
        if (sumW < MIN_PANEL_WIDTH) {
            double slack = (MIN_PANEL_WIDTH - sumW) / cols;
            for (int c = 0; c < cols; c++) colWidth[c] += slack;
            sumW = MIN_PANEL_WIDTH;
        }
        double[] colLeft = new double[cols];
        for (int c = 1; c < cols; c++) colLeft[c] = colLeft[c - 1] + colWidth[c - 1];
        return new EntryLayout(rowDispTop, showDur, showEnch, showScale, showBookEnch, showContents, gridH, colWidth,
            colLeft, sumW);
    }

    /** True for a plain or enchanted book: its row offers the random-enchantment range. */
    static boolean isBook(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id != null && ContainerContentsEnchants.isBookId(id);
    }

    /**
     * True if the item identified by {@code itemId} has a durability bar
     * (i.e. {@link ItemStack#isDamageableItem()}). Returns {@code false} for
     * unknown / air / non-damageable items.
     */
    static boolean isDamageable(String itemId) {
        Item item = resolveItem(itemId);
        return item != null && new ItemStack(item).isDamageableItem();
    }

    /**
     * True if the item identified by {@code itemId} can carry vanilla
     * enchantments ({@link ItemStack#isEnchantable()}). Books are enchantable.
     */
    static boolean isEnchantable(String itemId) {
        Item item = resolveItem(itemId);
        return item != null && new ItemStack(item).isEnchantable();
    }

    /**
     * Icon id for an entry row. A random-potion placeholder whose Form is pinned shows the
     * pinned vanilla bottle (potion / splash / lingering) so the row reads at a glance;
     * everything else shows its own item.
     */
    static String entryIconId(ContainerContentsSyncPacket.Entry entry) {
        if (!isRandomPotionPlaceholder(entry.itemId())) return entry.itemId();
        Item pinned = games.brennan.dungeontrain.editor.PotionForm.byOrdinal(entry.potionForm()).item();
        return pinned == null ? entry.itemId() : BuiltInRegistries.ITEM.getKey(pinned).toString();
    }

    /**
     * True for the {@code dungeontrain:random_potion} / {@code random_good_potion} /
     * {@code random_bad_potion} placeholders — the only entries that carry the
     * scale-with-distance toggle.
     */
    /** A shulker box of any colour: its sub-row is the Contents cell. */
    static boolean isShulkerBox(String itemId) {
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(itemId);
        return id != null && games.brennan.dungeontrain.editor.ContainerContentsEntry.isShulkerBox(id);
    }

    static boolean isRandomPotionPlaceholder(String itemId) {
        Item item = resolveItem(itemId);
        return item != null
            && (item == games.brennan.dungeontrain.registry.ModItems.RANDOM_POTION.get()
                || item == games.brennan.dungeontrain.registry.ModItems.RANDOM_GOOD_POTION.get()
                || item == games.brennan.dungeontrain.registry.ModItems.RANDOM_BAD_POTION.get());
    }

    /**
     * True for the placeholders whose pick can hold Potion of Luck ({@code random_potion} /
     * {@code random_good_potion}) — the entries that carry the Luck toggle.
     */
    static boolean hasLuckToggle(String itemId) {
        Item item = resolveItem(itemId);
        return item != null
            && (item == games.brennan.dungeontrain.registry.ModItems.RANDOM_POTION.get()
                || item == games.brennan.dungeontrain.registry.ModItems.RANDOM_GOOD_POTION.get());
    }

    private static Item resolveItem(String itemId) {
        if (itemId == null || itemId.isEmpty()) return null;
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null) return null;
        return BuiltInRegistries.ITEM.get(rl);
    }

    private static void drawSearch(PoseStack ps, MultiBufferSource buffer, Font font) {
        List<String> filtered = ContainerContentsMenu.filteredItemIds();
        int maxRows = ContainerContentsMenu.ROWS_PER_COLUMN * 4;
        int n = Math.min(filtered.size(), maxRows);
        int colCount = Math.max(1, (n + ContainerContentsMenu.ROWS_PER_COLUMN - 1) / ContainerContentsMenu.ROWS_PER_COLUMN);
        double panelW = Math.max(MIN_PANEL_WIDTH, colCount * SEARCH_COLUMN_WIDTH);
        int displayedRows = Math.min(n, ContainerContentsMenu.ROWS_PER_COLUMN);
        if (displayedRows == 0) displayedRows = 1;
        double gridH = displayedRows * ROW_HEIGHT;
        double panelH = HEADER_HEIGHT + TOOLBAR_HEIGHT + gridH;
        double halfW = panelW / 2.0;
        double halfH = panelH / 2.0;
        ContainerContentsMenu.Hit hovered = ContainerContentsMenu.hovered();

        drawQuad(ps, buffer, -halfW, -halfH, halfW, halfH, 0xC8000000);

        double headerTop = halfH;
        double headerBottom = halfH - HEADER_HEIGHT;
        double headerCY = (headerTop + headerBottom) / 2.0;
        double backCellW = 0.6;
        double backCellL = -halfW;
        double backCellR = backCellL + backCellW;
        boolean backHover = hovered.kind() == ContainerContentsMenu.CellKind.SEARCH_BACK;
        int backTint = backHover ? 0xC0FFCC33 : 0x6099CCFF;
        drawQuad(ps, buffer, backCellL + 0.01, headerBottom + 0.005,
            backCellR - 0.005, headerTop - 0.005, backTint);
        drawCenteredText(ps, buffer, font, MenuLang.t("common.back"),
            (backCellL + backCellR) / 2.0, headerCY,
            backHover ? 0xFF000000 : 0xFFFFFFFF);
        drawQuad(ps, buffer, backCellR + 0.005, headerBottom + 0.005,
            halfW, headerTop - 0.005, 0x4099CCFF);
        drawCenteredText(ps, buffer, font, MenuLang.t("container.add_title"),
            (backCellR + halfW) / 2.0, headerCY, 0xFF99CCFF);

        double searchTop = halfH - HEADER_HEIGHT;
        double searchBottom = searchTop - TOOLBAR_HEIGHT;
        double searchCY = (searchTop + searchBottom) / 2.0;
        boolean searchHover = hovered.kind() == ContainerContentsMenu.CellKind.SEARCH_FIELD;
        int searchTint = searchHover ? 0xB033FF99 : 0x60339966;
        drawQuad(ps, buffer, -halfW + 0.02, searchBottom + 0.01,
            halfW - 0.02, searchTop - 0.01, searchTint);
        String shown = MenuLang.t("common.search", ContainerContentsMenu.searchBuffer()) + "_";
        drawLeftText(ps, buffer, font, shown, -halfW + 0.06, searchCY, 0xFFFFFFFF);

        double colActualW = panelW / colCount;
        double gridTop = searchBottom;
        for (int i = 0; i < n; i++) {
            int col = i / ContainerContentsMenu.ROWS_PER_COLUMN;
            int row = i % ContainerContentsMenu.ROWS_PER_COLUMN;
            double colXL = -halfW + col * colActualW;
            double colXR = colXL + colActualW;
            double rowTop = gridTop - row * ROW_HEIGHT;
            double rowBottom = rowTop - ROW_HEIGHT;
            double rowCY = (rowTop + rowBottom) / 2.0;
            boolean isHover = hovered.kind() == ContainerContentsMenu.CellKind.SEARCH_RESULT && hovered.index() == i;
            int tint = isHover ? 0xC0FFCC33 : (i % 2 == 0 ? 0x30FFFFFF : 0x18FFFFFF);
            drawQuad(ps, buffer, colXL + 0.01, rowBottom + 0.005,
                colXR - 0.01, rowTop - 0.005, tint);
            int textColour = isHover ? 0xFF000000 : 0xFFFFFFFF;
            drawLeftText(ps, buffer, font, filtered.get(i), colXL + 0.04, rowCY, textColour);
        }
    }

    /**
     * Row label for an entry: the short item id, plus the stored potion in parentheses for a
     * potion entry so "potion (healing)" and "potion (water)" are told apart at a glance, and the
     * stored book's title for a signed-book entry (or its enchantments for an enchanted-book one).
     */
    static String entryLabel(ContainerContentsSyncPacket.Entry entry) {
        String base = shortenItemLabel(entry.itemId());
        if (entry.hasBook()) return base + " (" + entry.bookTitle() + ")";
        if (!entry.hasPotion()) return base;
        return base + " (" + shortenItemLabel(entry.potionId()) + ")";
    }

    /** Drop {@code modid:} prefix for the row label. */
    static String shortenItemLabel(String itemId) {
        if (itemId == null) return "";
        int colon = itemId.indexOf(':');
        return colon >= 0 ? itemId.substring(colon + 1) : itemId;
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
            games.brennan.dungeontrain.client.menu.WorldPanelLayer.textMode(), 0, LightTexture.FULL_BRIGHT);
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
            games.brennan.dungeontrain.client.menu.WorldPanelLayer.textMode(), 0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    static void drawQuad(PoseStack ps, MultiBufferSource buffer,
                         double x1, double y1, double x2, double y2, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        VertexConsumer vc = buffer.getBuffer(PANEL_QUAD);
        Matrix4f mat = ps.last().pose();
        vc.addVertex(mat, (float) x1, (float) y1, 0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y1, 0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x2, (float) y2, 0).setColor(r, g, b, a);
        vc.addVertex(mat, (float) x1, (float) y2, 0).setColor(r, g, b, a);
    }
}
