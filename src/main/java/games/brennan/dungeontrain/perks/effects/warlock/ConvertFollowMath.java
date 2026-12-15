package games.brennan.dungeontrain.perks.effects.warlock;

/**
 * When a converted mob walks after its player: the vanilla wolf's distances
 * ({@code FollowOwnerGoal(10, 2)}), without the wolf's teleport.
 */
final class ConvertFollowMath {

    /** An idle convert this far from its player walks after them. */
    static final double START = 10.0;
    /** It stops walking this close. */
    static final double STOP = 2.0;

    private ConvertFollowMath() {}

    /** Whether an idle convert starts walking after its player. */
    static boolean startsWalking(double distanceSqr, boolean fighting) {
        return !fighting && distanceSqr >= START * START;
    }

    /** Whether a convert already walking after its player goes on. */
    static boolean keepsWalking(double distanceSqr, boolean fighting) {
        return !fighting && distanceSqr > STOP * STOP;
    }
}
