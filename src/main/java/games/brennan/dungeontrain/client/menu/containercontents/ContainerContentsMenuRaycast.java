package games.brennan.dungeontrain.client.menu.containercontents;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.ContainerContentsSyncPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/**
 * Camera-ray hover detection for {@link ContainerContentsMenu}. Mirrors
 * {@link games.brennan.dungeontrain.client.menu.blockvariant.BlockVariantMenuRaycast}
 * with a simplified per-row layout (no rotation columns, no lock).
 */
public final class ContainerContentsMenuRaycast {

    private static final double MAX_REACH = 12.0;

    private ContainerContentsMenuRaycast() {}

    public static void updateHovered() {
        if (!ContainerContentsMenu.isActive() || ContainerContentsMenu.localPos() == null) {
            ContainerContentsMenu.setHovered(ContainerContentsMenu.Hit.NONE);
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 rayOrigin = camera.getPosition();
        Vector3f lookF = camera.getLookVector();
        Vec3 rayDir = new Vec3(lookF.x, lookF.y, lookF.z);

        Vec3 anchor = ContainerContentsMenu.anchorPos();
        Vec3 right = ContainerContentsMenu.anchorRight();
        Vec3 up = ContainerContentsMenu.anchorUp();
        Vec3 normal = ContainerContentsMenu.anchorNormal();

        Vec3 offset = rayOrigin.subtract(anchor);
        double oz = offset.dot(normal);
        double dz = rayDir.dot(normal);
        if (Math.abs(dz) < 1.0e-6) {
            ContainerContentsMenu.setHovered(ContainerContentsMenu.Hit.NONE);
            return;
        }
        double t = -oz / dz;
        if (t < 0 || t > MAX_REACH) {
            ContainerContentsMenu.setHovered(ContainerContentsMenu.Hit.NONE);
            return;
        }

        double ox = offset.dot(right);
        double oy = offset.dot(up);
        double dx = rayDir.dot(right);
        double dy = rayDir.dot(up);
        double hitX = ox + t * dx;
        double hitY = oy + t * dy;

        // Match the world-space scale applied uniformly by
        // {@link ContainerContentsMenuRenderer}.
        double worldScale = ClientDisplayConfig.getWorldspaceScale();
        if (worldScale != 1.0) {
            hitX /= worldScale;
            hitY /= worldScale;
        }

        ContainerContentsMenu.setHovered(hitFor(hitX, hitY));
    }

    /** The cell at these panel-local coordinates on whichever face of the panel is up. */
    static ContainerContentsMenu.Hit hitFor(double hitX, double hitY) {
        return switch (ContainerContentsMenu.screen()) {
            case ROOT -> rootHit(hitX, hitY);
            case BOOK_ENCHANTS -> BookEnchantListPanel.hit(hitX, hitY);
            default -> searchHit(hitX, hitY);
        };
    }

    /**
     * Which cell sits at these panel-local coordinates on the root panel. Pure — the raycast
     * above only produces the pair, and the screen-space host produces the same pair from the
     * mouse cursor, so both modes resolve hover and clicks through this one function.
     */
    static ContainerContentsMenu.Hit rootHit(double hitX, double hitY) {
        List<ContainerContentsSyncPacket.Entry> entries = ContainerContentsMenu.entries();
        int n = entries.size();
        int colCount = Math.max(1, (n + ContainerContentsMenu.ROWS_PER_COLUMN - 1) / ContainerContentsMenu.ROWS_PER_COLUMN);
        // Single source of truth for the grid geometry — column widths vary with
        // which rows are expanded, so the renderer's layout is what decides them.
        ContainerContentsMenuRenderer.EntryLayout layout = ContainerContentsMenuRenderer.computeLayout(entries, colCount);
        double panelW = layout.panelWidth();
        double gridH = layout.gridHeight();
        double linkH = ContainerContentsMenuRenderer.topRowsHeight();
        double panelH = ContainerContentsMenuRenderer.HEADER_HEIGHT + linkH + ContainerContentsMenuRenderer.TOOLBAR_HEIGHT + gridH;
        double halfW = panelW / 2.0;
        double halfH = panelH / 2.0;

        if (hitX < -halfW || hitX > halfW || hitY < -halfH || hitY > halfH) {
            return ContainerContentsMenu.Hit.NONE;
        }

        double headerBottom = halfH - ContainerContentsMenuRenderer.HEADER_HEIGHT;
        double linkBottom = headerBottom - linkH;
        double toolbarBottom = linkBottom - ContainerContentsMenuRenderer.TOOLBAR_HEIGHT;

        if (hitY > headerBottom) return ContainerContentsMenu.Hit.NONE;

        // Link sub-row (only when linked) — main strip = LINK_INDICATOR, right cell = LINK_UNLINK.
        double linkRowBottom = headerBottom
            - (ContainerContentsMenuRenderer.hasLinkRow() ? ContainerContentsMenuRenderer.LINK_ROW_HEIGHT : 0.0);
        if (ContainerContentsMenuRenderer.hasLinkRow() && hitY > linkRowBottom) {
            double unlinkL = halfW - ContainerContentsMenuRenderer.LINK_UNLINK_WIDTH;
            if (hitX >= unlinkL) {
                return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.LINK_UNLINK, -1);
            }
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.LINK_INDICATOR, -1);
        }
        // Tier tabs (only on a vault), the last of the top rows: left half Basic, right half Best.
        double tierTop = ContainerContentsMenuRenderer.tierRowTop(halfH);
        if (ContainerContentsMenuRenderer.hasTierRow() && hitY > linkBottom && hitY <= tierTop) {
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.TIER_TAB, hitX < 0 ? 0 : 1);
        }
        // Vault Key row (only on a vault), below the link row.
        if (ContainerContentsMenuRenderer.hasVaultKeyRow() && hitY > linkBottom) {
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.VAULT_KEY, -1);
        }

        // Toolbar — 6 cells: Add | Save | FillMin | FillMax | Clear | X
        if (hitY > toolbarBottom) {
            double cellW = panelW / 6.0;
            int idx = (int) Math.floor((hitX + halfW) / cellW);
            if (idx < 0) idx = 0;
            if (idx > 5) idx = 5;
            ContainerContentsMenu.CellKind kind = switch (idx) {
                case 0 -> ContainerContentsMenu.CellKind.ADD;
                case 1 -> ContainerContentsMenu.CellKind.SAVE;
                case 2 -> ContainerContentsMenu.CellKind.FILL_MIN;
                case 3 -> ContainerContentsMenu.CellKind.FILL_MAX;
                case 4 -> ContainerContentsMenu.CellKind.CLEAR;
                default -> ContainerContentsMenu.CellKind.CLOSE;
            };
            return new ContainerContentsMenu.Hit(kind, -1);
        }

        // Grid — variable row height. Find which entry contains hitY by
        // walking the column's entries and accumulating their heights.
        double gridTop = toolbarBottom;
        double yFromGridTop = gridTop - hitY;
        if (yFromGridTop < 0 || yFromGridTop > gridH) return ContainerContentsMenu.Hit.NONE;
        int col = columnAt(layout, hitX + halfW);
        if (col < 0) return ContainerContentsMenu.Hit.NONE;
        double colActualW = layout.colWidth()[col];
        int colStart = col * ContainerContentsMenu.ROWS_PER_COLUMN;
        int colEnd = Math.min(n, colStart + ContainerContentsMenu.ROWS_PER_COLUMN);
        int idx = -1;
        for (int i = colStart; i < colEnd; i++) {
            boolean hasSub = layout.hasSubRow(i);
            double h = hasSub
                ? ContainerContentsMenuRenderer.ENTRY_BLOCK_HEIGHT
                : ContainerContentsMenuRenderer.ROW_HEIGHT;
            if (yFromGridTop >= layout.rowDispTop()[i]
                && yFromGridTop < layout.rowDispTop()[i] + h) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return ContainerContentsMenu.Hit.NONE;

        boolean showDur = layout.showDur()[idx];
        boolean showEnch = layout.showEnch()[idx];
        boolean showScale = layout.showScale()[idx];
        double yWithinBlock = yFromGridTop - layout.rowDispTop()[idx];
        boolean inSubRow = layout.hasSubRow(idx) && yWithinBlock > ContainerContentsMenuRenderer.ROW_HEIGHT;

        double colXL = -halfW + layout.colLeft()[col];
        double colXR = colXL + colActualW;

        if (inSubRow) {
            // Sub-row cells are positioned in a 4-cell layout regardless of
            // applicability — cells for the non-applicable effect are simply
            // not interactive (raycast returns NONE there).
            double subCellW = (colActualW - 0.02) / 4.0;
            double dur1L = colXL + 0.01;
            double dur1R = dur1L + subCellW;
            double dur2R = dur1R + subCellW;
            double ench1R = dur2R + subCellW;
            if (layout.showContents()[idx]) {
                return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_CONTENTS, idx);
            }
            if (showScale) {
                // Random-potion placeholder: scale toggle on the left half, bottle form on the right.
                // Placeholders that can roll Luck split the left half: scale, then the Luck toggle.
                if (hitX > dur1R && hitX <= dur2R && idx < ContainerContentsMenu.entries().size()
                    && ContainerContentsMenuRenderer.hasLuckToggle(ContainerContentsMenu.entries().get(idx).itemId())) {
                    return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_LUCK_TOGGLE, idx);
                }
                return hitX <= dur2R
                    ? new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_SCALE_TOGGLE, idx)
                    : new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_POTION_FORM, idx);
            }
            boolean showBookEnch = layout.showBookEnch()[idx];
            boolean bookOn = showBookEnch && idx < ContainerContentsMenu.entries().size()
                && ContainerContentsMenu.entries().get(idx).hasRandomBookEnchants();
            // A book's range, when on, takes the sub-row: Enchants, Level, then the List button in
            // place of the random-enchant toggle and %, which are not drawn.
            if (bookOn) {
                ContainerContentsMenu.CellKind kind = hitX <= dur1R ? ContainerContentsMenu.CellKind.ENTRY_BOOK_ENCH
                    : hitX <= dur2R ? ContainerContentsMenu.CellKind.ENTRY_BOOK_LEVEL
                    : ContainerContentsMenu.CellKind.ENTRY_BOOK_LIST;
                return new ContainerContentsMenu.Hit(kind, idx);
            }
            if (showBookEnch && hitX <= dur2R) {
                return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_BOOK_ENCH, idx);
            }
            if (hitX <= dur1R) {
                return showDur
                    ? new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_RAND_DUR_TOGGLE, idx)
                    : ContainerContentsMenu.Hit.NONE;
            }
            if (hitX <= dur2R) {
                return showDur
                    ? new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_DUR_CHANCE, idx)
                    : ContainerContentsMenu.Hit.NONE;
            }
            if (hitX <= ench1R) {
                return showEnch
                    ? new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_RAND_ENCH_TOGGLE, idx)
                    : ContainerContentsMenu.Hit.NONE;
            }
            return showEnch
                ? new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_ENCH_CHANCE, idx)
                : ContainerContentsMenu.Hit.NONE;
        }

        // Top strip layout (right-to-left): [×] [slot] [weight] [count] [name]
        double xR = colXR;
        double xCellL = xR - ContainerContentsMenuRenderer.X_CELL_WIDTH;
        double slotR = xCellL;
        double slotL = slotR - ContainerContentsMenuRenderer.SLOT_CELL_WIDTH;
        double weightR = slotL;
        double weightL = weightR - ContainerContentsMenuRenderer.WEIGHT_CELL_WIDTH;
        double countR = weightL;
        double countL = countR - ContainerContentsMenuRenderer.COUNT_CELL_WIDTH;
        double pctL = countL - ContainerContentsMenuRenderer.percentCellWidth();

        if (hitX >= xCellL) return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_REMOVE_X, idx);
        if (hitX >= slotL && hitX <= slotR)
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_SLOT_ASSIGN, idx);
        if (hitX >= weightL && hitX <= weightR)
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_WEIGHT_PLUS, idx);
        if (hitX >= countL && hitX <= countR)
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_COUNT_PLUS, idx);
        if (hitX >= pctL && hitX < countL)
            return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_PERCENT, idx);
        // Everything left of the % cell is the icon cell — which, on an
        // expanded row, also covers the revealed name.
        return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.ENTRY_ICON, idx);
    }

    /**
     * Index of the column containing {@code xFromLeft} (distance from the panel's
     * left edge), or -1 when the point falls outside every column.
     */
    private static int columnAt(ContainerContentsMenuRenderer.EntryLayout layout, double xFromLeft) {
        double[] widths = layout.colWidth();
        for (int c = 0; c < widths.length; c++) {
            double left = layout.colLeft()[c];
            if (xFromLeft >= left && xFromLeft < left + widths[c]) return c;
        }
        return -1;
    }

    /** {@link #rootHit} for the Add-search panel. */
    static ContainerContentsMenu.Hit searchHit(double hitX, double hitY) {
        List<String> filtered = ContainerContentsMenu.filteredItemIds();
        int maxRows = ContainerContentsMenu.ROWS_PER_COLUMN * 4;
        int n = Math.min(filtered.size(), maxRows);
        int colCount = Math.max(1, (n + ContainerContentsMenu.ROWS_PER_COLUMN - 1) / ContainerContentsMenu.ROWS_PER_COLUMN);
        double panelW = Math.max(ContainerContentsMenuRenderer.MIN_PANEL_WIDTH, colCount * ContainerContentsMenuRenderer.SEARCH_COLUMN_WIDTH);
        int displayedRows = Math.min(n, ContainerContentsMenu.ROWS_PER_COLUMN);
        if (displayedRows == 0) displayedRows = 1;
        double gridH = displayedRows * ContainerContentsMenuRenderer.ROW_HEIGHT;
        double panelH = ContainerContentsMenuRenderer.HEADER_HEIGHT + ContainerContentsMenuRenderer.TOOLBAR_HEIGHT + gridH;
        double halfW = panelW / 2.0;
        double halfH = panelH / 2.0;
        if (hitX < -halfW || hitX > halfW || hitY < -halfH || hitY > halfH) return ContainerContentsMenu.Hit.NONE;
        double headerBottom = halfH - ContainerContentsMenuRenderer.HEADER_HEIGHT;
        double searchBottom = headerBottom - ContainerContentsMenuRenderer.TOOLBAR_HEIGHT;
        if (hitY > headerBottom) {
            double backCellL = -halfW;
            double backCellR = backCellL + 0.6;
            if (hitX >= backCellL && hitX <= backCellR)
                return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.SEARCH_BACK, -1);
            return ContainerContentsMenu.Hit.NONE;
        }
        if (hitY > searchBottom) return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.SEARCH_FIELD, -1);
        double yFromGridTop = searchBottom - hitY;
        if (yFromGridTop < 0 || yFromGridTop > gridH) return ContainerContentsMenu.Hit.NONE;
        double colActualW = panelW / colCount;
        int row = (int) Math.floor(yFromGridTop / ContainerContentsMenuRenderer.ROW_HEIGHT);
        int col = (int) Math.floor((hitX + halfW) / colActualW);
        if (col < 0 || col >= colCount) return ContainerContentsMenu.Hit.NONE;
        int idx = col * ContainerContentsMenu.ROWS_PER_COLUMN + row;
        if (idx >= n) return ContainerContentsMenu.Hit.NONE;
        return new ContainerContentsMenu.Hit(ContainerContentsMenu.CellKind.SEARCH_RESULT, idx);
    }
}
