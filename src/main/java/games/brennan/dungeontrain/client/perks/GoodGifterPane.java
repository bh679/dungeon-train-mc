package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.effects.lover.GoodGifterMath;
import games.brennan.dungeontrain.perks.effects.lover.GoodGifterMath.Offering;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Good Gifter's second screen: each kind of thing an animal can be offered, with the chance it tames a cat, or
 * the points it opens at. A cat because the example foods each fall in a different kind for it.
 */
final class GoodGifterPane implements PerkPane {

    private static final int ICON = 22;
    private static final long CYCLE_MS = 1000;
    private static final String KEY = "gui.dungeontrain.perks.pane.";

    @Override
    public Component label() {
        return Component.translatable(KEY + "foods");
    }

    /** An example of an offering, to a cat; null for an empty hand. */
    static Item example(Offering offering) {
        return switch (offering) {
            case RIGHT_FOOD -> Items.COD;
            case SIMILAR_FOOD -> Items.BEEF;
            case OTHER_ANIMAL_FOOD -> Items.WHEAT;
            case PLAYER_FOOD -> Items.BREAD;
            case ANY_ITEM -> Items.STICK;
            case NOTHING -> null;
        };
    }

    @Override
    public void icon(GuiGraphics g, int x, int y, int size, long nowMs, int a) {
        Offering[] foods = {Offering.RIGHT_FOOD, Offering.SIMILAR_FOOD, Offering.OTHER_ANIMAL_FOOD, Offering.PLAYER_FOOD};
        PaneCells.item(example(foods[(int) (nowMs / CYCLE_MS % foods.length)])).draw(g, x, y, size, true, a);
    }

    static int tamePercent(Offering offering, int points) {
        return (int) Math.round(100 * GoodGifterMath.tameChance(offering, points, GoodGifterMath.DEFAULT_TAME_CHANCE));
    }

    static String nameKey(Offering offering) {
        return KEY + "offer." + offering.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public void render(GuiGraphics g, Font font, String name, int colour, Area area, int points, int a, double mx, double my) {
        int at = Math.max(1, points); // nothing in it yet: what the first point gives
        g.drawString(font, name, area.x(), area.top() + 5, (a << 24) | (colour & 0xFFFFFF), true);
        int tx = area.x() + font.width(name) + 8;
        PaneCells.text(g, font, Component.translatable(KEY + "tame_cat"), tx, area.top() + 6, Math.max(1, area.backX() - 6 - tx),
            0.75F, false, (a << 24) | (SkyPalette.MUTED & 0xFFFFFF), false);
        List<PaneCells.Cell> cells = new ArrayList<>();
        for (Offering o : Offering.values()) {
            boolean open = GoodGifterMath.unlocked(o, at);
            Component value = open ? Component.translatable("gui.dungeontrain.perks.stat.unit.percent", tamePercent(o, at))
                : Component.translatable(KEY + "at_points", o.unlockRank);
            Item example = example(o);
            PaneCells.Icon icon = example != null ? PaneCells.item(example)
                : (gg, x, y, size, lit, alpha) -> gg.renderOutline(x + 3, y + 3, size - 6, size - 6,
                    (alpha << 24) | ((lit ? SkyPalette.FG : SkyPalette.LINE) & 0xFFFFFF));
            cells.add(new PaneCells.Cell(icon, Component.translatable(nameKey(o)), value, open, false, List.of()));
        }
        PaneCells.over(g, font, cells, area.x(), area.right(), area.top() + 15, ICON, area.top() + 38, area, colour, a, mx, my);
    }
}
