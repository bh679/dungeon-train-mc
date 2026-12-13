package games.brennan.dungeontrain.client.render.archivebot;

/**
 * Which frame of which face the ArchiveBot's screen shows, from its synced state and how long it has
 * been in it. Pure logic (no Minecraft types) so it is unit tested.
 *
 * <p>The face atlas ({@code textures/entity/archive_bot/archive_bot_face.png}) holds one row of 7×4 frames
 * per {@link Face}, in this enum's order; {@code scripts/archivebot/faces.json} is the source of both the
 * atlas and the timings below, and {@code ArchiveBotFacesTest} keeps them equal.</p>
 */
public final class ArchiveBotFaces {

    /** Width and height of one frame, in atlas texels. */
    public static final int FRAME_W = 7;
    public static final int FRAME_H = 4;
    /** Atlas size in texels. */
    public static final int ATLAS_W = 128;
    public static final int ATLAS_H = 32;

    /** Continuous idle time before the robot dozes off. */
    public static final long SLEEP_AFTER_MS = 60_000L;
    /** Roughly one idle loop in this many is the Idle 2 glance instead of Idle 1. */
    public static final int IDLE2_ONE_IN = 4;
    /** How many idle loops the per-robot schedule holds before it repeats. */
    static final int IDLE_SCHEDULE_LOOPS = 16;

    /** Synced robot states, by their agreed byte value. */
    public static final int STATE_IDLE = 0;
    public static final int STATE_WALKING = 1;
    public static final int STATE_SCANNING = 2;
    public static final int STATE_RECEIVING = 3;
    public static final int STATE_INTERACT = 4;
    public static final int STATE_ERROR = 5;
    public static final int STATE_THINKING = 6;

    /** One atlas row each, in faces.json order. {@code loopFrom}: frames before it play once. */
    public enum Face {
        IDLE1(0, 2000, 150, 1400),
        IDLE2(0, 250, 700, 250, 700, 250),
        SCAN(0, 110, 110, 110, 110, 110, 110),
        HAPPY(0, 280, 280, 280, 280, 700),
        MENU(7, 90, 90, 90, 90, 90, 90, 90, 450, 450, 450, 450),
        THINK(0, 320, 320, 320, 480),
        ERROR(0, 500, 70, 90, 500),
        SLEEP(0, 700, 600, 600, 600);

        private final int loopFrom;
        private final int[] frameMs;

        Face(int loopFrom, int... frameMs) {
            this.loopFrom = loopFrom;
            this.frameMs = frameMs;
        }

        public int frameCount() {
            return frameMs.length;
        }

        public int frameMs(int frame) {
            return frameMs[frame];
        }

        public int loopFrom() {
            return loopFrom;
        }

        /** One pass through every frame. */
        public long totalMs() {
            long total = 0;
            for (int ms : frameMs) {
                total += ms;
            }
            return total;
        }

        private long msFrom(int first) {
            long total = 0;
            for (int i = first; i < frameMs.length; i++) {
                total += frameMs[i];
            }
            return total;
        }

        /** The frame shown {@code ms} after this face started: plays the intro once, then loops. */
        public int frameAt(long ms) {
            long t = Math.max(0L, ms);
            long intro = totalMs() - msFrom(loopFrom);
            if (t >= intro) {
                t = intro + (t - intro) % msFrom(loopFrom);
            }
            for (int i = 0; i < frameMs.length; i++) {
                if (t < frameMs[i]) {
                    return i;
                }
                t -= frameMs[i];
            }
            return frameMs.length - 1;
        }
    }

    /** A face and the frame of it to draw. */
    public record Frame(Face face, int frame) {
        /** Left atlas texel of this frame. */
        public int u() {
            return frame * FRAME_W;
        }

        /** Top atlas texel of this frame. */
        public int v() {
            return face.ordinal() * FRAME_H;
        }
    }

    private ArchiveBotFaces() {}

    /**
     * The frame for a robot in {@code state} for {@code msInState} milliseconds.
     *
     * @param seed per-robot value (its entity id) choosing which idle loops are the Idle 2 glance
     */
    public static Frame frameFor(int state, long msInState, int seed) {
        return switch (state) {
            case STATE_SCANNING -> play(Face.SCAN, msInState);
            case STATE_RECEIVING -> heart();
            case STATE_INTERACT -> play(Face.MENU, msInState);
            case STATE_ERROR -> play(Face.ERROR, msInState);
            case STATE_THINKING -> play(Face.THINK, msInState);
            case STATE_IDLE -> msInState >= SLEEP_AFTER_MS
                    ? play(Face.SLEEP, msInState - SLEEP_AFTER_MS)
                    : idle(msInState, seed);
            default -> idle(msInState, seed);
        };
    }

    /** The HAPPY row's last frame: the heart a robot shows the whole time it takes a gift. */
    public static final int HEART_FRAME = 4;

    /** The heart, held while the robot takes what it was given. */
    static Frame heart() {
        return new Frame(Face.HAPPY, HEART_FRAME);
    }

    /** The frame for a "thinking" pause (after a scan, or while the archive waits on the relay). */
    public static Frame thinking(long ms) {
        return play(Face.THINK, ms);
    }

    private static Frame play(Face face, long ms) {
        return new Frame(face, face.frameAt(ms));
    }

    /** Whether idle loop {@code loop} of the robot with {@code seed} is the Idle 2 glance. */
    static boolean isIdle2Loop(int seed, int loop) {
        // Loop 0 is always Idle 1, so a robot never glances the moment it stops.
        if (loop % IDLE_SCHEDULE_LOOPS == 0) {
            return false;
        }
        int h = seed * 0x9E3779B1 + (loop % IDLE_SCHEDULE_LOOPS) * 0x85EBCA6B;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return Math.floorMod(h, IDLE2_ONE_IN) == 0;
    }

    private static Frame idle(long ms, int seed) {
        long schedule = 0;
        for (int i = 0; i < IDLE_SCHEDULE_LOOPS; i++) {
            schedule += (isIdle2Loop(seed, i) ? Face.IDLE2 : Face.IDLE1).totalMs();
        }
        long t = Math.max(0L, ms) % schedule;
        for (int i = 0; i < IDLE_SCHEDULE_LOOPS; i++) {
            Face face = isIdle2Loop(seed, i) ? Face.IDLE2 : Face.IDLE1;
            if (t < face.totalMs()) {
                return play(face, t);
            }
            t -= face.totalMs();
        }
        return play(Face.IDLE1, 0);
    }
}
