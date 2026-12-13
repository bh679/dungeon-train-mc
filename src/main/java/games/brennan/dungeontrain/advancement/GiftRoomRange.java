package games.brennan.dungeontrain.advancement;

/**
 * Room-range rule for <em>Simon's Desperation</em>: the PlayerMob that takes the
 * player's gift must be in the player's own carriage (room) or the one next to it.
 * Off the train there are no rooms, so a missing index never counts. Pure.
 */
public final class GiftRoomRange {

    /** How many carriages apart giver and taker may be: same room or the next one. */
    static final int MAX_ROOMS_APART = 1;

    private GiftRoomRange() {}

    /** True when both carriage indices are known and at most {@link #MAX_ROOMS_APART} apart. */
    public static boolean withinOneRoom(Integer playerIdx, Integer mobIdx) {
        if (playerIdx == null || mobIdx == null) return false;
        return Math.abs((long) playerIdx - mobIdx) <= MAX_ROOMS_APART;
    }
}
