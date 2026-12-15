package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.PerkThrow;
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

import java.util.ArrayList;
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
    private static final String HEART = " ♥";
    private static final int NAME_COLOUR = 0xB48CFF;

    private ThrowableTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        Player player = event.getEntity();
        PerkThrow thrown = ThrowableItems.of(event.getItemStack());
        if (player == null || thrown == null || !ThrowsSeenClient.has(thrown)) return;
        int points = Perks.rank(player, WarlockPerks.THROWABLES);
        if (points <= 0) return;
        List<Component> tooltip = event.getToolTip();
        tooltip.addAll(Math.min(1, tooltip.size()), lines(thrown, points));
    }

    /** The perk's name, what the throw does, and its damage when it has any, at {@code points}. */
    static List<Component> lines(PerkThrow thrown, int points) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(NAME_KEY).withColor(NAME_COLOUR));
        for (Component effect : effects(thrown, points)) lines.add(effect.copy().withStyle(ChatFormatting.GRAY));
        if (thrown.kind() != null) {
            lines.add(Component.translatable(DAMAGE_KEY).append(" " + hearts(thrown.kind(), points) + HEART).withStyle(ChatFormatting.GRAY));
        }
        return List.copyOf(lines);
    }

    static List<Component> effects(PerkThrow thrown, int points) {
        if (thrown == PerkThrow.ENDER_PEARL) {
            return List.of(Component.translatable(KEY + "ender_pearl",
                StatChips.number(WarlockPerks.pearlSwapHealth(points) / 2.0) + HEART));
        }
        ThrowKind kind = thrown.kind();
        ThrowOutcome outcome = WarlockPerks.throwOutcome(kind, points);
        return switch (kind) {
            case SNOWBALL, SLIMEBALL, MAGMA_CREAM -> List.of(line(kind,
                Component.translatable(SECONDS_KEY, StatChips.number(outcome.ticks() / 20.0))));
            case FIRE_CHARGE -> List.of(line(kind, StatChips.number(outcome.blastPower())));
            case EGG -> List.of(line(kind,
                StatChips.number(WarlockPerks.eggChancePercent(points, WarlockPerks.EGG_CHANCE_SHOWN_HEALTH))));
            case WIND_CHARGE -> List.of(line(kind));
            // in the words of the perk's own Throws screen, its first line only for a brick
            case CLAY_BALL, NETHER_BRICK -> ThrowablesPane.details(kind, points).subList(0, 1);
            case WITHER_SKULL -> List.of(line(ThrowKind.FIRE_CHARGE, StatChips.number(outcome.blastPower())),
                ThrowablesPane.details(kind, points).get(1));
        };
    }

    private static Component line(ThrowKind kind, Object... args) {
        return Component.translatable(KEY + kind.name().toLowerCase(Locale.ROOT), args);
    }

    /** The hearts a hit takes: a wind charge's own half heart is on top of the throw's. */
    static String hearts(ThrowKind kind, int points) {
        float hp = WarlockPerks.throwOutcome(kind, points).damageHp()
            + (kind == ThrowKind.WIND_CHARGE ? WarlockPerks.WIND_CHARGE_DAMAGE : 0f);
        return StatChips.number(hp / 2.0);
    }
}
