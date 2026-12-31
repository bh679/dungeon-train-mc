package games.brennan.dungeontrain.liveroom;

/**
 * The one number a world offers to be paired on: what a look sends in its {@code carriage} field. Only
 * worlds whose numbers are close enough are paired. Nothing else in the link works this number out, so
 * a different measure can replace it here and nowhere else.
 *
 * <p>Read once, on the server thread, when a look opens.</p>
 */
@FunctionalInterface
public interface LiveRoomStrength {

    /** The number now, 0 to 65535 (anything outside is clamped when sent). */
    int now();

    /** Today's measure: how deep the train is at the room's door. */
    static LiveRoomStrength carriage(int depth) {
        return () -> depth;
    }
}
