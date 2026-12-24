package games.brennan.dungeontrain.narrative;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The "settled" mark a chiseled bookshelf leaves on one of the mod's own books.
 *
 * <p>A settled book is taken as it is, so the mark has to survive what a stack survives on its way
 * from shelf to inventory (a copy), and must not disturb the book's identity, which the take still
 * needs to record it as seen.</p>
 */
class ShelfRandomBooksTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack book() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        RandomBookTag.stamp(stack, "the_wind", 2);
        return stack;
    }

    @Test
    @DisplayName("An unmarked stack is not settled")
    void plainStackIsNotSettled() {
        assertFalse(ShelfRandomBooks.isSettled(book()));
        assertFalse(ShelfRandomBooks.isSettled(ItemStack.EMPTY));
        assertFalse(ShelfRandomBooks.isSettled(null));
    }

    @Test
    @DisplayName("The mark survives a copy and leaves the book's identity alone")
    void markRoundTrips() {
        ItemStack stack = book();
        ShelfRandomBooks.markSettled(stack);

        assertTrue(ShelfRandomBooks.isSettled(stack));
        assertTrue(ShelfRandomBooks.isSettled(stack.copy()), "moving into an inventory copies the stack");
        RandomBookTag.RandomBookIdentity id = RandomBookTag.read(stack).orElseThrow();
        assertEquals("the_wind", id.basename());
        assertEquals(2, id.variantIndex());
    }

    @Test
    @DisplayName("Clearing removes only the mark")
    void clearRemovesOnlyTheMark() {
        ItemStack stack = book();
        ShelfRandomBooks.markSettled(stack);
        ShelfRandomBooks.clear(stack);

        assertFalse(ShelfRandomBooks.isSettled(stack));
        assertTrue(RandomBookTag.read(stack).isPresent());
        ShelfRandomBooks.clear(ItemStack.EMPTY);
        ShelfRandomBooks.clear(null);
    }

    @Test
    @DisplayName("Putting a stand-in back clears the mark, so the new book is judged afresh")
    void putBackStandInClears() {
        ItemStack stack = book();
        PlayerBookPendingTag.markPending(stack);
        ShelfRandomBooks.markSettled(stack);

        PendingBookPicker.putBackStandIn(stack);

        assertFalse(ShelfRandomBooks.isSettled(stack));
    }

    @Test
    @DisplayName("Two variants of one book are different books on a shelf")
    void keysTellVariantsApart() {
        assertNotEquals(ShelfRandomBooks.key("the_wind", 0), ShelfRandomBooks.key("the_wind", 1));
        assertNotEquals(ShelfRandomBooks.key("the_wind", 0), ShelfRandomBooks.key("lovenote", 0));
        assertEquals(ShelfRandomBooks.key("the_wind", 1), ShelfRandomBooks.key("the_wind", 1));
    }
}
