package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.menu.MenuLang;
import games.brennan.dungeontrain.client.EditorStatusHudOverlay;
import games.brennan.dungeontrain.client.builder.TemplateSummary;
import games.brennan.dungeontrain.client.menu.CommandMenuEntry;
import games.brennan.dungeontrain.client.menu.MenuRowPainter;
import games.brennan.dungeontrain.client.menu.MenuScreen;
import games.brennan.dungeontrain.client.menu.StagePickerScreen;
import games.brennan.dungeontrain.client.menu.TunnelGroupPickerScreen;
import games.brennan.dungeontrain.client.menu.plot.EditorPlotTeleport;
import games.brennan.dungeontrain.editor.PlotCategory;
import games.brennan.dungeontrain.editor.TemplateCells;
import games.brennan.dungeontrain.editor.TemplateLoot;
import games.brennan.dungeontrain.net.EditorPlotLabelsPacket;
import games.brennan.dungeontrain.net.EditorRosterPacket;
import games.brennan.dungeontrain.net.EditorTypeMenusPacket;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;

/**
 * What the selected build is, and where you change it.
 *
 * <p>The sheet is the editing surface rather than a read-out with a matching set of controls
 * underneath. A weight, a level bound, a phase and a room's dimensions are all edited on the line
 * that shows them: click a number to nudge it up (shift-click down, cmd-click to type over it),
 * click a phase letter to toggle it, and the weight carries its own pair of nudge buttons besides.
 * The pane used to show each of those twice — once as a fact and once as a stepper row — and the
 * two could disagree.</p>
 *
 * <p>Command strings are never written here. Every editable cell takes its command from the same
 * builders the old menu's rows use ({@code EditorMenuScreen.weightRowFor} and friends), read
 * back out of the row they return, so the two surfaces cannot drift apart.</p>
 */
public final class TemplateDataSheet {

    static final int LABEL = 0xFFFFEEBB;
    static final int VALUE = 0xFFFFFFFF;
    static final int VALUE_OFF = 0x70FFFFFF;
    static final int LINE_H = 10;
    static final int CELL_GAP = 3;
    static final int LABEL_GAP = 6;
    /** An item icon's side: shrunk from a slot's 16 so an icon row is a text row's height. */
    static final int ICON = 9;
    /** The corner mark on an icon that may not spawn — a variant's loot block. */
    static final int VARIANT_MARK = 0xFFB070FF;

    /** What clicking an editable cell does. */
    public sealed interface Action {
        /** Type a value over the cell; the command is {@code prefix + " " + typed}. */
        record Type(String prefix) implements Action {}

        /** Run a command and leave the menu open. */
        record Run(String command) implements Action {}

        /**
         * A number: click runs {@code inc}, shift- or right-click runs {@code dec}, and cmd-click
         * types a value over the cell with {@code prefix} — the same three gestures as every editor
         * number ({@link games.brennan.dungeontrain.client.menu.number.NumberStepper}). A blank typed
         * value on an {@code allowAll} cell sends {@code -1}, "no limit".
         */
        record Step(String prefix, String dec, String inc, boolean allowAll) implements Action {
            Step(String prefix, String dec, String inc) {
                this(prefix, dec, inc, false);
            }

            static Step of(Stepper stepper) {
                return new Step(stepper.prefix(), stepper.dec(), stepper.inc(), stepper.allowAll());
            }

            /** This cell as a field whose commands go to {@code run}; typing is the caller's. */
            games.brennan.dungeontrain.client.menu.number.NumberField field(java.util.function.Consumer<String> run) {
                return new games.brennan.dungeontrain.client.menu.number.NumberField(prefix, 0,
                    Integer.MIN_VALUE, Integer.MAX_VALUE, allowAll,
                    () -> run.accept(inc), () -> run.accept(dec), v -> run.accept(prefix + " " + v));
            }
        }

        /** Open a screen as a modal. */
        record Open(MenuScreen screen) implements Action {}

        /**
         * Pick a builder from the relay and credit them; the command is
         * {@code prefix + " " + uuid + " " + name} (or {@code prefix + " none"} to clear).
         */
        record PickBuilder(String prefix) implements Action {}

        /** Turn the detail pane to its Loot page — every item the build can give. */
        record ShowLoot() implements Action {}

        /** Turn the detail pane to its Blocks page — every block the build uses, to swap. */
        record ShowBlocks() implements Action {}
    }

    /**
     * One run of text on a line, or one item icon.
     *
     * @param action null for plain text, which is never clickable
     * @param on     whether the cell reads as set — a phase that is off is dimmed; an icon that is
     *               off is one that may not spawn, and carries a corner mark
     * @param icon   drawn before {@code text} when present; an icon cell's text is its count, or
     *               empty for one
     * @param tipIcons items drawn as icons under the tooltip's text — a loot block's best items
     */
    public record Cell(String text, Action action, boolean on, String tooltip, ItemStack icon,
                       List<ItemStack> tipIcons) {
        public Cell {
            tipIcons = tipIcons == null ? List.of() : List.copyOf(tipIcons);
        }

        public static Cell plain(String text) {
            return new Cell(text, null, true, null, null, List.of());
        }

        /**
         * An item icon with its count beside it (none for a single one), read-only. The count is
         * normal-size text rather than a slot's corner number, which would be unreadable on an
         * icon this small.
         */
        public static Cell icon(ItemStack icon, int count, boolean on) {
            return new Cell(count > 1 ? Integer.toString(count) : "", null, on, null, icon.copyWithCount(1),
                List.of());
        }

        public Cell(String text, Action action, boolean on) {
            this(text, action, on, null, null, List.of());
        }

        public Cell withTooltip(String tooltip) {
            return new Cell(text, action, on, tooltip, icon, tipIcons);
        }

        public Cell withAction(Action action) {
            return new Cell(text, action, on, tooltip, icon, tipIcons);
        }

        public Cell withTipIcons(List<ItemStack> icons) {
            return new Cell(text, action, on, tooltip, icon, icons);
        }

        public boolean isIcon() {
            return icon != null && !icon.isEmpty();
        }
    }

    public record Line(String label, List<Cell> cells) {
        public static Line of(String label, String value) {
            return new Line(label, List.of(Cell.plain(value)));
        }
    }

    /** A cell with the rectangle it was drawn in, so a click finds what it sees. */
    public record Placed(Cell cell, InventoryEditorLayout.Rect rect) {}

    private TemplateDataSheet() {}

    // ------------------------------------------------------------------
    // Lines for an editor template
    // ------------------------------------------------------------------

    /**
     * The sheet for the selected template.
     *
     * @param roomRows the portal-room geometry rows, whose length, width and height become the
     *                 editable Size line; empty for every other category
     */
    public static List<Line> lines(EditorRosterIndex.Tile tile, String pathLabel, TemplateSummary summary,
                                   EditorRosterIndex.Provenance provenance, VariantKey key,
                                   List<CommandMenuEntry> roomRows) {
        List<Line> out = new ArrayList<>(6);
        if (tile == null) return out;
        EditorTypeMenusPacket.Variant v = tile.variant();
        String pending = EditorScreenLang.text(EditorScreenLang.SHEET_PENDING);

        out.add(builderLine(v, key, EditorStatusHudOverlay.isDevModeOn()));
        out.add(sizeLine(summary, roomRows, key, pending));
        Line shellSize = shellSizeLine(tile, key);
        if (shellSize != null) out.add(shellSize);
        Line pool = poolLine(tile, key);
        if (pool != null) out.add(pool);
        Line shellWins = shellWinsLine(tile, key);
        if (shellWins != null) out.add(shellWins);
        // A dimensional sub-variant's order, seen again and weight after the Xth visit are what an
        // author sets on it, so they ride up with Weight ahead of the read-only counts: the sheet
        // drops whatever runs past the pane's height, and those counts have pages of their own.
        List<Line> visits = VisitRulesLines.of(v, key);
        Line weight = withGroupsCell(weightLine(tile, key, pending), v, key);
        if (!visits.isEmpty()) {
            out.add(weight);
            out.addAll(visits);
        }
        out.add(blocksLine(summary, pending));
        out.add(lightsLine(summary, pending));
        out.add(lootLine(summary, pending));
        if (visits.isEmpty()) out.add(weight);
        Line buildingCategory = buildingCategoryLine(v, key);
        if (buildingCategory != null) out.add(buildingCategory);
        out.addAll(stageLines(v, key, pending));
        // After Stage: the sheet drops whatever runs past the pane's height, and the settings page
        // carries a Dates button too, so on a short pane this is the line to lose.
        Line dates = datesLine(v, key);
        if (dates != null) out.add(dates);
        out.add(Line.of(EditorScreenLang.text(EditorScreenLang.SHEET_SOURCE), sourceLabel(provenance)));
        // A labelled build is drawn under its label everywhere else on this screen; the id is what
        // every command and file is named by, so the sheet still shows it — but last. The sheet
        // drops whatever runs past the pane's height, and the id (also in the path above) is the
        // line to lose, not the editable Weight it used to push off the bottom.
        if (v.isLabelled()) {
            out.add(Line.of(EditorScreenLang.text(EditorScreenLang.SHEET_ID), v.name()));
        }
        return out;
    }

    /** Category: a building's category tab, a click opening the picker that moves it. Null for anything else. */
    static Line buildingCategoryLine(EditorTypeMenusPacket.Variant v, VariantKey key) {
        if (key == null || key.category() != PlotCategory.BUILDINGS) return null;
        var c = BuildingCategoryMenus.ofBuilding(v.name());
        String shown = c == null ? "-" : c.name();
        return new Line(EditorScreenLang.text(EditorScreenLang.BCAT_CATEGORY),
            List.of(new Cell(shown, new Action.Open(BuildingCategoryMenus.pickerScreen(v.name())), true)));
    }

    /**
     * Built by: who originally made this template.
     *
     * <p>Read-only in play. In dev mode the cell is a picker — a click opens the builder search and
     * the pick runs the kind's {@code builder} command — because crediting somebody is the
     * developer's call and the credit writes through to the source tree. Categories with no
     * {@code builder} verb (parts, tracks) show the value and nothing else.</p>
     */
    static Line builderLine(EditorTypeMenusPacket.Variant v, VariantKey key, boolean devMode) {
        return builderLine(v, devMode ? builderCommandPrefix(key) : null);
    }

    /** Built by: the credit, and — with a {@code builder} command prefix — the picker that sets it. */
    static Line builderLine(EditorTypeMenusPacket.Variant v, String prefix) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_BUILDER);
        String shown = v.hasBuilder() ? v.builderDisplay()
            : EditorScreenLang.text(EditorScreenLang.SHEET_BUILDER_NONE);
        if (prefix == null) return Line.of(label, shown);
        return new Line(label, List.of(new Cell(shown, new Action.PickBuilder(prefix), v.hasBuilder())
            .withTooltip(EditorScreenLang.text(EditorScreenLang.SHEET_BUILDER_TOOLTIP))));
    }

    /**
     * The {@code builder} command for {@code key}, minus its {@code <uuid> [name]} tail; null for a
     * category without the verb. Mirrors {@code EditorScreenActions.renameEntry}'s spellings: a room
     * is addressed as {@code <kind> <name>}, everything else by id.
     */
    static String builderCommandPrefix(VariantKey key) {
        if (key == null) return null;
        return key.category().command(PlotCategory.Verb.BUILDER, key.modelId(), key.modelName()).orElse(null);
    }

    /**
     * Size: a dimension's own box, or the train footprint every other build is cut to.
     *
     * <p>The two are different things wearing the same word. A room's box belongs to that room. A
     * carriage's does not belong to the carriage — it is the train's, shared by every carriage,
     * part and track in the world — so typing here resizes all of them, and the cell says so on
     * hover before it is touched.</p>
     */
    static Line sizeLine(TemplateSummary summary, List<CommandMenuEntry> roomRows, VariantKey key,
                         String pending) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_SIZE);
        List<Cell> roomCells = roomSizeCells(roomRows);
        if (!roomCells.isEmpty()) return new Line(label, roomCells);
        // A staged build is whatever size it arrived as — read from its own snapshot, not the train's.
        if (key != null && key.category() != null && key.category() != PlotCategory.PORTALS
                && key.category() != PlotCategory.WORKBENCH) {
            List<Cell> trainCells = trainSizeCells();
            if (!trainCells.isEmpty()) return new Line(label, trainCells);
        }
        if (summary == null || summary.isEmpty()) return Line.of(label, pending);
        var s = summary.declaredSize();
        return Line.of(label, s.getX() + " × " + s.getY() + " × " + s.getZ());
    }

    /** The size keys a carriage template can be, in the order the cells show them. */
    static final List<String> SHELL_SIZES = List.of("room", "half", "full");

    /**
     * The "carriage blocks win" switch — Off · On, the current one lit, each a click that sets it
     * ({@code editor shell-wins}). Null for anything but a carriage template that can hold contents.
     */
    static Line shellWinsLine(EditorRosterIndex.Tile tile, VariantKey key) {
        if (tile == null || key == null || key.category() != PlotCategory.CARRIAGES) return null;
        if (!tile.extras().hasShellWins()) return null;
        boolean on = tile.extras().shellWinsOn();
        String tip = EditorScreenLang.text(EditorScreenLang.SHEET_SHELL_WINS_TIP);
        String command = "dungeontrain editor shell-wins " + key.modelId() + " ";
        return new Line(EditorScreenLang.text(EditorScreenLang.SHEET_SHELL_WINS), List.of(
            new Cell(EditorScreenLang.text(EditorScreenLang.SHEET_SHELL_WINS_OFF),
                new Action.Run(command + "off"), !on).withTooltip(tip),
            new Cell(EditorScreenLang.text(EditorScreenLang.SHEET_SHELL_WINS_ON),
                new Action.Run(command + "on"), on).withTooltip(tip)));
    }

    /**
     * Carriage: Room · Half · Group — how long a carriage template is, the current one lit, each
     * cell a click that resizes it ({@code editor shell-size}). Null for anything but a carriage
     * template, or before the roster has said its size.
     */
    /**
     * Pool: Carriage · Whole · Contents — the lit cell is where this template lives, the other two
     * move it there at its own size (see {@link games.brennan.dungeontrain.editor.pool.PoolMove}).
     * Only top-level shells, whole carriages and contents have one; a sub-variant moves with its parent,
     * and a flatbed or portal shell keeps the shape the train cuts.
     */
    static Line poolLine(EditorRosterIndex.Tile tile, VariantKey key) {
        if (tile == null || key == null || key.isSubVariant()) return null;
        games.brennan.dungeontrain.editor.pool.Pool current = poolOf(key.category());
        if (current == null) return null;
        if (current == games.brennan.dungeontrain.editor.pool.Pool.CARRIAGE && !tile.extras().hasShellSize()) return null;
        String tip = EditorScreenLang.text(EditorScreenLang.SHEET_POOL_TIP);
        List<Cell> cells = new ArrayList<>(3);
        for (games.brennan.dungeontrain.editor.pool.Pool pool : games.brennan.dungeontrain.editor.pool.Pool.values()) {
            String name = EditorScreenLang.text(EditorScreenLang.poolName(pool));
            cells.add(new Cell(name, new Action.Run(poolMoveCommand(current, key.modelId(), pool)),
                pool == current).withTooltip(tip));
        }
        return new Line(EditorScreenLang.text(EditorScreenLang.SHEET_POOL), cells);
    }

    /** The pool a category's templates live in, or null for the categories with none. */
    public static games.brennan.dungeontrain.editor.pool.Pool poolOf(PlotCategory category) {
        return switch (category) {
            case CARRIAGES -> games.brennan.dungeontrain.editor.pool.Pool.CARRIAGE;
            case WHOLE, WHOLE_HALF, WHOLE_GROUP -> games.brennan.dungeontrain.editor.pool.Pool.WHOLE;
            case CONTENTS -> games.brennan.dungeontrain.editor.pool.Pool.CONTENTS;
            default -> null;
        };
    }

    /** The command that moves {@code id} from {@code from} to {@code to} under its own name. */
    public static String poolMoveCommand(games.brennan.dungeontrain.editor.pool.Pool from, String id,
                                         games.brennan.dungeontrain.editor.pool.Pool to) {
        return "dungeontrain editor pool-move " + from.key() + " " + id + " " + to.key();
    }

    static Line shellSizeLine(EditorRosterIndex.Tile tile, VariantKey key) {
        if (tile == null || key == null || key.category() != PlotCategory.CARRIAGES) return null;
        if (!tile.extras().hasShellSize()) return null;
        String current = tile.extras().shellSize();
        String tip = EditorScreenLang.text(EditorScreenLang.SHEET_SHELL_SIZE_TIP);
        List<Cell> cells = new ArrayList<>(SHELL_SIZES.size());
        for (String size : SHELL_SIZES) {
            String name = EditorScreenLang.text("gui.dungeontrain.editor_menu.size." + size);
            cells.add(new Cell(name, new Action.Run("dungeontrain editor shell-size " + key.modelId() + " " + size),
                size.equals(current)).withTooltip(tip));
        }
        return new Line(EditorScreenLang.text(EditorScreenLang.SHEET_SHELL_SIZE), cells);
    }

    /**
     * The train's own footprint as three typeable cells, or empty until the roster has arrived
     * with it.
     */
    private static List<Cell> trainSizeCells() {
        EditorRosterPacket.TrainSize dims = EditorRosterClient.index().trainSize();
        if (!dims.isKnown()) return List.of();
        String warning = EditorScreenLang.text(EditorScreenLang.SHEET_TRAIN_SIZE);
        List<Cell> cells = new ArrayList<>(5);
        cells.add(trainAxis("length", dims.length(), warning));
        cells.add(Cell.plain("×"));
        cells.add(trainAxis("width", dims.width(), warning));
        cells.add(Cell.plain("×"));
        cells.add(trainAxis("height", dims.height(), warning));
        return cells;
    }

    private static Cell trainAxis(String axis, int value, String warning) {
        return new Cell(Integer.toString(value),
            new Action.Type("dungeontrain editor size " + axis), true).withTooltip(warning);
    }

    /** The three room dimensions as number cells, read out of the rows the old menu builds. */
    private static List<Cell> roomSizeCells(List<CommandMenuEntry> roomRows) {
        List<Cell> cells = new ArrayList<>(5);
        for (CommandMenuEntry row : roomRows) {
            Stepper stepper = Stepper.of(row);
            if (stepper == null || !stepper.isRoomAxis()) continue;
            if (!cells.isEmpty()) cells.add(Cell.plain("×"));
            cells.add(new Cell(stepper.value(), Action.Step.of(stepper), true)
                .withTooltip(stepper.axisName() + "\n" + EditorScreenLang.text(EditorScreenLang.LAYOUT_WEIGHT_TIP)));
        }
        return cells;
    }

    /**
     * Blocks: the count, then the entity and container tallies each as a cell of its own.
     *
     * <p>Separate cells on purpose. {@link #place} drops a cell whole when it runs past the sheet's
     * right edge, and the pane can be as narrow as {@link InventoryEditorLayout#RIGHT_MIN_W}: as one
     * string, the first armour stand saved into a template pushed the value past that edge and the
     * whole count vanished. Split, the count always lands and only the trailing tallies give way.</p>
     */
    static Line blocksLine(TemplateSummary summary, String pending) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_BLOCKS);
        if (summary == null || summary.isEmpty()) return Line.of(label, pending);
        List<Cell> cells = new ArrayList<>(3);
        // The count opens the Blocks page, as the Loot total opens the Loot page.
        cells.add(Cell.plain(Integer.toString(summary.blocks())).withAction(new Action.ShowBlocks())
            .withTooltip(EditorScreenLang.text(EditorScreenLang.SHEET_BLOCKS_TIP)));
        if (summary.entities() > 0) {
            cells.add(Cell.plain("· " + EditorScreenLang.text(EditorScreenLang.SHEET_ENTITIES, summary.entities())));
        }
        if (summary.containers() > 0) {
            cells.add(Cell.plain("· " + EditorScreenLang.text(EditorScreenLang.SHEET_CONTAINERS, summary.containers())));
        }
        return new Line(label, List.copyOf(cells));
    }

    /**
     * Lights: every light-giving block type as its icon and count, most numerous first; hover names
     * it and its light level. A build with none reads 0.
     */
    static Line lightsLine(TemplateSummary summary, String pending) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_LIGHTS);
        if (summary == null || summary.isEmpty()) return Line.of(label, pending);
        if (summary.lights().isEmpty()) return Line.of(label, "0");
        List<Cell> cells = new ArrayList<>(summary.lights().size());
        for (TemplateCells.LightBlock light : summary.lights()) {
            String name = light.block().getName().getString();
            String tooltip = (light.count() > 1 ? name + " ×" + light.count() : name) + "\n"
                + EditorScreenLang.text(EditorScreenLang.SHEET_LIGHT_LEVEL, light.emission());
            cells.add(blockCell(light.block(), light.count(), true, name).withTooltip(tooltip));
        }
        return new Line(label, List.copyOf(cells));
    }

    /** A block as its item icon with a count, or as its name when it has no item form (wall torches do). */
    private static Cell blockCell(Block block, int count, boolean on,
                                  String name) {
        ItemStack stack = new ItemStack(block.asItem());
        if (stack.isEmpty()) return new Cell(count > 1 ? name + " " + count : name, null, on);
        return Cell.icon(stack, count, on);
    }

    /**
     * Loot: every loot block as its item's icon, most valuable first, a count on the icon when
     * there are several and a corner mark on one that only a variant may place.
     *
     * <p>Most valuable first because {@link #place} drops whatever runs past the sheet's edge: on
     * a narrow pane the cheapest go and the chest worth opening stays.</p>
     */
    static Line lootLine(TemplateSummary summary, String pending) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_LOOT);
        if (summary == null || summary.isEmpty()) return Line.of(label, pending);
        if (summary.loot().isEmpty()) {
            return Line.of(label, EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_NONE));
        }
        List<Cell> cells = new ArrayList<>(summary.loot().size() + 1);
        // The whole row opens the Loot page: the total first, then every block.
        Action show = new Action.ShowLoot();
        cells.add(new Cell(formatValue(TemplateLoot.totalValue(summary.loot())), show, true)
            .withTooltip(EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_TOTAL_TIP)));
        for (TemplateLoot.LootBlock loot : summary.loot()) cells.add(lootCell(loot).withAction(show));
        return new Line(label, List.copyOf(cells));
    }

    private static Cell lootCell(TemplateLoot.LootBlock loot) {
        String name = loot.block().getName().getString();
        return blockCell(loot.block(), loot.count(), !loot.isVariant(), name)
            .withTooltip(lootTooltip(loot, name))
            .withTipIcons(loot.topItems().stream().map(ItemStack::new).toList());
    }

    /** Name, where its loot comes from, its chance if a variant, and its value; the best items ride as icons. */
    static String lootTooltip(TemplateLoot.LootBlock loot, String name) {
        StringBuilder sb = new StringBuilder(loot.count() > 1 ? name + " ×" + loot.count() : name);
        sb.append('\n').append(switch (loot.source()) {
            case POOL -> EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_POOL);
            case PREFAB -> EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_PREFAB, loot.detail());
            case INLINE -> EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_INLINE);
            case TABLE -> EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_TABLE, loot.detail());
            case DEFAULT -> EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_DEFAULT, loot.detail(), loot.chance());
        });
        if (loot.isVariant()) {
            sb.append('\n').append(EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_VARIANT, loot.chance()));
        }
        sb.append('\n').append(EditorScreenLang.text(EditorScreenLang.SHEET_LOOT_VALUE, formatValue(loot.value())));
        return sb.toString();
    }

    /** A loot value as the sheet and the Loot page print it: one decimal place. */
    static String formatValue(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    /** Weight: one number cell — click steps up, shift- or right-click down, cmd-click types. */
    static Line weightLine(EditorRosterIndex.Tile tile, VariantKey key, String pending) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_WEIGHT);
        EditorTypeMenusPacket.Variant v = tile.variant();
        int weight = v.weight();
        if (weight == EditorPlotLabelsPacket.NO_WEIGHT || key == null) return Line.of(label, pending);

        Stepper stepper = Stepper.of(EditorScreenActions.weightRow(key, weight));
        List<Cell> cells = new ArrayList<>(4);
        if (stepper == null) {
            cells.add(Cell.plain(Integer.toString(weight)));
        } else {
            cells.add(new Cell(Integer.toString(weight), Action.Step.of(stepper), true)
                .withTooltip(EditorScreenLang.text(EditorScreenLang.LAYOUT_WEIGHT_TIP)));
        }
        if (tile.isGroup()) {
            cells.add(Cell.plain(EditorScreenLang.text(EditorScreenLang.SHEET_SHARE, v.subVariants().size())));
        }
        return new Line(label, cells);
    }

    /**
     * Stage: which preset the template is on, and the levels and dimensions it spawns across.
     *
     * <p>One line, because they are one thing. A Stage <em>is</em> a named spawn gate, so showing
     * "Stage" and "Spawns" separately said the same fact twice under two names. The stage cell
     * opens the picker — including when it reads Custom, which is how a template gets linked in
     * the first place — and while a Stage owns the gate the bounds and letters beside it are
     * shown but not editable, since the Stage would set them back.</p>
     */
    static List<Line> stageLines(EditorTypeMenusPacket.Variant v, VariantKey key, String pending) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_STAGE);
        if (v.phaseMask() == EditorTypeMenusPacket.Variant.NO_GATE || key == null) {
            return List.of(Line.of(label, pending));
        }
        boolean linked = v.isStageLinked();
        MenuScreen picker = new StagePickerScreen(key.category(), key.modelId(), key.modelName(),
            linked ? v.primaryStageId() : "");
        Stepper min = Stepper.of(EditorScreenActions.levelRow(key, "minlevel", Integer.toString(v.minLevel()),
            v.minLevel(), v.minLevel()));
        Stepper max = Stepper.of(EditorScreenActions.levelRow(key, "maxlevel",
            v.maxLevel() < 0 ? EditorScreenLang.text(EditorScreenLang.SHEET_LEVELS_ALL) : Integer.toString(v.maxLevel()),
            v.maxLevel(), v.minLevel()));
        PhaseCommand phases = (p, on) -> EditorPlotTeleport.phaseCommandFor(key.category(),
            key.modelId(), key.modelName(), p.token(), on ? "off" : "on");
        return stageLines(v.minLevel(), v.maxLevel(), v.phaseMask(), linked ? v.primaryStageId() : "", picker,
            min, max, phases);
    }

    /**
     * Dates: the festivals this template is locked to ({@code Any time} when none), opening the
     * {@link games.brennan.dungeontrain.client.menu.DatePeriodPickerScreen Dates picker}. Null for a
     * row with no spawn gate, or a category that has no date gate.
     */
    static Line datesLine(EditorTypeMenusPacket.Variant v, VariantKey key) {
        if (v.phaseMask() == EditorTypeMenusPacket.Variant.NO_GATE || key == null) return null;
        var picker = games.brennan.dungeontrain.client.menu.DatePeriodPickerScreen.forTemplate(
            key.category(), key.modelId(), key.modelName(), v.displayName(), v.periods());
        if (picker.isEmpty()) return null;
        String text = v.periods().isEmpty()
            ? EditorScreenLang.text(EditorScreenLang.SHEET_DATES_ANY)
            : games.brennan.dungeontrain.client.menu.DatePeriodPickerScreen.periodNames(v.periods());
        Cell cell = new Cell(text, new Action.Open(picker.get()), !v.periods().isEmpty())
            .withTooltip(EditorScreenLang.text(EditorScreenLang.SHEET_DATES_TOOLTIP));
        return new Line(EditorScreenLang.text(EditorScreenLang.SHEET_DATES), List.of(cell));
    }

    /**
     * The Stage / levels / bands lines for anything with a spawn gate — a template above, or a tunnel
     * group on the Groups tab — given its <b>effective</b> gate, its Stage id ({@code ""} = Custom),
     * the Stage picker to open, and the level steppers / band command to edit its inline gate with.
     * While linked the bounds and letters are read-only, as the Stage owns them.
     */
    static List<Line> stageLines(int minLevel, int maxLevel, int phaseMask, String stageId, MenuScreen picker,
                                 Stepper minStepper, Stepper maxStepper, PhaseCommand phaseCommand) {
        String label = EditorScreenLang.text(EditorScreenLang.SHEET_STAGE);
        boolean linked = stageId != null && !stageId.isEmpty();

        String stageName = linked ? stageId : EditorScreenLang.text(EditorScreenLang.STAGE_CUSTOM_SHORT);
        Cell stage = new Cell(stageName, new Action.Open(picker), true)
            .withTooltip(EditorScreenLang.text(EditorScreenLang.SHEET_STAGE_TOOLTIP));

        List<Cell> levels = levelCells(minLevel, linked ? null : minStepper, maxLevel, linked ? null : maxStepper);
        if (linked) {
            // A linked Stage owns the gate: its bounds and letters are read-only and fit beside the name.
            List<Cell> cells = prepend(stage, levels);
            cells.add(Cell.plain("·"));
            cells.addAll(bandCells(phaseMask, null));
            return List.of(new Line(label, cells));
        }
        // Custom means every bound and letter is live, which is too much for one line — so the
        // bounds take the stage's line and the bands a row of their own, every letter a button.
        List<Cell> first = prepend(stage, levels);
        return List.of(new Line(label, first), bandsLine(phaseMask, phaseCommand));
    }

    /**
     * {@code weight} with a {@code · stone +1} groups cell appended for a tunnel section / entrance —
     * which tunnel groups it belongs to (a tunnel builds entrance to exit from one group), opening
     * the multi-select picker. Rides on the Weight line rather than a line of its own because the
     * sheet drops whatever does not fit the pane's height, and the lines below Weight are the first
     * to go. Any other template's weight line is returned unchanged.
     */
    static Line withGroupsCell(Line weight, EditorTypeMenusPacket.Variant v, VariantKey key) {
        if (key == null || key.isSubVariant() || !TunnelGroupPickerScreen.groupable(key.modelId())) return weight;
        // Short on purpose — the sheet drops a cell that runs past the pane's edge, and the full list
        // is in the tooltip.
        Cell groups = new Cell(TunnelGroupPickerScreen.summary(v.groupIds()), new Action.Open(
            new TunnelGroupPickerScreen(key.modelId(), v.name(), v.groupIds())), true)
            .withTooltip(v.groupIds().isEmpty()
                ? "A tunnel builds every section and entrance from one group. Click to choose."
                : "Groups: " + String.join(", ", v.groupIds()) + ". Click to change.");
        List<Cell> cells = new ArrayList<>(weight.cells());
        cells.add(Cell.plain("·"));
        cells.add(groups);
        return new Line(weight.label(), cells);
    }

    /** {@code Bands  O N V E U C}: every band its own letter button (or plain when read-only). */
    static Line bandsLine(int phaseMask, PhaseCommand phaseCommand) {
        return new Line(EditorScreenLang.text(EditorScreenLang.STAGES_BANDS), bandCells(phaseMask, phaseCommand));
    }

    /** {@code first} followed by {@code rest} — one line's worth of cells. */
    private static List<Cell> prepend(Cell first, List<Cell> rest) {
        List<Cell> all = new ArrayList<>(rest.size() + 1);
        all.add(first);
        all.addAll(rest);
        return all;
    }

    /** A dimension's name, capitalised and un-underscored: {@code UPSIDE_DOWN} → "Upside down". */
    static String phaseName(TrainPhase p) {
        String n = p.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** The command a phase letter sends: {@code on} is the letter's state before the click. */
    @FunctionalInterface
    interface PhaseCommand {
        String of(TrainPhase phase, boolean on);
    }

    /**
     * {@code Lv [min] — [max]}: a gate's bounds, shared by a template's Stage line and a Stage's own
     * sheet so the two read and click the same. A null stepper makes that bound read-only (a
     * template whose gate a Stage owns).
     */
    static List<Cell> levelCells(int minLevel, Stepper minStepper, int maxLevel, Stepper maxStepper) {
        List<Cell> cells = new ArrayList<>(4);
        cells.add(Cell.plain(MenuLang.t("sheet.level_short")));
        addLevelCell(cells, Integer.toString(minLevel), minStepper, EditorScreenLang.SHEET_MIN_LEVEL);
        cells.add(Cell.plain("—"));
        addLevelCell(cells, maxLevel < 0
                ? EditorScreenLang.text(EditorScreenLang.SHEET_LEVELS_ALL) : Integer.toString(maxLevel),
            maxStepper, EditorScreenLang.SHEET_MAX_LEVEL);
        return cells;
    }

    /** {@code O N V E U C}: one letter per band, lit when set; a null command makes them plain. */
    static List<Cell> bandCells(int phaseMask, PhaseCommand phaseCommand) {
        List<Cell> cells = new ArrayList<>(TrainPhase.values().length);
        for (TrainPhase p : TrainPhase.values()) {
            boolean on = (phaseMask & p.bit()) != 0;
            String letter = String.valueOf(Character.toUpperCase(p.name().charAt(0)));
            String command = phaseCommand == null ? null : phaseCommand.of(p, on);
            Cell cell = command == null
                ? new Cell(letter, null, on)
                : new Cell(letter, new Action.Run(command), on);
            cells.add(cell.withTooltip(phaseName(p)));
        }
        return cells;
    }

    private static void addLevelCell(List<Cell> cells, String shown, Stepper stepper, String tooltipKey) {
        String tooltip = EditorScreenLang.text(tooltipKey);
        if (stepper == null) {
            cells.add(new Cell(shown, null, true).withTooltip(tooltip));
            return;
        }
        // Live bounds step like a weight, so the tooltip carries the same gesture hint.
        cells.add(new Cell(shown, Action.Step.of(stepper), true)
            .withTooltip(tooltip + "\n" + EditorScreenLang.text(EditorScreenLang.LAYOUT_WEIGHT_TIP)));
    }

    static String sourceLabel(EditorRosterIndex.Provenance p) {
        return switch (p) {
            case BUILTIN -> EditorScreenLang.text(EditorScreenLang.SOURCE_BUILTIN);
            case USER -> EditorScreenLang.text(EditorScreenLang.SOURCE_MINE);
            case IMPORTED -> EditorScreenLang.text(EditorScreenLang.SOURCE_COMMUNITY);
        };
    }

    // ------------------------------------------------------------------
    // Layout, paint, hit-test
    // ------------------------------------------------------------------

    /** Place every cell, so what is drawn and what a click lands on come from one list. */
    public static List<Placed> place(List<Line> lines, InventoryEditorLayout.Rect r, Font font) {
        int labelW = 0;
        for (Line l : lines) labelW = Math.max(labelW, font.width(l.label()));
        List<Placed> placed = new ArrayList<>();
        int y = r.y() + 1;
        for (Line line : lines) {
            if (y + font.lineHeight > r.bottom()) break;
            // A continuation line has no label, so it has no label column to clear either — it
            // starts at the left edge and gets the whole width for the row it carries on.
            int x = line.label().isEmpty() ? r.x() + 2 : r.x() + 2 + labelW + LABEL_GAP;
            for (Cell cell : line.cells()) {
                int w = cellWidth(cell, font);
                if (x + w > r.right()) break;
                placed.add(new Placed(cell, new InventoryEditorLayout.Rect(x, y - 1, w + 2, LINE_H)));
                x += w + CELL_GAP;
            }
            y += LINE_H;
        }
        return placed;
    }

    public static void draw(GuiGraphics g, Font font, InventoryEditorLayout.Rect r, List<Line> lines,
                            List<Placed> placed, int hovered) {
        int labelW = 0;
        for (Line l : lines) labelW = Math.max(labelW, font.width(l.label()));
        int y = r.y() + 1;
        for (Line line : lines) {
            if (y + font.lineHeight > r.bottom()) break;
            g.drawString(font, line.label(), r.x() + 2, y, LABEL, false);
            y += LINE_H;
        }
        for (int i = 0; i < placed.size(); i++) {
            Placed p = placed.get(i);
            Cell cell = p.cell();
            if (cell.isIcon()) {
                if (cell.action() != null && i == hovered) {
                    g.fill(p.rect().x() - 1, p.rect().y(), p.rect().right() - 1, p.rect().bottom(),
                        MenuRowPainter.CELL_HOVER);
                }
                drawIcon(g, font, p.rect(), cell);
                continue;
            }
            boolean clickable = cell.action() != null;
            boolean hot = clickable && i == hovered;
            if (hot) {
                g.fill(p.rect().x() - 1, p.rect().y(), p.rect().right() - 1, p.rect().bottom(),
                    MenuRowPainter.CELL_HOVER);
            } else if (clickable) {
                g.fill(p.rect().x() - 1, p.rect().bottom() - 1, p.rect().right() - 1, p.rect().bottom(),
                    0x40FFFFFF);
            }
            int colour = hot ? MenuRowPainter.TEXT_ON_HOVER : (cell.on() ? VALUE : VALUE_OFF);
            g.drawString(font, cell.text(), p.rect().x(), p.rect().y() + 1, colour, false);
        }
    }

    /** How wide a cell is drawn: its text, or an icon plus the count beside it. */
    static int cellWidth(Cell cell, Font font) {
        if (!cell.isIcon()) return font.width(cell.text());
        return cell.text().isEmpty() ? ICON : ICON + 1 + font.width(cell.text());
    }

    /** An icon cell: the item shrunk to {@link #ICON}, its count beside it, the variant mark when off. */
    private static void drawIcon(GuiGraphics g, Font font, InventoryEditorLayout.Rect rect, Cell cell) {
        int x = rect.x();
        int y = rect.y();
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(ICON / 16f, ICON / 16f, 1f);
        g.renderItem(cell.icon(), 0, 0);
        g.pose().popPose();
        if (!cell.text().isEmpty()) {
            g.drawString(font, cell.text(), x + ICON + 1, y + 1, VALUE, false);
        }
        if (!cell.on()) {
            // Above the item's own z so the mark is not hidden behind a block model.
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.fill(x, y, x + 3, y + 3, VARIANT_MARK);
            g.pose().popPose();
        }
    }

    /**
     * Which placed cell is under the point and clickable or has something to say on hover, or -1.
     * A read-only cell with a tooltip is hit too, so it can show its tooltip; a click on it does
     * nothing, as the sheet's click handlers ignore a cell with no action.
     */
    public static int hit(List<Placed> placed, double mx, double my) {
        for (int i = 0; i < placed.size(); i++) {
            Placed p = placed.get(i);
            boolean live = p.cell().action() != null || p.cell().tooltip() != null;
            if (live && p.rect().contains(mx, my)) return i;
        }
        return -1;
    }

    /**
     * A stepper row taken apart: its typing prefix and its two nudge commands.
     *
     * <p>Reading these back out of the row the old menu builds is what keeps one definition of each
     * command shape. Nothing here spells a command out.</p>
     */
    record Stepper(String prefix, String dec, String inc, String value, String label, boolean allowAll) {

        Stepper(String prefix, String dec, String inc, String value, String label) {
            this(prefix, dec, inc, value, label, false);
        }

        static Stepper of(CommandMenuEntry row) {
            if (!(row instanceof CommandMenuEntry.Number n)) return null;
            return new Stepper(n.prefix(), n.decCommand(), n.incCommand(), valueIn(n.label()), n.label(), n.allowAll());
        }

        /** The axis this row sets, for its cell's tooltip: the label without its value. */
        String axisName() {
            int open = label.indexOf('(');
            return open > 0 ? label.substring(0, open).trim() : label;
        }

        /** A room axis row is the one whose command sets length, width or height. */
        boolean isRoomAxis() {
            // Matched on the axis word rather than the whole root, so a stepper built for a named
            // room (`portals room <name> length`) is the same Size cell as a stood-in one.
            return prefix.endsWith(" length") || prefix.endsWith(" width") || prefix.endsWith(" height");
        }

        /** The number inside a label like {@code "Weight (20)"}, or the whole label without one. */
        private static String valueIn(String label) {
            int open = label.indexOf('(');
            int close = label.lastIndexOf(')');
            return open >= 0 && close > open ? label.substring(open + 1, close) : label;
        }
    }
}
