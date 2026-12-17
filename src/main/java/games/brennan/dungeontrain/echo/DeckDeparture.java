package games.brennan.dungeontrain.echo;

import javax.annotation.Nullable;

/**
 * Whether an echo has really left the train, and whether the player put it there. Immutable state fed
 * one {@link Reading} per journal scan; pure, so {@code DeckDepartureTest} can table-test it.
 *
 * <p>One scan with nothing underfoot is not a departure: a jump, a carriage joint and the hop from a hit
 * all look like that. It takes {@link #OFF_SCANS_TO_DEPART} in a row, the same patience the Reboarder
 * advancement has. Shove or fall is settled at the <em>first</em> of them, so hitting an echo that is
 * already over the side does not turn its fall into a shove.</p>
 *
 * @param aboard   the echo was on the train when last known, and no departure has been called since
 * @param offScans consecutive scans seen off the deck while {@code aboard}
 * @param shoved   the player had struck it just before the first of those scans
 */
record DeckDeparture(boolean aboard, int offScans, boolean shoved) {

    /** What one scan saw. {@code UNKNOWN} = the carriage under it unloaded, so there is no deck to judge by. */
    enum Reading { ON_DECK, OFF_DECK, UNKNOWN }

    /** The next state, plus the beat to log when this scan settles a departure (else {@code null}). */
    record Step(DeckDeparture next, @Nullable EchoEvent beat) {}

    /** "The player has never struck it". Never subtract this from a tick: it overflows and reads as recent. */
    static final long NEVER_STRUCK = Long.MIN_VALUE;
    /** Scans (10 ticks apart) in a row off the deck before it counts as gone. */
    static final int OFF_SCANS_TO_DEPART = 3;
    /** Leaving the deck within this many ticks of a strike is a shove, not a fall. */
    static final long SHOVE_WINDOW_TICKS = 40L;

    static DeckDeparture start(boolean onDeck) {
        return new DeckDeparture(onDeck, 0, false);
    }

    Step scan(Reading reading, long tick, long lastStruckTick) {
        return switch (reading) {
            case ON_DECK -> new Step(start(true), null);
            case UNKNOWN -> new Step(this, null);
            case OFF_DECK -> offDeck(tick, lastStruckTick);
        };
    }

    private Step offDeck(long tick, long lastStruckTick) {
        if (!aboard) return new Step(this, null);
        boolean pushed = offScans == 0 ? struckRecently(tick, lastStruckTick) : shoved;
        DeckDeparture leaving = new DeckDeparture(true, offScans + 1, pushed);
        return leaving.offScans() >= OFF_SCANS_TO_DEPART
                ? new Step(start(false), leaving.beat())
                : new Step(leaving, null);
    }

    /**
     * The beat for an echo that died before its departure was settled, or {@code null}. Only one clear of
     * the train counts: an echo cut down mid-jump on the deck also has an open off-deck streak.
     */
    @Nullable
    EchoEvent beatAtDeath(boolean clearOfTrain) {
        return aboard && offScans > 0 && clearOfTrain ? beat() : null;
    }

    /** How the encounter ends when the echo unloads: still aboard when last seen, or off the train. */
    EndReason unloadedEnding() {
        return aboard && offScans == 0 ? EndReason.WANDERED_OFF : EndReason.LEFT_BEHIND;
    }

    private EchoEvent beat() {
        return shoved ? EchoEvent.PUSHED_OFF_TRAIN : EchoEvent.FELL_OFF_TRAIN;
    }

    private static boolean struckRecently(long tick, long lastStruckTick) {
        return lastStruckTick != NEVER_STRUCK && tick - lastStruckTick <= SHOVE_WINDOW_TICKS;
    }
}
