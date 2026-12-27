package games.brennan.dungeontrain.trader;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link TradeFallback}: the clicked trade is set aside only for items it doesn't take. */
final class TradeFallbackTest {

    private static final int PAPER_TRADE = 1;
    private static final int BOOK_TRADE = 2;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Row 0 cobblestone, row 1 paper, row 2 emeralds + a book. */
    private static MerchantOffers offers() {
        MerchantOffers offers = new MerchantOffers();
        offers.add(offer(new ItemCost(Items.COBBLESTONE, 22), Optional.empty(), Items.EMERALD));
        offers.add(offer(new ItemCost(Items.PAPER, 24), Optional.empty(), Items.EMERALD));
        offers.add(offer(new ItemCost(Items.EMERALD, 5), Optional.of(new ItemCost(Items.BOOK)), Items.ENCHANTED_BOOK));
        return offers;
    }

    private static MerchantOffer offer(ItemCost first, Optional<ItemCost> second, Item result) {
        return new MerchantOffer(first, second, new ItemStack(result), 4, 1, 0.05f);
    }

    private static boolean applies(ItemStack first, ItemStack second, int selected) {
        return TradeFallback.applies(offers(), first, second, selected);
    }

    @Test
    @DisplayName("an item for another trade sets the clicked trade aside, in either box")
    void otherItem() {
        assertTrue(applies(new ItemStack(Items.COBBLESTONE, 64), ItemStack.EMPTY, PAPER_TRADE));
        assertTrue(applies(ItemStack.EMPTY, new ItemStack(Items.COBBLESTONE, 64), PAPER_TRADE));
        assertTrue(applies(new ItemStack(Items.EMERALD, 5), new ItemStack(Items.PAPER), BOOK_TRADE));
    }

    @Test
    @DisplayName("too few of the clicked trade's item keeps the clicked trade")
    void tooFew() {
        assertFalse(applies(new ItemStack(Items.PAPER, 3), ItemStack.EMPTY, PAPER_TRADE));
    }

    @Test
    @DisplayName("a half-paid or swapped two-item price keeps the clicked trade")
    void twoItems() {
        assertFalse(applies(new ItemStack(Items.EMERALD, 5), ItemStack.EMPTY, BOOK_TRADE));
        assertFalse(applies(ItemStack.EMPTY, new ItemStack(Items.BOOK), BOOK_TRADE));
        assertFalse(applies(new ItemStack(Items.BOOK), new ItemStack(Items.EMERALD, 5), BOOK_TRADE));
    }

    @Test
    @DisplayName("a sold-out clicked trade isn't swapped for another that takes the same item")
    void soldOut() {
        MerchantOffers offers = offers();
        offers.get(PAPER_TRADE).setToOutOfStock();
        assertFalse(TradeFallback.applies(offers, new ItemStack(Items.PAPER, 64), ItemStack.EMPTY, PAPER_TRADE));
    }

    @Test
    @DisplayName("no clicked trade, or the first row, is left to vanilla, which checks every trade")
    void nothingClicked() {
        assertFalse(applies(new ItemStack(Items.PAPER, 64), ItemStack.EMPTY, 0));
        assertFalse(applies(new ItemStack(Items.PAPER, 64), ItemStack.EMPTY, 9));
    }
}
