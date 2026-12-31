package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.RoomResult;

/**
 * The one {@link LiveRoomTally}: plain counters, and for each player the place in the room's order
 * of their first hit and their first gift.
 */
public final class LiveRoomCounts implements LiveRoomTally {

    private static final int NEVER = 0;

    private int hitsSent;
    private int hitsReceived;
    private int giftsSent;
    private int giftsReceived;
    /** Goes up with every event counted, so two "firsts" can be told apart. */
    private int events;
    private int firstHitSentAt = NEVER;
    private int firstHitReceivedAt = NEVER;
    private int firstGiftSentAt = NEVER;
    private int firstGiftReceivedAt = NEVER;

    @Override public void hitSent() {
        hitsSent++;
        if (firstHitSentAt == NEVER) firstHitSentAt = ++events;
    }

    @Override public void hitReceived() {
        hitsReceived++;
        if (firstHitReceivedAt == NEVER) firstHitReceivedAt = ++events;
    }

    @Override public void giftSent() {
        giftsSent++;
        if (firstGiftSentAt == NEVER) firstGiftSentAt = ++events;
    }

    @Override public void giftReceived() {
        giftsReceived++;
        if (firstGiftReceivedAt == NEVER) firstGiftReceivedAt = ++events;
    }

    @Override public RoomResult result(int seconds, int kill, int carriage) {
        return new RoomResult(seconds, hitsSent, giftsSent, firstHit(), kill, carriage, hitsReceived, giftsReceived,
            giftCameFirst(firstGiftSentAt, firstHitSentAt), giftCameFirst(firstGiftReceivedAt, firstHitReceivedAt));
    }

    private int firstHit() {
        if (firstHitSentAt == NEVER && firstHitReceivedAt == NEVER) return RoomResult.NOBODY;
        if (firstHitReceivedAt == NEVER) return RoomResult.ME;
        if (firstHitSentAt == NEVER) return RoomResult.THEM;
        return firstHitSentAt < firstHitReceivedAt ? RoomResult.ME : RoomResult.THEM;
    }

    /** Only a player who both gave and hit, gift first. */
    private static boolean giftCameFirst(int giftAt, int hitAt) {
        return giftAt != NEVER && hitAt != NEVER && giftAt < hitAt;
    }
}
