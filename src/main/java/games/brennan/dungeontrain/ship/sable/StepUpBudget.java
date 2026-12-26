package games.brennan.dungeontrain.ship.sable;

/**
 * How far one collision sweep may still lift a mob by stepping it up.
 *
 * <p>Sable steps a mob up when it is pushed into something low enough to walk onto, up to the mob's
 * step height. It asks again on every pass of every sub-step, up to 40 times a tick, and never adds
 * the lifts together. A mob knocked or running fast into a carriage wall was lifted over and over:
 * two blocks or more in one tick, head inside the ceiling, then out through the roof or the wall.
 * This keeps the total to one step height per tick, as vanilla does.</p>
 */
public final class StepUpBudget {

    /** Rounding left over from adding sixteenths. */
    static final double SLACK = 1.0E-6;

    private double lifted;

    /** A new sweep: nothing lifted yet. */
    public void reset() {
        lifted = 0.0;
    }

    /**
     * Take {@code lift} from what is left of this sweep's {@code stepHeight}.
     *
     * @return whether it fits; a lift that doesn't is not counted and must be undone
     */
    public boolean take(double lift, double stepHeight) {
        if (lift <= 0.0) return true;
        if (lifted + lift > stepHeight + SLACK) return false;
        lifted += lift;
        return true;
    }
}
