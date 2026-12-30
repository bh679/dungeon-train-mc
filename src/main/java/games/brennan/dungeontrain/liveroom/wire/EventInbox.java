package games.brennan.dungeontrain.liveroom.wire;

import java.util.ArrayList;
import java.util.List;

/**
 * The other side's events, each taken once and in order. A packet repeats events until they are
 * acked, so most of what arrives has been seen: only the one numbered straight after the last taken
 * is new. Not thread-safe: one thread owns it.
 */
public final class EventInbox {

    private int last = 0;

    /** The events in {@code arrived} not taken before, in order. */
    public List<LiveRoomWire.RawEvent> take(List<LiveRoomWire.RawEvent> arrived) {
        List<LiveRoomWire.RawEvent> fresh = new ArrayList<>();
        for (LiveRoomWire.RawEvent event : arrived) {
            if (event.number() != ((last + 1) & 0xffff)) continue;
            fresh.add(event);
            last = event.number();
        }
        return fresh;
    }

    /** The number to ack: the last event taken in order, 0 before any. */
    public int ack() {
        return last;
    }
}
