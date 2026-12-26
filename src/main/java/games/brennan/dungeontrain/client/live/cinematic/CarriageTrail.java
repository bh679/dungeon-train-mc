package games.brennan.dungeontrain.client.live.cinematic;

/**
 * Which carriages the player has already been through this life, as the range of carriage numbers
 * visited. A carriage strictly inside that range is one they have passed: its mobs are dealt with.
 *
 * <p>Kept on the player's own computer from the carriage number the server already sends, so it
 * starts again on a relog and on death. The two ends of the range do not count as passed: either
 * may be the edge of what the player has explored, with a fresh carriage next door.</p>
 */
public final class CarriageTrail {

    private boolean any;
    private int min;
    private int max;

    public void visit(int carriage) {
        if (!any) {
            any = true;
            min = carriage;
            max = carriage;
            return;
        }
        min = Math.min(min, carriage);
        max = Math.max(max, carriage);
    }

    public void reset() {
        any = false;
    }

    /** {@code carriage} lies between the furthest carriages reached in each direction. */
    public boolean passed(int carriage) {
        return any && carriage > min && carriage < max;
    }
}
