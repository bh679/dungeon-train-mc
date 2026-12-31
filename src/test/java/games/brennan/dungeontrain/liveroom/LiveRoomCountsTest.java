package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The room's recorder: counts each way, and whether a first gift came before a first hit. */
class LiveRoomCountsTest {

    private static RoomResult result(LiveRoomTally tally) {
        return tally.result(30, RoomResult.NOBODY, 12);
    }

    @Test
    @DisplayName("nothing happened: all zero, nobody hit first, no order bit")
    void neither() {
        RoomResult result = result(new LiveRoomCounts());
        assertEquals(new RoomResult(30, 0, 0, RoomResult.NOBODY, RoomResult.NOBODY, 12, 0, 0, false, false), result);
    }

    @Test
    @DisplayName("gift then hit: this side's gift came first")
    void giftThenHit() {
        LiveRoomCounts counts = new LiveRoomCounts();
        counts.giftSent();
        counts.hitSent();
        RoomResult result = result(counts);
        assertTrue(result.giftFirst());
        assertFalse(result.peerGiftFirst());
        assertEquals(1, result.giftsSent());
        assertEquals(1, result.hitsSent());
        assertEquals(RoomResult.ME, result.firstHit());
    }

    @Test
    @DisplayName("hit then gift: not gift first, however many gifts follow")
    void hitThenGift() {
        LiveRoomCounts counts = new LiveRoomCounts();
        counts.hitSent();
        counts.giftSent();
        counts.giftSent();
        counts.hitSent();
        RoomResult result = result(counts);
        assertFalse(result.giftFirst());
        assertEquals(2, result.giftsSent());
        assertEquals(2, result.hitsSent());
    }

    @Test
    @DisplayName("gift only, or hit only: the bit needs both")
    void oneWithoutTheOther() {
        LiveRoomCounts giftOnly = new LiveRoomCounts();
        giftOnly.giftSent();
        assertFalse(result(giftOnly).giftFirst());
        assertEquals(RoomResult.NOBODY, result(giftOnly).firstHit());

        LiveRoomCounts hitOnly = new LiveRoomCounts();
        hitOnly.hitSent();
        assertFalse(result(hitOnly).giftFirst());
        assertEquals(RoomResult.ME, result(hitOnly).firstHit());
    }

    @Test
    @DisplayName("the other player is judged the same way, from what this world received")
    void theOtherPlayer() {
        LiveRoomCounts giftThenHit = new LiveRoomCounts();
        giftThenHit.giftReceived();
        giftThenHit.hitReceived();
        RoomResult betrayed = result(giftThenHit);
        assertTrue(betrayed.peerGiftFirst());
        assertFalse(betrayed.giftFirst());
        assertEquals(1, betrayed.giftsReceived());
        assertEquals(1, betrayed.hitsReceived());
        assertEquals(RoomResult.THEM, betrayed.firstHit());

        LiveRoomCounts hitThenGift = new LiveRoomCounts();
        hitThenGift.hitReceived();
        hitThenGift.giftReceived();
        assertFalse(result(hitThenGift).peerGiftFirst());

        LiveRoomCounts giftOnly = new LiveRoomCounts();
        giftOnly.giftReceived();
        assertFalse(result(giftOnly).peerGiftFirst());

        LiveRoomCounts hitOnly = new LiveRoomCounts();
        hitOnly.hitReceived();
        assertFalse(result(hitOnly).peerGiftFirst());
    }

    @Test
    @DisplayName("each player's order is their own: my gift before their hit sets no bit")
    void ordersDoNotCross() {
        LiveRoomCounts counts = new LiveRoomCounts();
        counts.giftSent();
        counts.hitReceived();
        counts.giftReceived();
        counts.hitSent();
        RoomResult result = result(counts);
        assertTrue(result.giftFirst(), "I gave, then (later) I hit");
        assertFalse(result.peerGiftFirst(), "they hit before they gave");
        assertEquals(RoomResult.THEM, result.firstHit(), "their hit was applied before mine");
    }

    @Test
    @DisplayName("two worlds counting the same applied events hand in accounts that agree")
    void twoWorldsAgree() {
        LiveRoomCounts a = new LiveRoomCounts();
        LiveRoomCounts b = new LiveRoomCounts();
        // A gives, A hits, B hits back, B gives: each event applied once in each world.
        a.giftSent();
        b.giftReceived();
        a.hitSent();
        b.hitReceived();
        b.hitSent();
        a.hitReceived();
        b.giftSent();
        a.giftReceived();
        RoomResult fromA = a.result(30, RoomResult.NOBODY, 12);
        RoomResult fromB = b.result(30, RoomResult.NOBODY, 12);
        assertEquals(fromA.hitsSent(), fromB.hitsReceived());
        assertEquals(fromA.giftsSent(), fromB.giftsReceived());
        assertEquals(fromB.hitsSent(), fromA.hitsReceived());
        assertEquals(fromB.giftsSent(), fromA.giftsReceived());
        assertEquals(RoomResult.ME, fromA.firstHit());
        assertEquals(RoomResult.THEM, fromB.firstHit());
        assertTrue(fromA.giftFirst() && fromB.peerGiftFirst(), "A's gift-first, seen by both: the relay scores it");
        assertFalse(fromB.giftFirst() || fromA.peerGiftFirst(), "B hit before giving, and both say so");
    }

    @Test
    @DisplayName("the result carries the seconds, the kill and the carriage it is given")
    void passesThrough() {
        RoomResult result = new LiveRoomCounts().result(75, RoomResult.THEM, 140);
        assertEquals(75, result.seconds());
        assertEquals(RoomResult.THEM, result.kill());
        assertEquals(140, result.carriage());
    }
}
