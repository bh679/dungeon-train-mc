package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Map;

/** Which item is which {@link ThrowKind}. */
public final class ThrowableItems {

    private static final Map<Item, ThrowKind> KINDS = Map.of(
        Items.SNOWBALL, ThrowKind.SNOWBALL,
        Items.SLIME_BALL, ThrowKind.SLIMEBALL,
        Items.MAGMA_CREAM, ThrowKind.MAGMA_CREAM,
        Items.FIRE_CHARGE, ThrowKind.FIRE_CHARGE,
        Items.EGG, ThrowKind.EGG,
        Items.WIND_CHARGE, ThrowKind.WIND_CHARGE);

    private ThrowableItems() {}

    /** What {@code stack} is thrown as with the Throwables perk, or null when it isn't one of them. */
    public static ThrowKind kindOf(ItemStack stack) {
        return stack.isEmpty() ? null : KINDS.get(stack.getItem());
    }
}
