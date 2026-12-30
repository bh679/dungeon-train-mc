package games.brennan.dungeontrain.portal;

import java.util.Locale;

/**
 * Whether a dimensional room is one where a player can meet a live player from another world.
 *
 * <p>Both worlds stamp the same room and each draws the other's player as a stand-in, seen turned
 * half a circle ({@link PortalLiveTurn}). So a live room has to be the same room in both, and the
 * same room after that turn: {@link PortalLiveRoomCheck} says what that takes, and a room that fails
 * it behaves as an ordinary room. Only a {@link PortalRoomMode#BEDROCK} room can be live, whatever
 * this says. Read {@link PortalRoomSettings#isLive} rather than this value.</p>
 *
 * <p>Stored as the nineteenth segment of the room's {@code mode} tag. See {@link PortalRoomSettings},
 * which owns the encoding. Off is never written, so every tag from before the setting existed reads
 * back as an ordinary room.</p>
 *
 * <p>No Minecraft types, so it unit-tests without a NeoForge bootstrap.</p>
 */
public enum PortalRoomLive {

    /** An ordinary room. The default. */
    OFF("off", "Off"),

    /** A room two worlds can share. */
    ON("on", "On");

    /** What a room with no live segment, or an unreadable one, behaves as. */
    public static final PortalRoomLive DEFAULT = OFF;

    private final String id;
    private final String displayName;

    PortalRoomLive(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** The on-disk token. */
    public String id() {
        return id;
    }

    /** Human-readable label. */
    public String displayName() {
        return displayName;
    }

    /** The setting named by {@code segment}, or {@link #DEFAULT} when it is null, blank or unrecognised. */
    public static PortalRoomLive parse(String segment) {
        if (segment == null) return DEFAULT;
        String key = segment.trim().toLowerCase(Locale.ROOT);
        for (PortalRoomLive live : values()) {
            if (live.id.equals(key)) return live;
        }
        return DEFAULT;
    }

    /** The setting after this one, wrapping. */
    public PortalRoomLive next() {
        PortalRoomLive[] all = values();
        return all[(ordinal() + 1) % all.length];
    }
}
