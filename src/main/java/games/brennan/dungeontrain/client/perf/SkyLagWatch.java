package games.brennan.dungeontrain.client.perf;

import java.util.Arrays;

/**
 * Does opening the perk sky slow the game? Compares the middle frame time of the sky's first
 * {@link #AFTER_NS} with that of the {@link #BEFORE_NS} just before it opened. The middle, not the
 * average, so one long stutter as it opens does not count. Pure, with no Minecraft types, so the rule
 * is unit-tested. Render thread only.
 */
final class SkyLagWatch {

    /** How much of the time just before the sky opened is compared. */
    static final long BEFORE_NS = 5_000_000_000L;
    /** How long the sky must have been open before it is judged. */
    static final long AFTER_NS = 3_000_000_000L;
    /** Less than this before the sky opened is too little to compare with. */
    static final long MIN_BEFORE_NS = 1_000_000_000L;
    /** A middle frame longer than this is lag: under 30 frames a second. */
    static final long LAG_NS = 1_000_000_000L / 30;
    /** The sky is to blame when frames take this many times as long as before it. */
    static final double SLOWER = 1.2;
    /** Frames held at most for each side; past it the oldest go, or the latest are left out. */
    private static final int CAPACITY = 4096;

    /** The latest frames with the sky closed, a ring. */
    private final long[] before = new long[CAPACITY];
    private int beforeHead;
    private int beforeCount;
    private long beforeNs;
    /** The frames since the sky opened. */
    private final long[] after = new long[CAPACITY];
    private int afterCount;
    private long afterNs;
    /** This opening has been judged: nothing more until the sky closes. */
    private boolean judged;

    /**
     * One frame took {@code ns}, drawn with the sky {@code open} or not. True once per opening at most:
     * when the sky has just been found to slow the game.
     */
    boolean frame(long ns, boolean open) {
        if (ns <= 0) return false;
        if (!open) {
            afterCount = 0;
            afterNs = 0;
            judged = false;
            recordBefore(ns);
            return false;
        }
        if (judged) return false;
        if (afterCount < CAPACITY) after[afterCount++] = ns;
        afterNs += ns;
        if (afterNs < AFTER_NS) return false;
        judged = true;
        return beforeNs >= MIN_BEFORE_NS
            && slowed(middle(beforeFrames()), middle(Arrays.copyOf(after, afterCount)));
    }

    /** The player left the world: nothing seen so far counts for the next one. */
    void reset() {
        beforeHead = 0;
        beforeCount = 0;
        beforeNs = 0;
        afterCount = 0;
        afterNs = 0;
        judged = false;
    }

    /** Is a middle frame of {@code afterNs} lag, and the sky's doing, after one of {@code beforeNs}? */
    static boolean slowed(long beforeNs, long afterNs) {
        return afterNs > LAG_NS && afterNs >= beforeNs * SLOWER;
    }

    private void recordBefore(long ns) {
        if (beforeCount == CAPACITY) dropOldest();
        before[(beforeHead + beforeCount) % CAPACITY] = ns;
        beforeCount++;
        beforeNs += ns;
        while (beforeCount > 1 && beforeNs - before[beforeHead] >= BEFORE_NS) dropOldest();
    }

    private void dropOldest() {
        beforeNs -= before[beforeHead];
        beforeHead = (beforeHead + 1) % CAPACITY;
        beforeCount--;
    }

    /** The ring's frames, in any order. */
    private long[] beforeFrames() {
        long[] out = new long[beforeCount];
        for (int i = 0; i < beforeCount; i++) out[i] = before[(beforeHead + i) % CAPACITY];
        return out;
    }

    private static long middle(long[] frames) {
        Arrays.sort(frames);
        return frames[frames.length / 2];
    }
}
