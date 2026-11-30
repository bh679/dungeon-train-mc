package games.brennan.dungeontrain.trader.consign;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ConsignmentAskTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void anAskKeepsUpToEightStacksAndDropsEmptyOnes() {
        List<ItemStack> ask = new ArrayList<>(List.of(new ItemStack(Items.DIAMOND, 12), ItemStack.EMPTY,
            new ItemStack(Items.ENDER_PEARL, 4)));
        assertEquals(2, ConsignmentActions.cleanAsk(ask).size());
        assertEquals(8, ConsignmentActions.cleanAsk(Collections.nCopies(8, new ItemStack(Items.EMERALD))).size());
        assertNull(ConsignmentActions.cleanAsk(Collections.nCopies(9, new ItemStack(Items.EMERALD))));
    }

    @Test
    void anAskOverAFullStackIsRefused() {
        assertNull(ConsignmentActions.cleanAsk(List.of(new ItemStack(Items.ENDER_PEARL, 17))));
    }

    @Test
    void aBookAndQuillsPagesAreItsTerms() {
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        book.set(DataComponents.WRITABLE_BOOK_CONTENT,
            new WritableBookContent(List.of(Filterable.passThrough("Pearls"), Filterable.passThrough("or shells"))));
        assertEquals("Pearls\n\nor shells", ConsignmentBooks.text(book));
        assertNull(ConsignmentBooks.text(new ItemStack(Items.WRITABLE_BOOK)));
        assertNull(ConsignmentBooks.text(new ItemStack(Items.DIAMOND)));
    }

    @Test
    void aNoteIsTrimmedCappedAndBlankMeansNone() {
        assertNull(ConsignmentActions.cleanNote("   "));
        assertNull(ConsignmentActions.cleanNote(null));
        assertEquals("food or arrows", ConsignmentActions.cleanNote("  food or arrows "));
        assertEquals(ConsignmentActions.MAX_NOTE, ConsignmentActions.cleanNote("x".repeat(400)).length());
    }
}
