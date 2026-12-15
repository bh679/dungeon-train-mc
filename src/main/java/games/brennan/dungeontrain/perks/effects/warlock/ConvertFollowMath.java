package games.brennan.dungeontrain.perks.effects.warlock;

/**
 * When a converted mob stays, walks after its player or teleports to them. The idle numbers are the
 * vanilla wolf's ({@code FollowOwnerGoal(10, 2)}, {@code shouldTryTeleportToOwner} at 12).
 */
final class ConvertFollowMath {

    /** An idle convert this far from its player walks after them. */
    static final double START = 10.0;
    /** It stops walking this close. */
    static final double STOP = 2.0;
    /** An idle convert this far away teleports. */
    static final double TELEPORT = 12.0;
    /** A fighting convert holds its fight up to this far from its player, then drops it and teleports. */
    static final double FIGHT_LEASH = 24.0;

    private ConvertFollowMath() {}

    /** Too far from its player: an idle convert from {@link #TELEPORT}, a fighting one past {@link #FIGHT_LEASH}. */
    static boolean teleports(double distanceSqr, boolean fighting) {
        return fighting ? distanceSqr > FIGHT_LEASH * FIGHT_LEASH : distanceSqr >= TELEPORT * TELEPORT;
    }

    /** Whether an idle convert starts walking after its player. */
    static boolean startsWalking(double distanceSqr, boolean fighting) {
        return !fighting && distanceSqr >= START * START;
    }

    /** Whether a convert already walking after its player goes on. */
    static boolean keepsWalking(double distanceSqr, boolean fighting) {
        return !fighting && distanceSqr > STOP * STOP;
    }

    /** Whether a convert may pick a fight with something this far from its player. */
    static boolean mayFightAt(double targetToPlayerSqr) {
        return targetToPlayerSqr <= FIGHT_LEASH * FIGHT_LEASH;
    }
}
