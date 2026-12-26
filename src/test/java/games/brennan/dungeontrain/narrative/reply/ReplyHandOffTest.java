package games.brennan.dungeontrain.narrative.reply;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One Book and Quill goes to a hand for a reply; the rest of its stack stays put and is never the reply. */
class ReplyHandOffTest {

    private static final int OFF = Inventory.SLOT_OFFHAND;
    private static final ReplyTag.Draft DRAFT = new ReplyTag.Draft(1, 1, "Old Tale", "Alice", 1);

    private Inventory inv;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void emptyInventory() {
        inv = new PlayerlessInventory();
        inv.selected = 0;
    }

    /** Vanilla's free slot search, without Dungeon Totems' check of the player (there is none in a unit test). */
    private static final class PlayerlessInventory extends Inventory {
        PlayerlessInventory() {
            super(null);
        }

        @Override
        public int getFreeSlot() {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).isEmpty()) return i;
            }
            return -1;
        }
    }

    private static ItemStack quills(int count) {
        ItemStack s = new ItemStack(Items.WRITABLE_BOOK, count);
        s.set(DataComponents.MAX_STACK_SIZE, 4);
        return s;
    }

    private void fillEmptySlots() {
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.getItem(i).isEmpty()) inv.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        }
    }

    private void assertSlot(int slot, net.minecraft.world.item.Item item, int count) {
        assertTrue(inv.getItem(slot).is(item), "slot " + slot + " holds " + inv.getItem(slot));
        assertEquals(count, inv.getItem(slot).getCount(), "count in slot " + slot);
    }

    /** Hand the book over, mark it as ReplyStart does, and check no Book and Quill was lost, made or also marked. */
    private ReplyHandOff.Placed placeAndMark(int slot) {
        int before = inv.countItem(Items.WRITABLE_BOOK);
        ReplyHandOff.Placed placed = ReplyHandOff.place(inv, slot);
        int handSlot = placed.hand() == InteractionHand.OFF_HAND ? OFF : inv.selected;
        assertSlot(handSlot, Items.WRITABLE_BOOK, 1);
        ReplyTag.stampDraft(inv.getItem(handSlot), DRAFT);

        int marked = ReplyTag.readDraft(placed.leftover()).isPresent() ? placed.leftover().getCount() : 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (ReplyTag.readDraft(inv.getItem(i)).isPresent()) marked += inv.getItem(i).getCount();
        }
        assertEquals(1, marked, "Book and Quills marked as the reply");
        assertEquals(before, inv.countItem(Items.WRITABLE_BOOK) + placed.leftover().getCount(), "total");
        return placed;
    }

    @Test
    void emptyMainHandLeavesTheStackWhereItWas() {
        inv.setItem(4, quills(2));
        ReplyHandOff.Placed placed = placeAndMark(4);
        assertEquals(InteractionHand.MAIN_HAND, placed.hand());
        assertSlot(4, Items.WRITABLE_BOOK, 1);
        assertTrue(placed.leftover().isEmpty());
    }

    @Test
    void emptyMainHandWorksWithAFullInventory() {
        inv.setItem(4, quills(3));
        fillEmptySlots();
        inv.setItem(0, ItemStack.EMPTY);
        ReplyHandOff.Placed placed = placeAndMark(4);
        assertSlot(4, Items.WRITABLE_BOOK, 2);
        assertTrue(placed.leftover().isEmpty());
    }

    @Test
    void stackInTheOffHandStaysThere() {
        inv.setItem(OFF, quills(2));
        assertEquals(InteractionHand.MAIN_HAND, placeAndMark(OFF).hand());
        assertSlot(OFF, Items.WRITABLE_BOOK, 1);
    }

    @Test
    void emptyOffHandIsUsedWhenTheMainHandIsBusy() {
        inv.setItem(0, new ItemStack(Items.IRON_SWORD));
        inv.setItem(4, quills(2));
        assertEquals(InteractionHand.OFF_HAND, placeAndMark(4).hand());
        assertSlot(0, Items.IRON_SWORD, 1);
        assertSlot(4, Items.WRITABLE_BOOK, 1);
    }

    @Test
    void stackInTheMainHandStaysThereWhenTheOffHandIsEmpty() {
        inv.setItem(0, quills(2));
        assertEquals(InteractionHand.OFF_HAND, placeAndMark(0).hand());
        assertSlot(0, Items.WRITABLE_BOOK, 1);
    }

    @Test
    void fullHandsMoveTheHeldItemNotTheStack() {
        inv.setItem(0, new ItemStack(Items.IRON_SWORD));
        inv.setItem(OFF, new ItemStack(Items.SHIELD));
        inv.setItem(20, quills(2));
        assertEquals(InteractionHand.MAIN_HAND, placeAndMark(20).hand());
        assertSlot(20, Items.WRITABLE_BOOK, 1);
        assertSlot(1, Items.IRON_SWORD, 1);
        assertSlot(OFF, Items.SHIELD, 1);
    }

    @Test
    void fullHandsWithTheStackInOneMoveTheRest() {
        inv.setItem(0, new ItemStack(Items.IRON_SWORD));
        inv.setItem(OFF, quills(3));
        assertEquals(InteractionHand.OFF_HAND, placeAndMark(OFF).hand());
        assertSlot(0, Items.IRON_SWORD, 1);
        assertSlot(1, Items.WRITABLE_BOOK, 2);
    }

    @Test
    void noRoomAnywhereDropsTheRestAndKeepsTheHeldItem() {
        inv.setItem(0, new ItemStack(Items.IRON_SWORD));
        inv.setItem(OFF, new ItemStack(Items.SHIELD));
        inv.setItem(20, quills(3));
        fillEmptySlots();
        ReplyHandOff.Placed placed = placeAndMark(20);
        assertEquals(InteractionHand.MAIN_HAND, placed.hand());
        assertSlot(20, Items.IRON_SWORD, 1);
        assertEquals(2, placed.leftover().getCount());
    }

    @Test
    void noRoomWithTheStackInTheOffHandDropsTheRest() {
        inv.setItem(OFF, quills(2));
        fillEmptySlots();
        ReplyHandOff.Placed placed = placeAndMark(OFF);
        assertEquals(InteractionHand.OFF_HAND, placed.hand());
        assertEquals(1, placed.leftover().getCount());
    }

    @Test
    void aSingleOneSwapsWithTheHeldItem() {
        inv.setItem(0, new ItemStack(Items.IRON_SWORD));
        inv.setItem(4, new ItemStack(Items.WRITABLE_BOOK));
        assertEquals(InteractionHand.MAIN_HAND, placeAndMark(4).hand());
        assertSlot(4, Items.IRON_SWORD, 1);
    }

    @Test
    void aStackWronglyMarkedBeforeIsRepaired() {
        ItemStack stack = quills(2);
        ReplyTag.stampDraft(stack, DRAFT);
        stack.set(DataComponents.CUSTOM_NAME, ReplyTag.draftName(DRAFT));
        inv.setItem(4, stack);
        placeAndMark(4);
        assertTrue(ItemStack.isSameItemSameComponents(quills(1), inv.getItem(4)), "the rest is a plain Book and Quill again");
    }
}
