package games.brennan.dungeontrain.tribute;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeVaultPayoutTest {

    private static long value(List<TributeVaultPayout.Slot> slots, List<TributeVaultPayout.Take> takes) {
        long total = 0;
        for (TributeVaultPayout.Take take : takes) {
            TributeVaultPayout.Slot slot = slots.stream().filter(s -> s.slot() == take.slot()).findFirst().orElseThrow();
            assertTrue(take.count() >= 1 && take.count() <= slot.count());
            total += take.count() * slot.unitValue();
        }
        return total;
    }

    @Test
    void capIsFiftyPlusTwoPerFiveCarriagesDoubledByTheKey() {
        assertEquals(50 * 16, TributeVaultPayout.capSixteenths(0, false));
        assertEquals(50 * 16, TributeVaultPayout.capSixteenths(4, false));
        assertEquals(52 * 16, TributeVaultPayout.capSixteenths(5, false));
        assertEquals(450 * 16, TributeVaultPayout.capSixteenths(1000, false));
        assertEquals(2 * 450 * 16, TributeVaultPayout.capSixteenths(1000, true));
        assertEquals(50 * 16, TributeVaultPayout.capSixteenths(-50, false));
    }

    @Test
    void keylessCarriageIsTheFirstVaultWhosePlainCapCoversTheItem() {
        assertEquals(0, TributeVaultPayout.keylessCarriage(1));
        assertEquals(0, TributeVaultPayout.keylessCarriage(50 * 16));
        assertEquals(5, TributeVaultPayout.keylessCarriage(50 * 16 + 1));
        assertEquals(5, TributeVaultPayout.keylessCarriage(52 * 16));
        assertEquals(10, TributeVaultPayout.keylessCarriage(52 * 16 + 1));
        assertEquals(1000, TributeVaultPayout.keylessCarriage(450 * 16));
        for (long v = 1; v < 20_000; v += 37) {
            int d = TributeVaultPayout.keylessCarriage(v);
            assertTrue(TributeVaultPayout.capSixteenths(d, false) >= v);
            if (d > 0) assertTrue(TributeVaultPayout.capSixteenths(d - 1, false) < v);
        }
    }

    @Test
    void drawNeverPassesTheCapAndSplitsStacks() {
        List<TributeVaultPayout.Slot> slots = List.of(
            new TributeVaultPayout.Slot(0, 64, 16),   // 64 emeralds' worth
            new TributeVaultPayout.Slot(3, 1, 300),
            new TributeVaultPayout.Slot(7, 10, 1));
        long cap = TributeVaultPayout.capSixteenths(0, false);
        for (long seed = 0; seed < 200; seed++) {
            List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots, cap, seed);
            long paid = value(slots, takes);
            assertTrue(paid <= cap, "seed " + seed + " paid " + paid);
            assertFalse(takes.isEmpty());
        }
    }

    @Test
    void drawFillsUpWhenEverythingIsCheap() {
        List<TributeVaultPayout.Slot> slots = List.of(new TributeVaultPayout.Slot(2, 64, 16), new TributeVaultPayout.Slot(4, 64, 16));
        long cap = TributeVaultPayout.capSixteenths(0, false);
        assertEquals(cap, value(slots, TributeVaultPayout.draw(slots, cap, 42)));
    }

    @Test
    void nothingFitsMeansNothingPaid() {
        List<TributeVaultPayout.Slot> slots = List.of(new TributeVaultPayout.Slot(0, 1, 51 * 16));
        long plain = TributeVaultPayout.capSixteenths(0, false);
        long keyed = TributeVaultPayout.capSixteenths(0, true);
        assertTrue(TributeVaultPayout.draw(slots, plain, 1).isEmpty());
        assertFalse(TributeVaultPayout.anyFits(slots, plain));
        assertTrue(TributeVaultPayout.anyFits(slots, keyed));
        assertEquals(List.of(new TributeVaultPayout.Take(0, 1)), TributeVaultPayout.draw(slots, keyed, 1));
    }

    @Test
    void keyOnlyCountsForAnItemBetweenTheTwoCaps() {
        long plain = TributeVaultPayout.capSixteenths(0, false);
        long keyed = TributeVaultPayout.capSixteenths(0, true);
        assertEquals(TributeVaultPayout.KeyVerdict.EMPTY, verdict(plain, keyed), "empty chest");
        assertEquals(TributeVaultPayout.KeyVerdict.EMPTY,
            verdict(plain, keyed, new TributeVaultPayout.Slot(0, 0, plain + 1)), "only an emptied slot");
        assertEquals(TributeVaultPayout.KeyVerdict.NOT_NEEDED, verdict(plain, keyed,
            new TributeVaultPayout.Slot(0, 64, 1), new TributeVaultPayout.Slot(1, 64, 16)),
            "only cheap items: an empty hand reaches them all");
        assertEquals(TributeVaultPayout.KeyVerdict.NOT_NEEDED,
            verdict(plain, keyed, new TributeVaultPayout.Slot(0, 1, plain)), "exactly the plain cap");
        assertEquals(TributeVaultPayout.KeyVerdict.UNLOCKS,
            verdict(plain, keyed, new TributeVaultPayout.Slot(0, 1, plain + 1)), "just over the plain cap");
        assertEquals(TributeVaultPayout.KeyVerdict.UNLOCKS,
            verdict(plain, keyed, new TributeVaultPayout.Slot(0, 1, keyed)), "exactly the keyed cap");
        assertEquals(TributeVaultPayout.KeyVerdict.TOO_VALUABLE,
            verdict(plain, keyed, new TributeVaultPayout.Slot(0, 1, keyed + 1)), "out of reach even with a key");
        assertEquals(TributeVaultPayout.KeyVerdict.TOO_VALUABLE, verdict(plain, keyed,
            new TributeVaultPayout.Slot(0, 64, 1), new TributeVaultPayout.Slot(3, 1, keyed + 1)),
            "cheap items plus one out of reach");
        assertEquals(TributeVaultPayout.KeyVerdict.UNLOCKS, verdict(plain, keyed,
            new TributeVaultPayout.Slot(0, 10, 1),
            new TributeVaultPayout.Slot(4, 1, keyed + 50),
            new TributeVaultPayout.Slot(9, 1, plain + 16)), "one reachable item wins over one out of reach");
    }

    @Test
    void eachRefusalHasItsOwnLine() {
        assertEquals("chat.dungeontrain.tribute_vault.key_not_needed",
            TributeVaultOpen.refusalLine(TributeVaultPayout.KeyVerdict.NOT_NEEDED));
        assertEquals("chat.dungeontrain.tribute_vault.key_not_needed.deeper",
            TributeVaultOpen.refusalLine(TributeVaultPayout.KeyVerdict.TOO_VALUABLE));
        assertEquals("chat.dungeontrain.tribute_vault.key_not_needed.empty",
            TributeVaultOpen.refusalLine(TributeVaultPayout.KeyVerdict.EMPTY));
    }

    private static TributeVaultPayout.KeyVerdict verdict(long plain, long keyed, TributeVaultPayout.Slot... slots) {
        return TributeVaultPayout.keyVerdict(List.of(slots), plain, keyed);
    }

    @Test
    void valuelessItemsCountAsOneSixteenth() {
        assertEquals(1, new TributeVaultPayout.Slot(0, 5, 0).unitValue());
        assertTrue(TributeVaultPayout.draw(List.of(), 100, 1).isEmpty());
    }

    /** How many different items {@code takes} pays. */
    private static long kinds(List<TributeVaultPayout.Slot> slots, List<TributeVaultPayout.Take> takes) {
        return takes.stream().map(t -> slots.stream().filter(s -> s.slot() == t.slot()).findFirst().orElseThrow().kind())
            .distinct().count();
    }

    /** How often each number of different items came out of 4000 openings of a full chest of cheap items. */
    private static int[] stacksSeen(long cap, long plainCap) {
        List<TributeVaultPayout.Slot> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) slots.add(new TributeVaultPayout.Slot(i, 64, 1 + i));
        int[] seen = new int[5];
        for (long seed = 0; seed < 4000; seed++) {
            List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots, cap, plainCap, seed);
            assertTrue(value(slots, takes) <= cap);
            assertEquals(takes.size(), kinds(slots, takes));
            seen[takes.size()]++;
        }
        return seen;
    }

    @Test
    void paysOneOrTwoStacksWithoutAKeyAndThreeOrFourWithOne() {
        long plain = TributeVaultPayout.capSixteenths(0, false);
        int[] byHand = stacksSeen(plain, plain);
        assertEquals(4000, byHand[1] + byHand[2]);
        assertTrue(byHand[1] > 1700 && byHand[2] > 1700, byHand[1] + " ones, " + byHand[2] + " twos");
        int[] byKey = stacksSeen(TributeVaultPayout.capSixteenths(0, true), plain);
        assertEquals(4000, byKey[3] + byKey[4]);
        assertTrue(byKey[3] > 1700 && byKey[4] > 1700, byKey[3] + " threes, " + byKey[4] + " fours");
    }

    @Test
    void neverPaysTwoStacksOfOneItem() {
        List<TributeVaultPayout.Slot> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) slots.add(new TributeVaultPayout.Slot(i, 64, 1, i % 5));
        long cap = TributeVaultPayout.capSixteenths(0, false);
        for (long seed = 0; seed < 500; seed++) {
            List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots, cap, seed);
            assertTrue(takes.size() <= 2);
            assertEquals(takes.size(), kinds(slots, takes), "seed " + seed);
            assertEquals(64L * takes.size(), value(slots, takes), "cheap stacks come out whole");
        }
    }

    @Test
    void aBigStackLeavesRoomForTheOthers() {
        List<TributeVaultPayout.Slot> slots = new ArrayList<>();
        for (int i = 0; i < 6; i++) slots.add(new TributeVaultPayout.Slot(i, 64, 100));
        long cap = TributeVaultPayout.capSixteenths(0, false);
        for (long seed = 0; seed < 500; seed++) {
            List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots, cap, seed);
            assertEquals(800, value(slots, takes), "each stack alone could fill the cap");
        }
        assertTrue(java.util.stream.LongStream.range(0, 100)
            .anyMatch(seed -> TributeVaultPayout.draw(slots, cap, seed).size() == 2));
    }

    @Test
    void aKeyAlwaysPaysSomethingThatNeededIt() {
        long plain = TributeVaultPayout.capSixteenths(0, false);
        long keyed = TributeVaultPayout.capSixteenths(0, true);
        List<TributeVaultPayout.Slot> slots = new ArrayList<>();
        for (int i = 0; i < 26; i++) slots.add(new TributeVaultPayout.Slot(i, 64, 16));
        slots.add(new TributeVaultPayout.Slot(26, 1, plain + 1));
        for (long seed = 0; seed < 500; seed++) {
            List<TributeVaultPayout.Take> takes = TributeVaultPayout.draw(slots, keyed, plain, seed);
            assertTrue(takes.contains(new TributeVaultPayout.Take(26, 1)), "seed " + seed);
            assertTrue(value(slots, takes) <= keyed);
            assertTrue(kinds(slots, takes) <= 4);
        }
    }
}
