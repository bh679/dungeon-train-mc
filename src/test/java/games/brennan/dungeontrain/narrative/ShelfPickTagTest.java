package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.narrative.ShelfPickTag.Pick;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mark a chiseled bookshelf leaves on a book it has chosen and is showing.
 *
 * <p>Two things ride on it. The mark must carry everything needed to hand the book to whoever takes
 * it, because by then the book may have left the relay's window. And {@link ShelfPickTag#suits} is
 * the whole of the rule for a taker the shelf did not choose for: Kid mode and the political filter
 * are honoured, nothing else is asked.</p>
 */
class ShelfPickTagTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack book() {
        return new ItemStack(Items.WRITTEN_BOOK);
    }

    @Test
    @DisplayName("An unmarked stack is not a shelf pick")
    void plainStackIsNotAPick() {
        assertFalse(ShelfPickTag.is(book()));
        assertFalse(ShelfPickTag.is(ItemStack.EMPTY));
        assertFalse(ShelfPickTag.is(null));
        assertTrue(ShelfPickTag.read(book()).isEmpty());
    }

    @Test
    @DisplayName("A marked book remembers the id, both content flags and the writer")
    void roundTrips() {
        ItemStack stack = book();
        Pick pick = new Pick(4711, false, true, "Ada", "p123");
        ShelfPickTag.stamp(stack, pick);

        assertTrue(ShelfPickTag.is(stack));
        assertEquals(pick, ShelfPickTag.read(stack).orElseThrow());
        assertEquals(pick, ShelfPickTag.read(stack.copy()).orElseThrow(), "a copy is still the shelf's pick");
    }

    @Test
    @DisplayName("Book id 0 is still a mark")
    void idZeroCounts() {
        ItemStack stack = book();
        ShelfPickTag.stamp(stack, new Pick(0, true, false, "", ""));
        assertTrue(ShelfPickTag.is(stack));
    }

    @Test
    @DisplayName("A new pick replaces the old one, as a reloaded shelf does")
    void restampReplaces() {
        ItemStack stack = book();
        ShelfPickTag.stamp(stack, new Pick(1, true, false, "Ada", "p1"));
        ShelfPickTag.stamp(stack, new Pick(2, false, true, "Bo", "p2"));
        assertEquals(new Pick(2, false, true, "Bo", "p2"), ShelfPickTag.read(stack).orElseThrow());
    }

    @Test
    @DisplayName("The mark comes from the pool book it shows")
    void pickOfPoolBook() {
        SharedBookPool.PoolBook book = new SharedBookPool.PoolBook(9, "Title", "Ada", List.of("p"), "en_us", 1,
                false, true, SharedBookPool.STATUS_UNKNOWN, false, 0, 0, false, "p9");
        assertEquals(new Pick(9, false, true, "Ada", "p9"), Pick.of(book));
    }

    @Test
    @DisplayName("Marking and clearing leave the pending marker alone")
    void pendingMarkerUntouched() {
        ItemStack stack = book();
        PlayerBookPendingTag.markPending(stack);
        ShelfPickTag.stamp(stack, new Pick(7, true, false, "Ada", ""));
        assertTrue(PlayerBookPendingTag.isPending(stack), "a shown book has not been found yet");

        ShelfPickTag.clear(stack);
        assertFalse(ShelfPickTag.is(stack));
        assertTrue(PlayerBookPendingTag.isPending(stack));
    }

    @Test
    @DisplayName("Clearing an unmarked stack does nothing")
    void clearIsSafe() {
        ItemStack stack = book();
        ShelfPickTag.clear(stack);
        ShelfPickTag.clear(ItemStack.EMPTY);
        ShelfPickTag.clear(null);
        assertFalse(ShelfPickTag.is(stack));
    }

    @Test
    @DisplayName("Kid mode keeps only kid safe picks")
    void kidMode() {
        assertTrue(ShelfPickTag.suits(new Pick(1, true, false, "", ""), true, false));
        assertFalse(ShelfPickTag.suits(new Pick(1, false, false, "", ""), true, false));
        assertTrue(ShelfPickTag.suits(new Pick(1, false, false, "", ""), false, false), "not in Kid mode: kept");
    }

    @Test
    @DisplayName("The political filter keeps only non-political picks")
    void politicalFilter() {
        assertTrue(ShelfPickTag.suits(new Pick(1, true, false, "", ""), false, true));
        assertFalse(ShelfPickTag.suits(new Pick(1, true, true, "", ""), false, true));
        assertTrue(ShelfPickTag.suits(new Pick(1, true, true, "", ""), false, false), "filter off: kept");
    }

    @Test
    @DisplayName("With both on, either one failing swaps the book")
    void bothFilters() {
        assertTrue(ShelfPickTag.suits(new Pick(1, true, false, "", ""), true, true));
        assertFalse(ShelfPickTag.suits(new Pick(1, false, false, "", ""), true, true));
        assertFalse(ShelfPickTag.suits(new Pick(1, true, true, "", ""), true, true));
        assertFalse(ShelfPickTag.suits(new Pick(1, false, true, "", ""), true, true));
    }

    @Test
    @DisplayName("Putting a stand-in back removes the mark and leaves the book pending")
    void putBackStandIn() {
        ItemStack stack = book();
        PlayerBookPendingTag.markPending(stack);
        ShelfPickTag.stamp(stack, new Pick(7, false, false, "Ada", ""));

        PendingBookPicker.putBackStandIn(stack);

        assertFalse(ShelfPickTag.is(stack));
        assertTrue(PlayerBookPendingTag.isPending(stack), "still waiting for a book of the holder's own");
    }
}
