package games.brennan.dungeontrain.client.render.archivebot;

import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.Util;
import net.minecraft.world.entity.AnimationState;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * What the client remembers about each ArchiveBot it draws: the state it last saw, when that state
 * began, and the one-shot "take the book" animation. Weakly keyed, so robots that unload are dropped.
 */
public final class ArchiveBotClientState {

    /** Per-robot memory. */
    public static final class Track {
        private int state = -1;
        private long sinceMs;
        private final AnimationState receive = new AnimationState();

        public int state() {
            return state;
        }

        /** Milliseconds since the current state began. */
        public long msInState() {
            return Util.getMillis() - sinceMs;
        }

        public AnimationState receive() {
            return receive;
        }
    }

    private static final Map<ArchiveBotEntity, Track> TRACKS = new WeakHashMap<>();

    private ArchiveBotClientState() {}

    /** The robot's track, refreshed from its synced state. Call once per frame before drawing it. */
    public static Track update(ArchiveBotEntity robot) {
        Track track = TRACKS.computeIfAbsent(robot, r -> new Track());
        int now = stateId(robot);
        if (now != track.state) {
            track.state = now;
            track.sinceMs = Util.getMillis();
            if (now == ArchiveBotFaces.STATE_RECEIVING) {
                track.receive.start(robot.tickCount);
            }
        }
        return track;
    }

    /** The track last refreshed by {@link #update}, or a fresh idle one. */
    public static Track get(ArchiveBotEntity robot) {
        Track track = TRACKS.get(robot);
        return track != null ? track : new Track();
    }

    /** The robot's state as its agreed byte value (see {@link ArchiveBotFaces}). */
    public static int stateId(ArchiveBotEntity robot) {
        return switch (robot.state()) {
            case IDLE -> ArchiveBotFaces.STATE_IDLE;
            case WALKING -> ArchiveBotFaces.STATE_WALKING;
            case SCANNING -> ArchiveBotFaces.STATE_SCANNING;
            case RECEIVING -> ArchiveBotFaces.STATE_RECEIVING;
            case INTERACT -> ArchiveBotFaces.STATE_INTERACT;
            case ERROR -> ArchiveBotFaces.STATE_ERROR;
            case THINKING -> ArchiveBotFaces.STATE_THINKING;
        };
    }
}
