package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.trader.consign.PaymentCheck.Result;
import games.brennan.dungeontrain.trader.consign.PaymentCheck.Stack;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaymentCheckTest {

    private static final Stack DIAMONDS_12 = new Stack("minecraft:diamond", "a", 12);
    private static final Stack BLAZE_4 = new Stack("minecraft:blaze_powder", "b", 4);
    private static final List<Stack> ASK = List.of(DIAMONDS_12, BLAZE_4);

    @Test
    void nothingInTheSlotsIsEmpty() {
        assertEquals(Result.EMPTY, PaymentCheck.classify(ASK, List.of()));
    }

    @Test
    void exactlyTheAskTrades() {
        assertEquals(Result.EXACT, PaymentCheck.classify(ASK, List.of(BLAZE_4, DIAMONDS_12)));
    }

    @Test
    void lessOrDifferentIsAnOffer() {
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(DIAMONDS_12)));
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(new Stack("minecraft:diamond", "a", 11), BLAZE_4)));
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(new Stack("minecraft:diamond", "other", 12), BLAZE_4)));
    }

    @Test
    void theAskPlusExtraStacksOverpays() {
        assertEquals(Result.OVER, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4, new Stack("minecraft:apple", "c", 4))));
        // A bigger stack in an asked slot isn't an overpay: the market matches each asked stack by count.
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(new Stack("minecraft:diamond", "a", 20), BLAZE_4)));
    }

    @Test
    void aBarterListingIsAlwaysAnOffer() {
        assertEquals(Result.SHORT, PaymentCheck.classify(List.of(), List.of(DIAMONDS_12)));
    }

    @Test
    void twoAskedStacksOfOneItemNeedTwoSlots() {
        List<Stack> ask = List.of(DIAMONDS_12, DIAMONDS_12);
        assertEquals(Result.SHORT, PaymentCheck.classify(ask, List.of(DIAMONDS_12)));
        assertEquals(Result.EXACT, PaymentCheck.classify(ask, List.of(DIAMONDS_12, DIAMONDS_12)));
    }

    @Test
    void anEmeraldPriceAloneTradesWithEmptySlotsWhenTheInventoryCoversIt() {
        assertEquals(Result.EXACT, PaymentCheck.classify(List.of(), List.of(), 596, 596));
        assertEquals(Result.NEED_EMERALDS, PaymentCheck.classify(List.of(), List.of(), 596, 595));
        // With no item ask, anything in the slots is an offer, not an overpay on top of the price.
        assertEquals(Result.SHORT, PaymentCheck.classify(List.of(), List.of(BLAZE_4), 596, 1000));
    }

    @Test
    void aPriceWithAnItemAskNeedsBoth() {
        assertEquals(Result.EXACT, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4), 70, 70));
        assertEquals(Result.NEED_EMERALDS, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4), 70, 10));
        assertEquals(Result.EMPTY, PaymentCheck.classify(ASK, List.of(), 70, 70));
        assertEquals(Result.OVER, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4, new Stack("minecraft:apple", "c", 4)), 70, 70));
        // Slots that don't pay the item ask are an offer, whatever the inventory holds.
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(DIAMONDS_12), 70, 0));
    }

    @Test
    void noPriceIsTheOldCheck() {
        assertEquals(PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4)),
            PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4), 0, 0));
    }
}
