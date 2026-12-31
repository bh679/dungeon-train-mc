package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.live.cinematic.CinematicShotRules.Cut;

/**
 * What the last outside shots showed about this computer: whether it stayed smooth while drawing the
 * world twice, and how many shots in a row it was too slow for.
 *
 * <p>A smooth computer gets longer shots and shorter gaps ({@link CinematicShotRules}); one that keeps
 * slowing down waits longer each time. Judged by shots that really ran, because the frame rate
 * before a shot says little about the second draw: a player capped at 60 shows 60 either way.</p>
 *
 * @param smooth    the last shot long enough to judge never dipped below the smooth bar
 * @param slowdowns shots in a row cut for load
 */
public record CinematicHeadroom(boolean smooth, int slowdowns) {

    /** Nothing known yet: ordinary timings. */
    public static final CinematicHeadroom UNKNOWN = new CinematicHeadroom(false, 0);

    /** A shot shorter than this says nothing either way (5 s). */
    static final int JUDGE_TICKS = 100;

    /** What is known once a shot that ran {@code ranTicks} has ended. */
    public CinematicHeadroom after(Cut cut, long ranTicks, int lowestFps, double lowestTps) {
        if (cut == Cut.LOAD) return new CinematicHeadroom(false, slowdowns + 1);
        if (ranTicks < JUDGE_TICKS) return this;
        return new CinematicHeadroom(CinematicLoadGate.smooth(lowestFps, lowestTps), 0);
    }
}
