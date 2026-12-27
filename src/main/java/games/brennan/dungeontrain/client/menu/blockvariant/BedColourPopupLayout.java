package games.brennan.dungeontrain.client.menu.blockvariant;

import games.brennan.dungeontrain.client.menu.MenuLang;
import games.brennan.dungeontrain.editor.VariantBedColours;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;

import java.util.ArrayList;
import java.util.List;

/**
 * Geometry + labels of the Z menu's Colours popup for one white bed row — opened from the same pill
 * slot as Grow (a bed never grows), drawn with the Grow popup's {@link GrowthPopupLayout.Row}s.
 *
 * <p>A 4×4 grid of dye swatches in {@link DyeColor} id order: section {@code r}, option {@code c}
 * is colour {@code r * 4 + c}. A click switches that colour on or off; the last one left on stays
 * on. The renderer paints each button in its dye's colour ({@link #swatchColour}).</p>
 *
 * <p>A white cushion row's popup is the same grid with one more row under it: the stage's accent and
 * second accent ({@link #STAGE_SECTION}), painted in the editor stage's own colours.</p>
 */
final class BedColourPopupLayout {

    static final int COLUMNS = 4;
    static final int ROWS = DyeColor.values().length / COLUMNS;

    private BedColourPopupLayout() {}

    /** Section of the stage row a cushion's popup adds under the grid. */
    static final int STAGE_SECTION = ROWS;

    /** Stage colours on the stage row: the accent, then the second accent. */
    static final int STAGE_OPTIONS = 2;

    /**
     * The grid's rows, top to bottom; the first carries the label. Grid buttons have no text. With
     * {@code stage} (a cushion row) a last row holds the two stage colours.
     */
    static List<GrowthPopupLayout.Row> rows(double panelW, double halfH, boolean stage) {
        double left = Math.max(-panelW / 2.0 + GrowthPopupLayout.PAD, -GrowthPopupLayout.POPUP_WIDTH / 2.0);
        double base = halfH + 2 * GrowthPopupLayout.PAD;
        int total = ROWS + (stage ? 1 : 0);
        List<GrowthPopupLayout.Row> rows = new ArrayList<>(total);
        for (int r = 0; r < total; r++) {
            boolean stageRow = r == STAGE_SECTION;
            String[] buttons = new String[stageRow ? STAGE_OPTIONS : COLUMNS];
            java.util.Arrays.fill(buttons, "");
            double bottom = base + (total - 1 - r) * GrowthPopupLayout.ROW_HEIGHT;
            String label = r == 0 ? MenuLang.t("block_variant.bed_colours")
                : stageRow ? MenuLang.t("block_variant.cushion_stage") : "";
            rows.add(new GrowthPopupLayout.Row(r, label,
                buttons, -1, left, left + GrowthPopupLayout.POPUP_WIDTH,
                bottom, bottom + GrowthPopupLayout.ROW_HEIGHT));
        }
        return rows;
    }

    /** True for the stage row of a cushion's popup. */
    static boolean isStageSection(int section) {
        return section == STAGE_SECTION;
    }

    /**
     * The dye stage colour {@code index} is for the editor's effective stage, read off what the
     * matching stage glass resolves to; null with no stage in scope.
     */
    @org.jetbrains.annotations.Nullable
    static DyeColor stageColour(int index) {
        String glass = games.brennan.dungeontrain.client.menu.ClientStagePalette.resolved(
            "stage_glass_" + games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.GLASS_ROLES.get(index));
        if (glass == null) return null;
        String path = glass.substring(glass.indexOf(':') + 1);
        String suffix = "_stained_glass";
        if (!path.endsWith(suffix)) return null;
        return DyeColor.byName(path.substring(0, path.length() - suffix.length()), null);
    }

    /** The colour a grid button stands for (not the stage row). */
    static DyeColor colour(int section, int option) {
        return DyeColor.byId(section * COLUMNS + option);
    }

    /** Whether the grid button is one of the row's enabled colours. */
    static boolean isSelected(VariantBedColours colours, GrowthPopupLayout.Row row, int option) {
        if (isStageSection(row.section())) return colours.hasStage(option);
        return colours.has(colour(row.section(), option));
    }

    /** Opaque ARGB fill for a swatch: the dye's text colour. */
    static int swatchColour(DyeColor colour) {
        return 0xFF000000 | colour.getTextColor();
    }

    /** A tick colour that reads on {@code colour}'s swatch: black on light dyes, white on dark ones. */
    static int tickColour(DyeColor colour) {
        int rgb = colour.getTextColor();
        int luma = (((rgb >> 16) & 0xFF) * 299 + ((rgb >> 8) & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
        return luma > 140 ? 0xFF000000 : 0xFFFFFFFF;
    }

    /** Row pill label: the colour's name when one is on (White by default), else {@code N col}. */
    static String shortLabel(VariantBedColours colours) {
        if (colours.count() == 1 && colours.colours().isEmpty()) {
            return MenuLang.t("block_variant.cushion_stage_n", colours.hasStage(0) ? 1 : 2);
        }
        if (colours.count() == 1) {
            return Component.translatable("color.minecraft." + colours.colours().get(0).getSerializedName()).getString();
        }
        return MenuLang.t("block_variant.bed_colours_count", colours.count());
    }
}
