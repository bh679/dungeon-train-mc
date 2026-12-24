package games.brennan.dungeontrain.tribute;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a hopper is told it gave a Tribute Chest. */
final class TributeChestHopperInsertTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final List<ItemStack> put = new ArrayList<>();

    private ItemStack insert(ItemStack inSlot, ItemStack stack, boolean simulate, boolean written) {
        return TributeChestHopperInput.insert(inSlot, stack, simulate, now -> {
            put.add(now);
            return written;
        });
    }

    @Test
    @DisplayName("the chest could not be written: the hopper keeps its item")
    void notWritten() {
        ItemStack stack = new ItemStack(Items.DIAMOND, 4);
        assertSame(stack, insert(ItemStack.EMPTY, stack, false, false));
        assertSame(stack, insert(new ItemStack(Items.DIAMOND, 62), stack, false, false));
        assertEquals(4, stack.getCount());
    }

    @Test
    @DisplayName("written: the hopper gives what fits")
    void written() {
        assertTrue(insert(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 4), false, true).isEmpty());
        assertEquals(4, put.get(0).getCount());
        assertEquals(2, insert(new ItemStack(Items.DIAMOND, 62), new ItemStack(Items.DIAMOND, 4), false, true).getCount());
        assertEquals(64, put.get(1).getCount());
    }

    @Test
    @DisplayName("only asking: nothing is stored")
    void simulated() {
        assertTrue(insert(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 4), true, false).isEmpty());
        assertTrue(put.isEmpty());
    }

    @Test
    @DisplayName("no room, or another item in the slot: nothing is stored")
    void noRoom() {
        ItemStack stack = new ItemStack(Items.DIAMOND, 4);
        assertSame(stack, insert(new ItemStack(Items.DIAMOND, 64), stack, false, true));
        assertSame(stack, insert(new ItemStack(Items.STICK, 1), stack, false, true));
        assertTrue(put.isEmpty());
    }
}
