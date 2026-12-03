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

    private static Stack em(int n) {
        return new Stack("minecraft:emerald", EmeraldPrice.EMERALD_HASH, n);
    }

    private static Stack blocks(int n) {
        return new Stack("minecraft:emerald_block", EmeraldPrice.BLOCK_HASH, n);
    }

    @Test
    void anyMixOfEmeraldsAndBlocksThatAddsUpPaysAPrice() {
        // AshSeven's 596, as the slots show it, and other mixes of the same value.
        assertEquals(Result.EXACT, PaymentCheck.classify(List.of(), List.of(blocks(64), blocks(2), em(2)), 596));
        assertEquals(Result.EXACT, PaymentCheck.classify(List.of(), List.of(blocks(60), em(56)), 596));
        assertEquals(Result.EXACT, PaymentCheck.classify(List.of(), List.of(em(2), blocks(66)), 596));
        assertEquals(Result.EXACT, PaymentCheck.classify(List.of(), List.of(em(40)), 40));
    }

    @Test
    void lessIsAnOfferAndMoreAnOverpay() {
        assertEquals(Result.EMPTY, PaymentCheck.classify(List.of(), List.of(), 596));
        assertEquals(Result.SHORT, PaymentCheck.classify(List.of(), List.of(blocks(66), em(1)), 596));
        assertEquals(Result.SHORT, PaymentCheck.classify(List.of(), List.of(BLAZE_4), 596));
        assertEquals(Result.OVER, PaymentCheck.classify(List.of(), List.of(blocks(67)), 596));
        assertEquals(Result.OVER, PaymentCheck.classify(List.of(), List.of(blocks(64), blocks(2), em(2), BLAZE_4), 596));
    }

    @Test
    void onlyPlainEmeraldsAreMoney() {
        // A named or otherwise changed emerald has another hash: it is just an item.
        assertEquals(Result.SHORT, PaymentCheck.classify(List.of(), List.of(new Stack("minecraft:emerald", "named", 40)), 40));
    }

    @Test
    void aPriceWithAnItemAskNeedsBoth() {
        assertEquals(Result.EXACT, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4, blocks(7), em(7)), 70));
        assertEquals(Result.EXACT, PaymentCheck.classify(ASK, List.of(em(64), DIAMONDS_12, em(6), BLAZE_4), 70));
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4), 70));
        assertEquals(Result.SHORT, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, blocks(8)), 70));
        assertEquals(Result.OVER, PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4, blocks(8)), 70));
        assertEquals(Result.OVER, PaymentCheck.classify(ASK,
            List.of(DIAMONDS_12, BLAZE_4, blocks(7), em(7), new Stack("minecraft:apple", "c", 4)), 70));
    }

    @Test
    void noPriceIsTheOldCheck() {
        assertEquals(PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4)),
            PaymentCheck.classify(ASK, List.of(DIAMONDS_12, BLAZE_4), 0));
        assertEquals(Result.SHORT, PaymentCheck.classify(List.of(), List.of(em(40)), 0));
    }
}
