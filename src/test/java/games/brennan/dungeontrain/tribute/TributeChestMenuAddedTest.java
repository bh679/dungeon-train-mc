package games.brennan.dungeontrain.tribute;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What goes back to the player when a Tribute Chest closes without having been written. */
final class TributeChestMenuAddedTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("only what was put in since the chest was last stored, one stack per kind")
    void added() {
        List<ItemStack> stored = List.of(new ItemStack(Items.DIAMOND, 3), ItemStack.EMPTY, new ItemStack(Items.STICK, 2));
        List<ItemStack> now = List.of(new ItemStack(Items.DIAMOND, 5), new ItemStack(Items.DIAMOND, 2),
            new ItemStack(Items.IRON_SWORD));
        List<ItemStack> added = TributeChestMenu.added(stored, now);
        assertEquals(2, added.size());
        assertTrue(added.get(0).is(Items.DIAMOND));
        assertEquals(4, added.get(0).getCount());
        assertTrue(added.get(1).is(Items.IRON_SWORD));
    }

    @Test
    @DisplayName("nothing put in: nothing to hand back, whatever was taken out")
    void nothingAdded() {
        List<ItemStack> stored = List.of(new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.STICK, 2));
        assertTrue(TributeChestMenu.added(stored, List.of(new ItemStack(Items.DIAMOND, 3), ItemStack.EMPTY)).isEmpty());
    }
}
