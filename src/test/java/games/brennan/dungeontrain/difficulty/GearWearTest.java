package games.brennan.dungeontrain.difficulty;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class GearWearTest {

    private static final int ROLLS = 4000;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static void assertEvenSpread(ItemStack template) {
        RandomSource rng = RandomSource.create(7);
        int max = template.getMaxDamage();
        int lowest = max, highest = 0;
        long total = 0;
        for (int i = 0; i < ROLLS; i++) {
            ItemStack stack = template.copy();
            GearWear.applyRandom(stack, rng);
            int damage = stack.getDamageValue();
            assertTrue(damage >= 0 && damage <= max - 2, template + " damage " + damage);
            lowest = Math.min(lowest, damage);
            highest = Math.max(highest, damage);
            total += damage;
        }
        assertTrue(lowest <= max / 20, template + " lowest " + lowest);
        assertTrue(highest >= max - 2 - max / 20, template + " highest " + highest);
        assertEquals(0.5, total / (double) ROLLS / max, 0.03, template + " average");
    }

    @Test
    @DisplayName("wear is even from new to nearly broken, and never breaks the item")
    void evenSpread() {
        for (Item item : List.of(Items.DIAMOND_SWORD, Items.IRON_CHESTPLATE, Items.BOW, Items.GOLDEN_PICKAXE)) {
            assertEvenSpread(new ItemStack(item));
        }
    }

    @Test
    @DisplayName("wear covers a raised max durability")
    void raisedMax() {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.MAX_DAMAGE, 1000);
        assertEvenSpread(sword);
    }

    @Test
    @DisplayName("items that can't wear are left alone")
    void skipsUnwearable() {
        RandomSource rng = RandomSource.create(7);
        ItemStack unbreakable = new ItemStack(Items.IRON_SWORD);
        unbreakable.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        for (ItemStack stack : List.of(unbreakable, new ItemStack(Items.BREAD), ItemStack.EMPTY)) {
            GearWear.applyRandom(stack, rng);
            assertEquals(0, stack.getDamageValue());
        }
        assertFalse(new ItemStack(Items.BREAD).isDamageableItem());
    }
}
