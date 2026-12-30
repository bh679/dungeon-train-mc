package games.brennan.dungeontrain.client.menu.blockvariant;

import games.brennan.dungeontrain.client.menu.MenuLang;
import games.brennan.dungeontrain.editor.VariantCondition;
import games.brennan.dungeontrain.editor.VariantConditionEdits;
import games.brennan.dungeontrain.editor.VariantConditions;
import games.brennan.dungeontrain.net.BlockVariantSyncPacket;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Geometry + labels of the Z menu's If popup for one row, drawn and hit-tested through the Grow
 * popup's {@link GrowthPopupLayout.Row} shape so the renderer and raycaster share one layout.
 *
 * <p>Top to bottom: the <b>mode</b> ({@code Touch | Group | Kind}), that mode's picker
 * ({@code N S E W U D} multi-select for Touch and Kind, plus {@code Any | All} once two sides are
 * lit, or {@code ◂ G3 ▸}), then <b>Is | Is not</b>, then what the target must (or must not) be, OR'd:
 * in Kind mode the
 * {@code Solid Empty Any block} checkboxes; otherwise the <b>block list</b> as a horizontal strip of
 * icons — every block the neighbouring variant cells (Touch) or the group (Group) can roll, each
 * toggled on or off — then <b>+ Held</b> (Touch only, for a block no neighbour offers) and
 * <b>Clear</b>.</p>
 */
final class ConditionPopupLayout {

    static final int SECTION_MODE = 0;
    static final int SECTION_TOUCHING = 1;
    static final int SECTION_GROUP = 2;
    static final int SECTION_BLOCKS = 3;
    static final int SECTION_ACTIONS = 4;
    static final int SECTION_KIND = 5;
    /** Any | All: whether one listed side or every listed side must hold a value (two or more sides). */
    static final int SECTION_MATCH = 6;
    static final int MATCH_ANY = 0;
    static final int MATCH_ALL = 1;
    /** Is | Is not: whether the target must be one of the values, or must not be. */
    static final int SECTION_NEGATE = 7;
    static final int NEGATE_IS = 0;
    static final int NEGATE_NOT = 1;

    static final int MODE_TOUCHING = 0;
    static final int MODE_GROUP = 1;
    static final int MODE_KIND = 2;
    static final int ACTION_ADD = 0;
    static final int GROUP_PREV = 0;

    private static final String[] TOUCHING_LABELS = {"N", "S", "E", "W", "U", "D"};

    private ConditionPopupLayout() {}

    /**
     * The visible sections for one row's condition, top to bottom, positioned like the Grow popup.
     * {@code entry} supplies the condition token and, in Group mode, the group's own blocks.
     */
    static List<GrowthPopupLayout.Row> rows(BlockVariantSyncPacket.Entry entry, double panelW, double halfH) {
        VariantCondition c = VariantCondition.parse(entry.condition());
        List<Object[]> spec = new ArrayList<>(6);
        spec.add(new Object[] {SECTION_MODE, MenuLang.t("block_variant.condition"),
            new String[] {MenuLang.t("block_variant.condition_touching"), MenuLang.t("block_variant.condition_group"),
                MenuLang.t("block_variant.condition_kind")},
            mode(c)});
        if (c.isGroupTarget()) {
            spec.add(new Object[] {SECTION_GROUP, "", new String[] {"◂", "G" + c.groupId(), "▸"}, -1});
        } else {
            // Multi-select: which sides are lit comes from isSelected, not this row's single index.
            spec.add(new Object[] {SECTION_TOUCHING, "", TOUCHING_LABELS.clone(), -1});
            if (c.sides().size() >= 2) {
                spec.add(new Object[] {SECTION_MATCH, MenuLang.t("block_variant.condition_match"),
                    new String[] {MenuLang.t("block_variant.condition_match_any"), MenuLang.t("block_variant.condition_match_all")},
                    c.all() ? MATCH_ALL : MATCH_ANY});
            }
        }
        spec.add(new Object[] {SECTION_NEGATE, MenuLang.t("block_variant.condition_negate"),
            new String[] {MenuLang.t("block_variant.condition_negate_is"), MenuLang.t("block_variant.condition_negate_not")},
            c.negate() ? NEGATE_NOT : NEGATE_IS});
        if (c.isKindMode()) {
            spec.add(new Object[] {SECTION_KIND, MenuLang.t("block_variant.condition_is"), new String[] {
                MenuLang.t("block_variant.condition_solid"), MenuLang.t("block_variant.condition_empty"),
                MenuLang.t("block_variant.condition_any")}, -1});
        } else {
            // One icon slot per block; the labels stay blank because the renderer draws the icons.
            int n = strip(entry).size();
            String[] slots = n == 0 ? new String[] {"–"} : new String[n];
            for (int i = 0; i < n; i++) slots[i] = "";
            spec.add(new Object[] {SECTION_BLOCKS, MenuLang.t("block_variant.condition_is"), slots, -1});
        }
        // Group and Kind modes pick from fixed options, so there is nothing to add from the hand.
        spec.add(new Object[] {SECTION_ACTIONS, "", c.isGroupTarget() || c.isKindMode()
            ? new String[] {MenuLang.t("block_variant.condition_clear")}
            : new String[] {MenuLang.t("block_variant.condition_add_held"), MenuLang.t("block_variant.condition_clear")}, -1});

        double left = Math.max(-panelW / 2.0 + GrowthPopupLayout.PAD, -GrowthPopupLayout.POPUP_WIDTH / 2.0);
        List<GrowthPopupLayout.Row> rows = new ArrayList<>(spec.size());
        double base = halfH + 2 * GrowthPopupLayout.PAD;
        for (int i = 0; i < spec.size(); i++) {
            Object[] s = spec.get(i);
            int fromBottom = spec.size() - 1 - i;
            double bottom = base + fromBottom * GrowthPopupLayout.ROW_HEIGHT;
            rows.add(new GrowthPopupLayout.Row((int) s[0], (String) s[1], (String[]) s[2], (int) s[3],
                left, left + GrowthPopupLayout.POPUP_WIDTH, bottom, bottom + GrowthPopupLayout.ROW_HEIGHT));
        }
        return PopupPlacement.place(rows, panelW, halfH);
    }

    /**
     * The blocks the {@link #SECTION_BLOCKS} strip shows, in slot order: every block the
     * neighbouring variant cells can roll (Touch, plus any chosen value none of them offers) or the
     * target group can roll (Group). Kind mode has no strip.
     */
    static List<ResourceLocation> strip(BlockVariantSyncPacket.Entry entry) {
        VariantCondition c = VariantCondition.parse(entry.condition());
        List<ResourceLocation> out = new ArrayList<>();
        for (String raw : entry.conditionGroupValues().split(",")) {
            ResourceLocation id = raw.isBlank() ? null : ResourceLocation.tryParse(raw.trim());
            if (id != null && !out.contains(id)) out.add(id);
        }
        // Touching mode offers the neighbouring variants' blocks; a value chosen by hand that no
        // neighbour offers stays in the strip so it can still be switched off.
        if (!c.isGroupTarget()) {
            for (ResourceLocation id : c.blockValues()) if (!out.contains(id)) out.add(id);
        }
        return out;
    }

    /**
     * Whether button {@code i} of {@code row} draws lit. Sides are a multi-select, and in Group mode
     * a block is lit when it is switched on; every other row lights its single selected button.
     */
    static boolean isSelected(BlockVariantSyncPacket.Entry entry, GrowthPopupLayout.Row row, int i) {
        VariantCondition c = VariantCondition.parse(entry.condition());
        if (row.section() == SECTION_TOUCHING) return c.hasSide(touching(i));
        if (row.section() == SECTION_KIND) return c.blocks().contains(kind(i));
        if (row.section() == SECTION_BLOCKS) {
            List<ResourceLocation> strip = strip(entry);
            return i < strip.size() && c.blocks().contains(strip.get(i));
        }
        return i == row.selected();
    }

    /** Which mode button is lit for {@code c}. */
    static int mode(VariantCondition c) {
        if (c.isGroupTarget()) return MODE_GROUP;
        return c.isKindMode() ? MODE_KIND : MODE_TOUCHING;
    }

    /** Which mode button is lit for a condition token. */
    static int mode(String token) {
        return mode(VariantCondition.parse(token));
    }

    /** True when the row's condition targets a group (Group mode). */
    static boolean isGroupMode(String token) {
        return VariantCondition.parse(token).isGroupTarget();
    }

    /** The touching target a button in {@link #SECTION_TOUCHING} sets. */
    static Direction touching(int option) {
        return VariantConditions.TOUCHING[Math.max(0, Math.min(VariantConditions.TOUCHING.length - 1, option))];
    }

    /** The kind value a checkbox in {@link #SECTION_KIND} toggles. */
    static ResourceLocation kind(int option) {
        return VariantCondition.KINDS.get(Math.max(0, Math.min(VariantCondition.KINDS.size() - 1, option)));
    }

    /** The group-stepper token for a button in {@link #SECTION_GROUP}; the middle steps forward too. */
    static String groupToken(int option) {
        return option == GROUP_PREV ? VariantConditionEdits.GROUP_PREV : VariantConditionEdits.GROUP_NEXT;
    }

    /** Row pill label: {@code If} when unset, e.g. {@code D:2} / {@code G3:1} when set. */
    static String shortLabel(String token) {
        VariantCondition c = VariantCondition.parse(token);
        if (c.isDefault()) return MenuLang.t("block_variant.condition");
        return c.targetLabel() + ":" + c.blocks().size();
    }

    static boolean isSet(String token) {
        return !VariantCondition.parse(token).isDefault();
    }

}
