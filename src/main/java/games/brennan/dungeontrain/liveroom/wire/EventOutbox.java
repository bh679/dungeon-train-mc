package games.brennan.dungeontrain.liveroom.wire;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * One side's events that the other side has not yet said it has. Each gets the next number; every
 * state packet carries the oldest ones that fit, again and again, until an ack covers them.
 *
 * <p>Numbers are 16 bits and wrap. The first event of a session is number 1, so an ack of 0 means
 * "none yet". Not thread-safe: one thread owns it.</p>
 */
public final class EventOutbox {

    /** More than this waiting means the other side has stopped listening: new events are refused. */
    public static final int MAX_WAITING = 256;

    /** Bytes each event adds to a packet on top of its body: number, kind, length. */
    public static final int EVENT_HEADER_BYTES = 4;

    private final ArrayDeque<LiveRoomWire.RawEvent> waiting = new ArrayDeque<>();
    private int next = 1;

    /** Queue an event. False when {@link #MAX_WAITING} are already waiting. */
    public boolean add(int kind, byte[] body) {
        if (waiting.size() >= MAX_WAITING) return false;
        waiting.addLast(new LiveRoomWire.RawEvent(next, kind, body));
        next = (next + 1) & 0xffff;
        return true;
    }

    /** The other side has every event up to and including {@code number}. */
    public void acked(int number) {
        while (!waiting.isEmpty() && atOrBefore(waiting.peekFirst().number(), number)) {
            waiting.pollFirst();
        }
    }

    /** The oldest waiting events, in order, that fit in {@code budgetBytes} (at most 255 of them). */
    public List<LiveRoomWire.RawEvent> riding(int budgetBytes) {
        List<LiveRoomWire.RawEvent> out = new ArrayList<>();
        int left = budgetBytes;
        for (LiveRoomWire.RawEvent event : waiting) {
            int cost = EVENT_HEADER_BYTES + event.data().length;
            if (cost > left || out.size() == 255) break;
            out.add(event);
            left -= cost;
        }
        return out;
    }

    public int waiting() {
        return waiting.size();
    }

    /** Is {@code a} the same as or older than {@code b}, counting round the 16-bit wrap? */
    public static boolean atOrBefore(int a, int b) {
        return ((b - a) & 0xffff) < 0x8000;
    }
}
