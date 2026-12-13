package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.train.CarriageSpan;

/**
 * Room-range rule for <em>Simon's Desperation</em>: the PlayerMob that takes the
 * player's gift must be in the player's own carriage (room) or the one next to it.
 * The flatbeds between carriage groups join the carriage on each side (see
 * {@link CarriageSpan}). Off the train there are no rooms, so a missing span never
 * counts. Pure.
 */
public final class GiftRoomRange {

    /** How many carriages apart giver and taker may be: same room or the next one. */
    static final int MAX_ROOMS_APART = 1;

    private GiftRoomRange() {}

    /** True when both spans are known and at most {@link #MAX_ROOMS_APART} carriages apart. */
    public static boolean withinOneRoom(CarriageSpan player, CarriageSpan mob) {
        if (player == null || mob == null) return false;
        return player.carriagesApart(mob) <= MAX_ROOMS_APART;
    }
}
