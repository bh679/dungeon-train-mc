package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.ThrowableItems;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowOutcome;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;
import java.util.Locale;

/**
 * Throwables' hover text: while the perk is active, an item it lets you throw says what the throw does and
 * how much it hurts at the points held, once that item has been thrown in any life ({@link ThrowsSeenClient}).
 * Until then only its outline ({@link ThrowableOutline}) hints at it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ThrowableTooltip {

    static final String KEY = "tooltip.dungeontrain.throw.";
    private static final String NAME_KEY = "perk.dungeontrain.throwables.name";
    private static final String DAMAGE_KEY = "gui.dungeontrain.perks.stat.damage";
    private static final String SECONDS_KEY = "gui.dungeontrain.perks.stat.unit.seconds";
    private static final int NAME_COLOUR = 0xB48CFF;

    private ThrowableTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        Player player = event.getEntity();
        ThrowKind kind = ThrowableItems.kindOf(event.getItemStack());
        if (player == null || kind == null || !ThrowsSeenClient.has(kind)) return;
        int points = Perks.rank(player, WarlockPerks.THROWABLES);
        if (points <= 0) return;
        List<Component> tooltip = event.getToolTip();
        tooltip.addAll(Math.min(1, tooltip.size()), lines(kind, points));
    }

    /** The perk's name, what the throw does, and its damage, at {@code points}. */
    static List<Component> lines(ThrowKind kind, int points) {
        return List.of(
            Component.translatable(NAME_KEY).withColor(NAME_COLOUR),
            effect(kind, points).copy().withStyle(ChatFormatting.GRAY),
            Component.translatable(DAMAGE_KEY).append(" " + hearts(kind, points) + " ♥").withStyle(ChatFormatting.GRAY));
    }

    static Component effect(ThrowKind kind, int points) {
        String key = KEY + kind.name().toLowerCase(Locale.ROOT);
        ThrowOutcome outcome = WarlockPerks.throwOutcome(kind, points);
        return switch (kind) {
            case SNOWBALL, SLIMEBALL, MAGMA_CREAM -> Component.translatable(key,
                Component.translatable(SECONDS_KEY, StatChips.number(outcome.ticks() / 20.0)));
            case FIRE_CHARGE -> Component.translatable(key, StatChips.number(outcome.blastPower()));
            case EGG -> Component.translatable(key,
                StatChips.number(WarlockPerks.eggChancePercent(points, WarlockPerks.EGG_CHANCE_SHOWN_HEALTH)));
            case WIND_CHARGE -> Component.translatable(key);
        };
    }

    /** The hearts a hit takes: a wind charge's own half heart is on top of the throw's. */
    static String hearts(ThrowKind kind, int points) {
        float hp = WarlockPerks.throwOutcome(kind, points).damageHp()
            + (kind == ThrowKind.WIND_CHARGE ? WarlockPerks.WIND_CHARGE_DAMAGE : 0f);
        return StatChips.number(hp / 2.0);
    }
}
