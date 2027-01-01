package games.brennan.dungeontrain.cheat;

/**
 * On a Live server, is this offence a kick or a ban? Pure, so the whole rule is unit-tested.
 *
 * <p>{@code kicksBeforeBan} is the owner's setting: a player is kicked that many times, and the one
 * after is a ban. {@code 0} bans at once; {@link #NEVER_BAN} only ever kicks.</p>
 */
public final class LiveKickRule {

    public static final int NEVER_BAN = -1;

    /** What the player is told about the count. */
    public enum CountLine {
        /** Bans are off: only how many so far. */
        NO_BANS,
        /** More kicks to go before a ban. */
        KICKS_LEFT,
        /** The next offence is a ban. */
        NEXT_IS_BAN
    }

    private LiveKickRule() {}

    /** Is the next counted offence a ban, for someone already kicked {@code kicks} times? */
    public static boolean nextIsBan(int kicks, int kicksBeforeBan) {
        return kicksBeforeBan >= 0 && kicks >= kicksBeforeBan;
    }

    public static CountLine line(int kicks, int kicksBeforeBan) {
        if (kicksBeforeBan < 0) return CountLine.NO_BANS;
        return nextIsBan(kicks, kicksBeforeBan) ? CountLine.NEXT_IS_BAN : CountLine.KICKS_LEFT;
    }
}
