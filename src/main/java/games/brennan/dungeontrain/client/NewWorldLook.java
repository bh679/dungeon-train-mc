package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.menu.RelayReach;

import java.util.Locale;

/**
 * Everything a title-screen New World button shows for one (waiting nap, connection) pair: its word, its
 * colour and its hover line. Pure, so the whole table is unit-tested without a game.
 *
 * <ul>
 *   <li>Connected: green "New World", or the blue "Reboard" when a nap waits.</li>
 *   <li>Not connected, or internet features off: "Play Offline", or a greyed-blue "Reboard Offline".</li>
 *   <li>Still checking: the plain look.</li>
 * </ul>
 *
 * <p>The hover line says why the server can't be reached. With nothing to explain there, a Reboard whose run
 * the server handed over from another computer says so, with the day it was saved ({@link #tooltipDateMs}).</p>
 */
record NewWorldLook(String labelKey, float r, float g, float b, String tooltipKey, long tooltipDateMs, String friendName) {

    NewWorldLook(String labelKey, float r, float g, float b, String tooltipKey, long tooltipDateMs) {
        this(labelKey, r, g, b, tooltipKey, tooltipDateMs, null);
    }

    static final String NEW_WORLD_KEY = "gui.dungeontrain.new_world";
    static final String REBOARD_KEY = "gui.dungeontrain.new_world.reboard";
    static final String OFFLINE_KEY = "gui.dungeontrain.new_world.offline";
    static final String REBOARD_OFFLINE_KEY = "gui.dungeontrain.new_world.reboard_offline";
    static final String REASON_KEY_PREFIX = "gui.dungeontrain.new_world.reason.";
    /** "%s run from another computer"; its one argument is the save's date. */
    static final String ARRIVED_KEY = "gui.dungeontrain.new_world.reboard.arrived";

    /** "%1$s run in %2$s's world": the save's date and the friend. */
    static final String FRIEND_KEY = "gui.dungeontrain.new_world.reboard.friend";

    private static final float[] PLAIN = {1.0F, 1.0F, 1.0F};
    /** Shared with {@link GoOnlineButton}. */
    static final float[] GREEN = {0.45F, 0.95F, 0.45F};
    private static final float[] BLUE = {0.35F, 0.6F, 1.0F};
    /** The Reboard blue, greyed. */
    private static final float[] GREY_BLUE = {0.62F, 0.72F, 0.88F};

    static NewWorldLook of(boolean reboard, RelayReach.State reach, RelayReach.Reason reason) {
        return of(reboard, reach, reason, 0L);
    }

    /** @param arrivedSavedAtMs when the waiting run was saved, if it came from another computer; else 0 */
    static NewWorldLook of(boolean reboard, RelayReach.State reach, RelayReach.Reason reason, long arrivedSavedAtMs) {
        boolean offline = reach == RelayReach.State.OFFLINE || reach == RelayReach.State.INTERNET_OFF;
        String label;
        float[] tint;
        if (offline) {
            label = reboard ? REBOARD_OFFLINE_KEY : OFFLINE_KEY;
            tint = reboard ? GREY_BLUE : PLAIN;
        } else {
            label = reboard ? REBOARD_KEY : NEW_WORLD_KEY;
            if (reboard) tint = BLUE;
            else tint = reach == RelayReach.State.ONLINE ? GREEN : PLAIN;
        }
        String why = tooltipKey(reason);
        if (why == null && reboard && arrivedSavedAtMs > 0) return new NewWorldLook(label, tint[0], tint[1], tint[2], ARRIVED_KEY, arrivedSavedAtMs);
        return new NewWorldLook(label, tint[0], tint[1], tint[2], why, 0L);
    }

    /**
     * As this, for a run saved in {@code friend}'s world: the hover says so, before anything about the Dungeon
     * Train server, which that run doesn't need. Unchanged for null.
     */
    NewWorldLook inFriendsWorld(NextRunNap.Friend friend) {
        return friend == null ? this
            : new NewWorldLook(REBOARD_KEY, BLUE[0], BLUE[1], BLUE[2], FRIEND_KEY, friend.savedAtMs(), friend.hostName());
    }

    /** The lang key for a reason, or {@code null} when there is nothing to explain. */
    static String tooltipKey(RelayReach.Reason reason) {
        return reason == RelayReach.Reason.NONE ? null : REASON_KEY_PREFIX + reason.name().toLowerCase(Locale.ROOT);
    }
}
