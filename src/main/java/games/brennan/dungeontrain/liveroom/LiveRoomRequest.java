package games.brennan.dungeontrain.liveroom;

import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * What a world tells the relay when it starts looking for someone to share a room with.
 *
 * @param room            the room's name, for logs. It plays no part in who is paired: any room can be joined
 * @param protocolVersion {@code DungeonTrainNet.PROTOCOL_VERSION}: only the same packet code is paired
 * @param fit             what a room copy from another world must match to fit this one: {@link #roomKey}
 * @param strength        the number this world is paired on, the only source of the look's {@code carriage}
 * @param players         everyone with the train, in the order their poses will be sent (slot 0 first)
 * @param ticket          the lead player's signed room ticket. Never logged.
 * @param inside          a player is already inside the room as the look opens; {@link LiveRoomLookup#inside}
 *                        changes it afterwards
 * @param allowed         may this world still look? Read on the link's own thread before every look and
 *                        when a match arrives, so it must be safe from any thread
 *                        ({@link LiveRoomGatedLookup#allowed}). Only Ranked worlds look, so a look
 *                        carries no mode of its own.
 */
public record LiveRoomRequest(String room, String protocolVersion, LiveRoomFit fit, LiveRoomStrength strength,
                              List<UUID> players, String ticket, boolean inside, BooleanSupplier allowed) {

    public LiveRoomRequest {
        players = List.copyOf(players);
    }

    public int partySize() {
        return players.size();
    }

    /**
     * The number both sides must share on the build: the low 32 bits of the packet code version, which
     * is a hex hash. Anything else (a test's made-up version) falls back to the text's own hash.
     */
    public int buildKey() {
        String tail = protocolVersion.length() > 8 ? protocolVersion.substring(protocolVersion.length() - 8) : protocolVersion;
        try {
            return (int) Long.parseLong(tail, 16);
        } catch (NumberFormatException notHex) {
            return protocolVersion.hashCode();
        }
    }

    /**
     * The number both sides must share on the room: the size key. Equal in two worlds exactly when a
     * room copy from one fits the other (same carriage size, same block list). The room's name is not in it.
     */
    public int roomKey() {
        return fit.key();
    }

    /** Without the ticket: it must never reach a log. */
    @Override public String toString() {
        return "LiveRoomRequest[room=" + room + ", players=" + players.size() + "]";
    }
}
