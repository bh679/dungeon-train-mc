package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/**
 * Random durability for gear rolled onto a PlayerMob. Vanilla only wears down mob gear that drops by
 * chance; a PlayerMob's drops are guaranteed, so its gear would always arrive brand new.
 */
final class GearWear {

    private GearWear() {}

    /**
     * Give {@code stack} an even random durability, from one use short of breaking up to new: the same
     * range as chest loot. Call after the max-durability roll. No-op for items that can't wear.
     */
    static void applyRandom(ItemStack stack, RandomSource rng) {
        if (!stack.isDamageableItem()) return;
        int max = stack.getMaxDamage();
        if (max > 1) stack.setDamageValue(rng.nextInt(max - 1));
    }
}
