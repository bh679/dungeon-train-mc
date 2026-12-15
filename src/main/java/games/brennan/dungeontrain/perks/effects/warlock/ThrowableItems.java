package games.brennan.dungeontrain.perks.effects.warlock;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Map;

/** Which item is which {@link PerkThrow}. */
public final class ThrowableItems {

    private static final Map<Item, PerkThrow> THROWS = Map.of(
        Items.SNOWBALL, PerkThrow.SNOWBALL,
        Items.SLIME_BALL, PerkThrow.SLIMEBALL,
        Items.MAGMA_CREAM, PerkThrow.MAGMA_CREAM,
        Items.FIRE_CHARGE, PerkThrow.FIRE_CHARGE,
        Items.EGG, PerkThrow.EGG,
        Items.WIND_CHARGE, PerkThrow.WIND_CHARGE,
        Items.CLAY_BALL, PerkThrow.CLAY_BALL,
        Items.NETHER_BRICK, PerkThrow.NETHER_BRICK,
        Items.WITHER_SKELETON_SKULL, PerkThrow.WITHER_SKULL,
        Items.ENDER_PEARL, PerkThrow.ENDER_PEARL);

    private ThrowableItems() {}

    /** What {@code stack} is thrown as with the Throwables perk, or null when it isn't one of them. */
    public static PerkThrow of(ItemStack stack) {
        return stack.isEmpty() ? null : THROWS.get(stack.getItem());
    }
}
