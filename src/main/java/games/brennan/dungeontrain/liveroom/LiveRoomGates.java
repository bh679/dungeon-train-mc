package games.brennan.dungeontrain.liveroom;

import java.util.List;

/**
 * May this world look for another world to share a room with? The one place that question is
 * answered. It is asked before a lookup, on every server tick while a lookup or a match is open
 * ({@link LiveRoomGatedLookup}), and whenever a room ticket is fetched, renewed or about to be used. A
 * no means no packet is sent and the room is a normal one.
 *
 * <p>Only Ranked worlds look: one rider in Free Play closes the gate, exactly as one in Kid mode does.</p>
 */
public final class LiveRoomGates {

    public enum Verdict {
        ALLOWED("allowed"),
        /** Server Test, perks test: worlds that play apart never call the relay. */
        OFF_RECORD_WORLD("this world plays apart from live play"),
        /** No relay address on this build or machine. Every release build today. */
        NO_RELAY("no live room relay is set"),
        NO_RIDERS("nobody is with the train"),
        /** A rider in Free Play: shared rooms are for Ranked worlds only. */
        FREE_PLAY("a rider is in Free Play"),
        /** A rider in Kid mode, or one whose mode is not known yet. */
        KID_MODE("a rider is in Kid mode"),
        /** A rider who has not granted internet access, or whose answer is not known yet. */
        NO_CONSENT("a rider has not allowed internet access"),
        /** The question itself failed. Not knowing is a no. */
        UNKNOWN("the world's rules could not be read");

        private final String why;

        Verdict(String why) {
            this.why = why;
        }

        public boolean allowed() {
            return this == ALLOWED;
        }

        /** A few plain words, for logs. */
        public String why() {
            return why;
        }
    }

    /**
     * One player with the train.
     *
     * @param kid      in Kid mode, or mode unknown
     * @param consent  has granted internet access
     * @param freePlay in Free Play
     */
    public record Rider(boolean kid, boolean consent, boolean freePlay) {}

    private LiveRoomGates() {}

    /** The first gate that says no, or {@link Verdict#ALLOWED}. One rider is enough to close a gate. */
    public static Verdict check(boolean offRecordWorld, boolean relaySet, List<Rider> riders) {
        if (offRecordWorld) return Verdict.OFF_RECORD_WORLD;
        if (!relaySet) return Verdict.NO_RELAY;
        if (riders.isEmpty()) return Verdict.NO_RIDERS;
        if (riders.stream().anyMatch(Rider::freePlay)) return Verdict.FREE_PLAY;
        if (riders.stream().anyMatch(Rider::kid)) return Verdict.KID_MODE;
        if (!riders.stream().allMatch(Rider::consent)) return Verdict.NO_CONSENT;
        return Verdict.ALLOWED;
    }
}
