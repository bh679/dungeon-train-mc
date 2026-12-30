package games.brennan.dungeontrain.liveroom.wire;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EventBoxesTest {

    private static List<Integer> numbers(List<LiveRoomWire.RawEvent> events) {
        return events.stream().map(LiveRoomWire.RawEvent::number).toList();
    }

    @Test
    @DisplayName("events are numbered from 1 and ride until acked")
    void rideUntilAcked() {
        EventOutbox out = new EventOutbox();
        for (int i = 0; i < 3; i++) assertTrue(out.add(7, new byte[] {(byte) i}));
        assertEquals(List.of(1, 2, 3), numbers(out.riding(600)));
        assertEquals(List.of(1, 2, 3), numbers(out.riding(600)), "still riding: nothing acked");
        out.acked(2);
        assertEquals(List.of(3), numbers(out.riding(600)));
        out.acked(1);
        assertEquals(List.of(3), numbers(out.riding(600)), "an old ack changes nothing");
        out.acked(3);
        assertEquals(0, out.waiting());
    }

    @Test
    @DisplayName("an ack of 0 before anything was received acks nothing")
    void ackZero() {
        EventOutbox out = new EventOutbox();
        out.add(1, new byte[0]);
        out.acked(0);
        assertEquals(1, out.waiting());
    }

    @Test
    @DisplayName("only the oldest events that fit the budget ride, in order")
    void budget() {
        EventOutbox out = new EventOutbox();
        out.add(7, new byte[100]);
        out.add(7, new byte[100]);
        out.add(7, new byte[1]);
        assertEquals(List.of(1), numbers(out.riding(104)));
        assertEquals(List.of(1), numbers(out.riding(207)), "a later small event never jumps a big one");
        assertEquals(List.of(1, 2), numbers(out.riding(208)));
        assertEquals(List.of(), numbers(out.riding(103)));
    }

    @Test
    @DisplayName("a full outbox refuses more")
    void full() {
        EventOutbox out = new EventOutbox();
        for (int i = 0; i < EventOutbox.MAX_WAITING; i++) assertTrue(out.add(1, new byte[0]));
        assertFalse(out.add(1, new byte[0]));
        out.acked(1);
        assertTrue(out.add(1, new byte[0]));
    }

    @Test
    @DisplayName("numbers wrap past 65535 and both ends keep their place")
    void wrap() {
        EventOutbox out = new EventOutbox();
        EventInbox in = new EventInbox();
        int delivered = 0;
        for (int i = 0; i < 70_000; i++) {
            assertTrue(out.add(1, new byte[0]));
            List<LiveRoomWire.RawEvent> fresh = in.take(out.riding(600));
            delivered += fresh.size();
            out.acked(in.ack());
            assertEquals(0, out.waiting(), "at event " + i);
        }
        assertEquals(70_000, delivered);
        assertEquals(70_000 & 0xffff, in.ack());
    }

    @Test
    @DisplayName("the inbox takes each event once, in order, whatever is repeated")
    void inboxOnceInOrder() {
        EventInbox in = new EventInbox();
        LiveRoomWire.RawEvent one = new LiveRoomWire.RawEvent(1, 7, new byte[0]);
        LiveRoomWire.RawEvent two = new LiveRoomWire.RawEvent(2, 7, new byte[0]);
        LiveRoomWire.RawEvent three = new LiveRoomWire.RawEvent(3, 7, new byte[0]);
        assertEquals(List.of(one), in.take(List.of(one)));
        assertEquals(List.of(), in.take(List.of(one)), "a repeat");
        assertEquals(List.of(), in.take(List.of(three)), "a gap: wait for 2");
        assertEquals(1, in.ack());
        assertEquals(List.of(two, three), in.take(List.of(one, two, three)));
        assertEquals(3, in.ack());
    }

    @Test
    @DisplayName("older-or-same holds across the wrap")
    void atOrBefore() {
        assertTrue(EventOutbox.atOrBefore(5, 5));
        assertTrue(EventOutbox.atOrBefore(5, 6));
        assertFalse(EventOutbox.atOrBefore(6, 5));
        assertTrue(EventOutbox.atOrBefore(65535, 2));
        assertFalse(EventOutbox.atOrBefore(2, 65535));
    }
}
