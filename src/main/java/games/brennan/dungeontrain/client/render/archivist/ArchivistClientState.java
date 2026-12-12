package games.brennan.dungeontrain.client.render.archivist;

import games.brennan.dungeontrain.archivist.ArchivistEntity;
import net.minecraft.Util;
import net.minecraft.world.entity.AnimationState;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * What the client remembers about each Archivist it draws: the state it last saw, when that state
 * began, and the one-shot "take the book" animation. Weakly keyed, so robots that unload are dropped.
 */
public final class ArchivistClientState {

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

    private static final Map<ArchivistEntity, Track> TRACKS = new WeakHashMap<>();

    private ArchivistClientState() {}

    /** The robot's track, refreshed from its synced state. Call once per frame before drawing it. */
    public static Track update(ArchivistEntity robot) {
        Track track = TRACKS.computeIfAbsent(robot, r -> new Track());
        int now = stateId(robot);
        if (now != track.state) {
            track.state = now;
            track.sinceMs = Util.getMillis();
            if (now == ArchivistFaces.STATE_RECEIVING) {
                track.receive.start(robot.tickCount);
            }
        }
        return track;
    }

    /** The track last refreshed by {@link #update}, or a fresh idle one. */
    public static Track get(ArchivistEntity robot) {
        Track track = TRACKS.get(robot);
        return track != null ? track : new Track();
    }

    /** The robot's state as its agreed byte value (see {@link ArchivistFaces}). */
    public static int stateId(ArchivistEntity robot) {
        return switch (robot.state()) {
            case IDLE -> ArchivistFaces.STATE_IDLE;
            case WALKING -> ArchivistFaces.STATE_WALKING;
            case SCANNING -> ArchivistFaces.STATE_SCANNING;
            case RECEIVING -> ArchivistFaces.STATE_RECEIVING;
            case INTERACT -> ArchivistFaces.STATE_INTERACT;
            case ERROR -> ArchivistFaces.STATE_ERROR;
        };
    }
}
