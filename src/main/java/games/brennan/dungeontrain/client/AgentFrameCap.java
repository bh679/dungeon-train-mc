package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;

/**
 * A low frame rate for dev clients nobody is looking at: the ones an agent session opened.
 *
 * <p>Several of those are open at once on one machine, and each spent a fifth to a third of a core
 * drawing frames for no one. {@code build.gradle} passes {@code -Ddungeontrain.agentFps=<n>} to a
 * client launched from an agent shell ({@code -PagentFps=<n>} sets it, {@code -PagentFps=false}
 * turns it off, and launches that measure performance or take pictures never get it). While nobody
 * is using that client it draws at most {@code n} frames a second; a key, a click or a mouse move
 * puts it back at its normal rate at once, for {@link #WATCHED_NS} after the last one
 * ({@link AgentFrameCapInput}).</p>
 *
 * <p>It stands aside for anything that needs the frames: VR, the cinematic camera, and filming,
 * which keeps the frame rate the film is encoded at ({@code filmFps}).</p>
 *
 * <p>Dev builds only ({@link DungeonTrain#isDevBuild()}), like {@link BotLaunch}: a release jar
 * ignores the property. Nothing is saved: {@code MinecraftFramerateThrottleMixin} only changes what
 * {@code Minecraft#getFramerateLimit()} answers, so {@code options.txt} keeps the player's value.
 * Pure decision core, no Minecraft types.</p>
 */
public final class AgentFrameCap {

    static final String PROPERTY = "dungeontrain.agentFps";

    /**
     * The lowest cap taken. The client catches up at most 10 game ticks per frame, so 2 frames a
     * second is where ticks would start to be lost.
     */
    static final int MIN_FPS = 2;

    /** A cap at or above vanilla's "Unlimited" step would do nothing. */
    static final int MAX_FPS = 259;

    /** How long after the last input the game still counts as being used. */
    static final long WATCHED_NS = 60_000_000_000L;

    private static final int CAP = DungeonTrain.isDevBuild() ? parse(System.getProperty(PROPERTY)) : 0;

    private AgentFrameCap() {}

    /** The cap this launch asked for, in frames a second; 0 when it asked for none. */
    public static int capFps() {
        return CAP;
    }

    /** Reads a launch value; unset, unreadable or out of range means no cap (0). */
    static int parse(String raw) {
        if (raw == null) return 0;
        try {
            int fps = Integer.parseInt(raw.trim());
            return fps >= MIN_FPS && fps <= MAX_FPS ? fps : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Whether someone is using the game: its window has focus and there was input in the last
     * {@link #WATCHED_NS}. Focus alone is not enough, see {@link AgentFrameCapInput}.
     */
    public static boolean watched(boolean windowActive, long nowNs, long lastInputNs) {
        return windowActive && nowNs - lastInputNs < WATCHED_NS;
    }

    /**
     * The frame rate limit to use.
     *
     * @param capFps       this launch's cap, 0 for none
     * @param watched      someone is using the game ({@link #watched}), so no cap
     * @param needsFrames  VR or the cinematic camera is running
     * @param filmFps      the frame rate a running recording or stream is encoded at, 0 when none
     * @param limit        the limit that applies otherwise
     * @return {@code limit}, or a lower one; never a higher one
     */
    public static int decide(int capFps, boolean watched, boolean needsFrames, int filmFps, int limit) {
        if (capFps <= 0 || watched || needsFrames) return limit;
        return Math.min(limit, Math.max(capFps, filmFps));
    }
}
