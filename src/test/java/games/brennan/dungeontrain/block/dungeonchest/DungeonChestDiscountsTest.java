package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What share of its worth each kind of gear is let off. */
class DungeonChestDiscountsTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static void off(int percent, Item... items) {
        for (Item item : List.of(items)) {
            assertEquals(percent, DungeonChestDiscounts.percentOff(new ItemStack(item)), item.toString());
        }
    }

    @Test
    void theSimplerTheMaterialTheMoreIsTakenOff() {
        off(80, Items.WOODEN_SWORD, Items.WOODEN_HOE, Items.LEATHER_BOOTS);
        off(70, Items.STONE_AXE, Items.TURTLE_HELMET);
        off(65, Items.GOLDEN_SHOVEL, Items.GOLDEN_HELMET, Items.CHAINMAIL_LEGGINGS);
        off(60, Items.IRON_SWORD, Items.IRON_CHESTPLATE);
        off(50, Items.DIAMOND_PICKAXE, Items.DIAMOND_BOOTS);
        off(40, Items.NETHERITE_SWORD, Items.NETHERITE_HELMET);
    }

    @Test
    void weaponsOfOneMaterialHaveTheirOwn() {
        off(60, Items.BOW, Items.CROSSBOW);
        off(50, Items.TRIDENT);
        off(40, Items.MACE);
    }

    @Test
    void anythingElseIsFortyPercentOff() {
        off(40, Items.SHIELD, Items.ZOMBIE_HEAD, Items.CARVED_PUMPKIN);
    }
}
