package games.brennan.dungeontrain.item;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An Ender Chest's apples deleted, everything else kept. A vanilla apple stands in for the Cosmic Apple. */
class CosmicAppleEnderChestSweepTest {

    private static final UnaryOperator<ItemStack> WITHOUT = s -> CosmicAppleStrip.without(s, x -> x.is(Items.APPLE), x -> null);

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void applesGoAndABoxKeepsTheRest() {
        SimpleContainer chest = new SimpleContainer(27);
        ItemStack bread = new ItemStack(Items.BREAD, 4);
        chest.setItem(0, new ItemStack(Items.APPLE, 3));
        chest.setItem(1, bread);
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.APPLE), new ItemStack(Items.STONE, 5))));
        chest.setItem(5, box);

        assertEquals(2, CosmicAppleEnderChestSweep.strip(chest, WITHOUT));
        assertTrue(chest.getItem(0).isEmpty());
        assertSame(bread, chest.getItem(1));
        List<ItemStack> inBox = chest.getItem(5).get(DataComponents.CONTAINER).nonEmptyStream().toList();
        assertEquals(1, inBox.size());
        assertTrue(inBox.get(0).is(Items.STONE));
    }

    @Test
    void aChestWithoutApplesIsLeftAlone() {
        SimpleContainer chest = new SimpleContainer(27);
        ItemStack bread = new ItemStack(Items.BREAD, 4);
        chest.setItem(3, bread);
        assertEquals(0, CosmicAppleEnderChestSweep.strip(chest, WITHOUT));
        assertSame(bread, chest.getItem(3));
    }
}
