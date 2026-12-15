package games.brennan.dungeontrain.perks.effects.warlock.minion;

/** When a minion teleports to its owner. The idle distance is the vanilla wolf's. */
final class MinionFollowMath {

    /** An idle minion this far away teleports. */
    static final double TELEPORT = 12.0;
    /** A fighting minion holds its fight up to this far from its owner, then drops it and teleports. */
    static final double FIGHT_LEASH = 24.0;
    /** This far under its owner's feet, a minion off the train is below the deck, not stepping on it. */
    static final double BELOW_DECK = 1.0;

    private MinionFollowMath() {}

    /** Too far from its owner: idle from {@link #TELEPORT}, fighting past {@link #FIGHT_LEASH}. */
    static boolean teleports(double distanceSqr, boolean fighting) {
        return fighting ? distanceSqr > FIGHT_LEASH * FIGHT_LEASH : distanceSqr >= TELEPORT * TELEPORT;
    }

    /**
     * An idle minion that fell off the train its owner rides: below the deck and no longer carried. In
     * the gap between two carriages the next one pushes it along, so it would never get out of range.
     */
    static boolean fellOffTrain(double minionY, double ownerY, boolean ownerCarried, boolean minionCarried,
                                boolean fighting) {
        return !fighting && ownerCarried && !minionCarried && minionY < ownerY - BELOW_DECK;
    }

    /** Whether a minion may pick a fight with something this far from its owner. */
    static boolean mayFightAt(double targetToOwnerSqr) {
        return targetToOwnerSqr <= FIGHT_LEASH * FIGHT_LEASH;
    }
}
