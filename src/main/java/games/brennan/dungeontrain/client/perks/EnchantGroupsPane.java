package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.effects.crafter.CrafterPerks;
import games.brennan.dungeontrain.perks.effects.crafter.EnchantGroups;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.ArrayList;
import java.util.List;

/**
 * Enchant Max's and Enchant Bonus's second screen: every {@link EnchantGroups enchantment group} with the levels
 * it gets at the points held. Pointing at one lists its enchantments, for Enchant Max with their old and new maximum.
 */
final class EnchantGroupsPane implements PerkPane {

    static final int COLUMNS = 6;
    private static final long CYCLE_MS = 1000;
    private static final String KEY = "gui.dungeontrain.perks.pane.";

    /** One per group, in {@link EnchantGroups} order. */
    static final List<Item> ICONS = List.of(Items.DIAMOND_CHESTPLATE, Items.DIAMOND_PICKAXE, Items.RABBIT_FOOT,
        Items.DIAMOND_BOOTS, Items.BOW, Items.MACE, Items.NETHERITE_INGOT, Items.DIAMOND_SWORD, Items.SWEET_BERRIES,
        Items.TRIDENT, Items.BLAZE_POWDER);

    private final boolean raisesMax;

    EnchantGroupsPane(boolean raisesMax) {
        this.raisesMax = raisesMax;
    }

    @Override
    public Component label() {
        return Component.translatable(KEY + "enchants");
    }

    @Override
    public void icon(GuiGraphics g, int x, int y, int size, long nowMs, int a) {
        PaneCells.item(ICONS.get((int) (nowMs / CYCLE_MS % ICONS.size()))).draw(g, x, y, size, true, a);
    }

    private Component value(int levels) {
        return Component.translatable(KEY + (raisesMax ? "max" : levels == 1 ? "level" : "levels"), levels);
    }

    @Override
    public void render(GuiGraphics g, Font font, String name, int colour, Area area, int points, int a, double mx, double my) {
        int at = Math.max(1, points); // nothing in it yet: what the first point gives
        g.drawString(font, name, area.x(), area.top() + 5, (a << 24) | (colour & 0xFFFFFF), true);
        List<PaneCells.Cell> cells = new ArrayList<>();
        for (int i = 0; i < ICONS.size(); i++) {
            int levels = CrafterPerks.groupBonus(at, i);
            cells.add(new PaneCells.Cell(PaneCells.item(ICONS.get(i)), Component.translatable(EnchantGroups.NAME_KEY + (i + 1)),
                value(levels), true, false, enchantments(i, levels)));
        }
        PaneCells.beside(g, font, cells, COLUMNS, area, colour, a, mx, my);
    }

    /** The group's enchantments, a line each; nothing when there is no world to ask. */
    private List<Component> enchantments(int group, int levels) {
        var level = Minecraft.getInstance().level;
        if (level == null) return List.of();
        List<Component> lines = new ArrayList<>();
        for (Holder<Enchantment> e : EnchantGroups.members(level.registryAccess(), group)) {
            MutableComponent line = e.value().description().copy();
            int max = e.value().getMaxLevel();
            lines.add(raisesMax ? line.append(" " + max + " > " + (max + levels)) : line);
        }
        return lines;
    }
}
