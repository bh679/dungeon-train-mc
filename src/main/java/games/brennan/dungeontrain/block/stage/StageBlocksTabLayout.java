package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.block.stage.StageStoneFamily.StoneKind;
import games.brennan.dungeontrain.template.StagePalette;

import java.util.ArrayList;
import java.util.List;

/**
 * How the Stage Blocks (and Track Stage Blocks) creative tabs are laid out, each group starting at
 * the left edge of a row: the wood solids with their stairs and slab, the wood fittings, the furniture and shelf (Stage Blocks only), the stone
 * kinds two to a row (block, stairs, slab, wall — a blank slot between the pair, so the shapes line
 * up as columns), terracotta beside concrete, glass, then the numbered blocks and shapes as one run
 * along the bottom.
 *
 * <p>The tab's contents carry the placeholders in this order; the blank slots cannot live there (a
 * tab rejects empty stacks), so the creative screen pads its own item list —
 * {@code mixin.client.CreativeStageBlocksLayoutMixin}.</p>
 */
public final class StageBlocksTabLayout {

    /** Slots per row of the creative item grid. */
    public static final int COLUMNS = 9;

    /** A deliberately blank slot inside a row. */
    public static final String GAP = "";

    private static final List<List<String>> ROWS = buildRows("stage_");

    /** The Track Stage Blocks tab's rows: the same layout under {@code trackstage_}. */
    private static final List<List<String>> TRACK_ROWS = buildRows(TrackStagePlaceholderBlocks.PREFIX);

    private StageBlocksTabLayout() {}

    /**
     * The grid row by row, top to bottom: placeholder names (no namespace) and {@link #GAP}s. No row
     * exceeds {@link #COLUMNS}; a short row is blank to its end.
     */
    public static List<List<String>> rows() {
        return ROWS;
    }

    /** Every placeholder name in grid order — the order the tab lists its items in. */
    public static List<String> names() {
        return names(ROWS);
    }

    /** {@link #names()} for the Track Stage Blocks tab. */
    public static List<String> trackNames() {
        return names(TRACK_ROWS);
    }

    /** {@link #rows()} for the Track Stage Blocks tab. */
    public static List<List<String>> trackRows() {
        return TRACK_ROWS;
    }

    private static List<String> names(List<List<String>> rows) {
        List<String> out = new ArrayList<>();
        for (List<String> row : rows) {
            for (String cell : row) {
                if (!cell.equals(GAP)) out.add(cell);
            }
        }
        return out;
    }

    /**
     * {@code items} — one per placeholder, in {@link #names()} order — spread over the grid with
     * {@code blank} in every gap and at the end of each short row. Returned unchanged when the count
     * does not match the layout, so a filtered list is never mis-aligned.
     */
    public static <T> List<T> padded(List<T> items, T blank) {
        return padded(ROWS, items, blank);
    }

    /** {@link #padded} for the Track Stage Blocks tab. */
    public static <T> List<T> trackPadded(List<T> items, T blank) {
        return padded(TRACK_ROWS, items, blank);
    }

    private static <T> List<T> padded(List<List<String>> rows, List<T> items, T blank) {
        if (items.size() != names(rows).size()) return items;
        List<T> out = new ArrayList<>(rows.size() * COLUMNS);
        int next = 0;
        for (List<String> row : rows) {
            for (int i = 0; i < COLUMNS; i++) {
                boolean filled = i < row.size() && !row.get(i).equals(GAP);
                out.add(filled ? items.get(next++) : blank);
            }
        }
        return out;
    }

    private static List<List<String>> buildRows(String px) {
        List<List<String>> rows = new ArrayList<>();

        List<String> numbered = new ArrayList<>();
        for (int i = 1; i <= StagePalette.SOLID_SLOTS; i++) numbered.add(px + "block_" + i);
        for (int i = 1; i <= StagePalette.STAIRS_SLOTS; i++) numbered.add(px + "stairs_" + i);
        for (int i = 1; i <= StagePalette.SLAB_SLOTS; i++) numbered.add(px + "slab_" + i);
        numbered.add(px + "button");
        numbered.add(px + "pressure_plate");

        rows.add(List.of(px + "log", px + "stripped_log", px + "wood", px + "stripped_wood",
            px + "planks", px + "leaves", px + "wood_stairs", px + "wood_slab"));
        List<String> fittings = new ArrayList<>(List.of(px + "fence", px + "fence_gate", px + "wood_button",
            px + "wood_pressure_plate", px + "door", px + "trapdoor"));
        // Signs: the carriage set only, like the furniture.
        if (px.equals("stage_")) fittings.addAll(StagePlaceholderBlocks.SIGNS);
        rows.add(fittings);

        // Furniture and shelf: the carriage set only.
        if (px.equals("stage_")) {
            List<String> f = StagePlaceholderBlocks.FURNITURE;
            // Seats, the shelf, then the two Stage Cushion items (not placeholders: see StageCushionItem).
            rows.add(pair(pair(f.subList(0, 3), f.subList(3, 4)),
                games.brennan.dungeontrain.item.StageCushionItem.NAMES));
        }

        List<List<String>> stones = new ArrayList<>();
        for (StoneKind kind : StoneKind.values()) {
            String base = PlaceholderBlockSet.stoneName(px, kind);
            stones.add(List.of(base, base + "_stairs", base + "_slab", base + "_wall"));
        }
        for (int i = 0; i < stones.size(); i += 2) {
            rows.add(i + 1 < stones.size() ? pair(stones.get(i), stones.get(i + 1)) : stones.get(i));
        }

        List<String> terracotta = new ArrayList<>();
        List<String> concrete = new ArrayList<>();
        for (String role : StagePlaceholderBlocks.COLOUR_ROLES) {
            terracotta.add(px + "terracotta_" + role);
            concrete.add(px + "concrete_" + role);
        }
        terracotta.add(px + "glazed_terracotta");
        rows.add(pair(terracotta, concrete));

        List<String> glass = new ArrayList<>();
        for (String role : StagePlaceholderBlocks.GLASS_ROLES) glass.add(px + "glass_" + role);
        for (String role : StagePlaceholderBlocks.GLASS_ROLES) glass.add(px + "glass_pane_" + role);
        // Only the carriage set has a pedestal; it sits after the glass.
        rows.add(px.equals("stage_") ? pair(glass, List.of(StagePlaceholderBlocks.PEDESTAL)) : glass);

        // The numbered blocks and their shapes last, along the bottom of the tab.
        for (int from = 0; from < numbered.size(); from += COLUMNS) {
            rows.add(numbered.subList(from, Math.min(from + COLUMNS, numbered.size())));
        }

        List<List<String>> out = new ArrayList<>();
        for (List<String> row : rows) out.add(List.copyOf(row));
        return List.copyOf(out);
    }

    /** Two groups on one row with a {@link #GAP} between them. */
    private static List<String> pair(List<String> left, List<String> right) {
        List<String> row = new ArrayList<>(left);
        row.add(GAP);
        row.addAll(right);
        return row;
    }
}
