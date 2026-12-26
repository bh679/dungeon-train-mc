package games.brennan.dungeontrain.mail;

/**
 * The mailbox's pure rules, kept apart from the world so they can be tested: what counts as three quick
 * presses, what counts as standing in front of its face, and what counts as being in its carriage.
 */
public final class MailboxRules {

    /** Ticks between letters in a burst, a dispenser's own 4-tick beat. */
    public static final int BURST_TICKS = 4;

    /**
     * Three presses in quick succession empty the mailbox: all three inside this many milliseconds, first
     * to third. Slower presses are single presses, however many there are. Real time, not game ticks: a
     * lagging or paused server lets few ticks pass between slow presses. Holding right-click repeats every
     * 4 ticks (about 400 ms for three), so a held button counts as three quick presses.
     */
    public static final long TRIPLE_WINDOW_MS = 500;

    /** How long the button stays pressed in. */
    public static final int RELEASE_TICKS = 4;

    /** A redstone pulse only presses it while the owner is this close (world blocks). */
    public static final double REDSTONE_OWNER_RANGE = 8.0;

    /** How far out from the face, in blocks from the block's centre, "in front" reaches. */
    static final double FRONT_MIN = 0.5;
    static final double FRONT_MAX = 2.5;

    /** How far to either side of the face's centre line "in front" reaches. */
    static final double FRONT_HALF_WIDTH = 1.0;

    private MailboxRules() {}

    /**
     * Is a press at {@code now} the third of three in quick succession: {@code older}, {@code previous} and
     * {@code now} all inside {@link #TRIPLE_WINDOW_MS}? {@code Long.MIN_VALUE}: no such press.
     */
    public static boolean isTriplePress(long older, long previous, long now) {
        if (older == Long.MIN_VALUE || previous == Long.MIN_VALUE) return false;
        return older <= previous && previous <= now && now - older <= TRIPLE_WINDOW_MS;
    }

    /**
     * Is a player whose feet are at ({@code dx}, {@code dy}, {@code dz}) from the mailbox standing in front
     * of it? {@code dx}/{@code dz} are measured from the block's centre, {@code dy} from its bottom, all in
     * the carriage's own frame; ({@code fx}, {@code fz}) is the face's unit step.
     */
    public static boolean inFront(double dx, double dy, double dz, int fx, int fz) {
        double along = dx * fx + dz * fz;
        double side = Math.abs(dx * fz - dz * fx);
        return along >= FRONT_MIN && along <= FRONT_MAX && side <= FRONT_HALF_WIDTH && dy >= -1.0 && dy <= 1.5;
    }

    /**
     * Is a player whose feet are at ({@code x}, {@code y}, {@code z}) in the same single carriage as a mailbox
     * at {@code mailboxX}? All measured in the group's own frame from its first carriage's back-wall,
     * floor-row, near-side corner; the group is {@code carriages} carriages of these dimensions end to end
     * along x. The flatbeds past either end, the roof and anywhere beside the train are in no carriage.
     */
    public static boolean sameCarriage(double x, double y, double z, int mailboxX,
                                       int length, int width, int height, int carriages) {
        if (y < 0 || y >= height || z < 0 || z >= width) return false;
        int slot = (int) Math.floor(x / length);
        return slot >= 0 && slot < carriages && slot == Math.floorDiv(mailboxX, length);
    }
}
