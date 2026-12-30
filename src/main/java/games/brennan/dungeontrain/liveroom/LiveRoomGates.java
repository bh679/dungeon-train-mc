package games.brennan.dungeontrain.liveroom;

import java.util.List;

/**
 * May this world look for another world to share a room with? Asked before every lookup; a no means
 * no packet is ever sent and the room is a normal one.
 */
public final class LiveRoomGates {

    public enum Verdict {
        ALLOWED("allowed"),
        /** Server Test, perks test: worlds that play apart never call the relay. */
        OFF_RECORD_WORLD("this world plays apart from live play"),
        /** No relay address on this build or machine. Every release build today. */
        NO_RELAY("no live room relay is set"),
        NO_RIDERS("nobody is with the train"),
        /** A rider in Kid mode, or one whose mode is not known yet. */
        KID_MODE("a rider is in Kid mode"),
        /** A rider who has not granted internet access, or whose answer is not known yet. */
        NO_CONSENT("a rider has not allowed internet access");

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
     * @param kid     in Kid mode, or mode unknown
     * @param consent has granted internet access
     */
    public record Rider(boolean kid, boolean consent) {}

    private LiveRoomGates() {}

    /** The first gate that says no, or {@link Verdict#ALLOWED}. One rider is enough to close a gate. */
    public static Verdict check(boolean offRecordWorld, boolean relaySet, List<Rider> riders) {
        if (offRecordWorld) return Verdict.OFF_RECORD_WORLD;
        if (!relaySet) return Verdict.NO_RELAY;
        if (riders.isEmpty()) return Verdict.NO_RIDERS;
        if (riders.stream().anyMatch(Rider::kid)) return Verdict.KID_MODE;
        if (!riders.stream().allMatch(Rider::consent)) return Verdict.NO_CONSENT;
        return Verdict.ALLOWED;
    }
}
