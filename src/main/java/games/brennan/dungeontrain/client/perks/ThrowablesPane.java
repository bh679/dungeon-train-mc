package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowOutcome;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Throwables' second screen: each thing that can be thrown, large, over what it does and how much at the
 * points held. The damage they all share is under the perk's name. Numbers come from
 * {@link WarlockPerks#throwOutcome}, as the throws' do.
 */
final class ThrowablesPane implements PerkPane {

    private static final int ICON = 32, COLUMN_GAP = 4, NAME_GAP = 10;
    private static final long CYCLE_MS = 1000;
    private static final String KEY = "gui.dungeontrain.perks.throws";
    private static final String STAT = "gui.dungeontrain.perks.stat.";

    private record Throw(ThrowKind kind, Item item) {}

    private static final List<Throw> THROWS = List.of(
        new Throw(ThrowKind.SNOWBALL, Items.SNOWBALL), new Throw(ThrowKind.EGG, Items.EGG),
        new Throw(ThrowKind.WIND_CHARGE, Items.WIND_CHARGE), new Throw(ThrowKind.SLIMEBALL, Items.SLIME_BALL),
        new Throw(ThrowKind.CLAY_BALL, Items.CLAY_BALL), new Throw(ThrowKind.NETHER_BRICK, Items.NETHER_BRICK),
        new Throw(ThrowKind.FIRE_CHARGE, Items.FIRE_CHARGE), new Throw(ThrowKind.MAGMA_CREAM, Items.MAGMA_CREAM),
        new Throw(ThrowKind.WITHER_SKULL, Items.WITHER_SKELETON_SKULL));

    @Override
    public Component label() {
        return Component.translatable(KEY);
    }

    @Override
    public void icon(GuiGraphics g, int x, int y, int size, long nowMs, int a) {
        item(g, THROWS.get((int) (nowMs / CYCLE_MS % THROWS.size())).item(), x, y, size);
    }

    /** What a throw does beyond its damage, as one number at {@code points}. */
    static PerkStats.Value amount(ThrowKind kind, int points) {
        ThrowOutcome outcome = WarlockPerks.throwOutcome(kind, points);
        return switch (kind) {
            case SNOWBALL, SLIMEBALL, MAGMA_CREAM, CLAY_BALL, NETHER_BRICK -> PerkStats.num(outcome.ticks() / 20.0, Unit.SECONDS);
            case FIRE_CHARGE, WITHER_SKULL -> PerkStats.num(outcome.blastPower(), Unit.PLAIN);
            case EGG -> PerkStats.num(WarlockPerks.eggChancePercent(points, WarlockPerks.EGG_CHANCE_SHOWN_HEALTH), Unit.PERCENT);
            case WIND_CHARGE -> PerkStats.plus(WarlockPerks.WIND_CHARGE_DAMAGE, Unit.HEARTS);
        };
    }

    @Override
    public void render(GuiGraphics g, Font font, String name, int colour, Area area, int points, int a, double mx, double my) {
        int at = Math.max(1, points); // nothing in it yet: what the first point gives
        int top = area.top(), fg = (a << 24) | (SkyPalette.FG & 0xFFFFFF), muted = (a << 24) | (SkyPalette.MUTED & 0xFFFFFF);
        g.drawString(font, name, area.x(), top + 5, (a << 24) | (colour & 0xFFFFFF), true);
        Component damage = Component.translatable(STAT + "damage");
        PerkStats.Value hearts = PerkStats.num(WarlockPerks.throwDamage(at), Unit.HEARTS);
        g.drawString(font, damage, area.x(), top + 22, muted, false);
        StatChips.drawValue(g, font, hearts, area.x(), top + 33, fg);

        int left = area.x() + NAME_GAP + Math.max(font.width(name), Math.max(font.width(damage), StatChips.valueWidth(font, hearts)));
        int cell = Math.max(1, (area.backX() - NAME_GAP / 2 - left) / THROWS.size());
        int size = Math.min(ICON, cell);
        for (int i = 0; i < THROWS.size(); i++) {
            Throw t = THROWS.get(i);
            int cx = left + cell * i + cell / 2;
            item(g, t.item(), cx - size / 2, top + 2 + (ICON - size) / 2, size);
            Component does = Component.translatable(KEY + "." + t.kind().name().toLowerCase(java.util.Locale.ROOT));
            fitted(g, cx, top + 35, cell - COLUMN_GAP, font.width(does), () -> g.drawString(font, does, 0, 0, fg, false));
            PerkStats.Value amount = amount(t.kind(), at);
            fitted(g, cx, top + 44, cell - COLUMN_GAP, StatChips.valueWidth(font, amount),
                () -> StatChips.drawValue(g, font, amount, 0, 0, muted));
        }
    }

    /** Draws {@code w} wide content centred on {@code cx}, shrunk when it is wider than {@code room}. */
    private static void fitted(GuiGraphics g, int cx, int y, int room, int w, Runnable content) {
        float scale = w <= room ? 1F : Math.max(0.1F, room / (float) w);
        g.pose().pushPose();
        g.pose().translate(cx - w * scale / 2F, y + 4 * (1F - scale), 0);
        g.pose().scale(scale, scale, 1F);
        content.run();
        g.pose().popPose();
    }

    private static void item(GuiGraphics g, Item item, int x, int y, int size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16F, size / 16F, 1F);
        g.renderItem(new ItemStack(item), 0, 0);
        g.pose().popPose();
    }
}
