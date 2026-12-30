package games.brennan.dungeontrain.compat;

import java.util.List;

/**
 * A Creaking treats a PlayerMob like a player: it wakes when one looks at it, goes after it, and
 * stays awake while one is around. These are the decisions, with no world in them so they unit-test;
 * {@code mixin/vanillabackport/CreakingPlayerMobPreyMixin} reads the world and acts on them.
 *
 * <p>The numbers are the Creaking's own for players (VanillaBackport {@code Creaking.checkCanMove}).
 * Freezing an awake Creaking that a PlayerMob watches is not decided here.</p>
 */
public final class CreakingPrey {

    /** A look only wakes a Creaking from nearer than this (12 blocks, squared). */
    public static final double WAKE_RANGE_SQR = 144.0;

    /** Nothing chosen. */
    public static final int NONE = -1;

    /**
     * One PlayerMob near a Creaking.
     *
     * @param attackable the Creaking may attack it and is not allied to it
     * @param looking    it is looking at the Creaking
     * @param visible    the Creaking can see it
     * @param distSqr    squared distance between them
     */
    public record Candidate(boolean attackable, boolean looking, boolean visible, double distSqr) {}

    private CreakingPrey() {}

    /** Whether a Creaking stays awake: some PlayerMob it may attack is around. */
    public static boolean keepsAwake(List<Candidate> nearby) {
        for (Candidate c : nearby) {
            if (c.attackable()) return true;
        }
        return false;
    }

    /** Which PlayerMob wakes a sleeping Creaking: the first that looks at it from close enough. */
    public static int wakes(List<Candidate> nearby) {
        for (int i = 0; i < nearby.size(); i++) {
            Candidate c = nearby.get(i);
            if (c.attackable() && c.looking() && c.distSqr() < WAKE_RANGE_SQR) return i;
        }
        return NONE;
    }

    /** Which PlayerMob an awake Creaking with no target goes after: the nearest it can see. */
    public static int target(List<Candidate> nearby) {
        int best = NONE;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < nearby.size(); i++) {
            Candidate c = nearby.get(i);
            if (c.attackable() && c.visible() && c.distSqr() < bestDist) {
                best = i;
                bestDist = c.distSqr();
            }
        }
        return best;
    }
}
