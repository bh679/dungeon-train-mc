package games.brennan.dungeontrain.portal;

import java.util.Locale;

/**
 * Whether a dimensional room may be offered to a player from another world: its Multiplayer flag.
 *
 * <p>The first player inside a room is its host, and their world runs it. A room offered to another
 * world is downloaded by that world and stamped turned half a circle ({@link PortalLiveTurn}), so any
 * room can be one, whatever it is built of. This says only whether its author allows it.</p>
 *
 * <p>Three stored values, two answers. {@link #AUTO} is "whatever this room's walls default to":
 * on, except for a room that repeats ({@link PortalRoomMode#tiles}), which is off.
 * {@link #ON} and {@link #OFF} are an author's own choice and hold whatever the walls become.
 * Read {@link PortalRoomSettings#isLive} for the answer rather than this value.</p>
 *
 * <p>Stored as the nineteenth segment of the room's {@code mode} tag. See {@link PortalRoomSettings},
 * which owns the encoding. Auto is never written, so every tag from before the flag existed reads
 * back as its walls' default.</p>
 *
 * <p>No Minecraft types, so it unit-tests without a NeoForge bootstrap.</p>
 */
public enum PortalRoomLive {

    /** Follow the walls: on, off for a room that repeats. The default, and never written. */
    AUTO("auto", "Auto"),

    /** Never offered, whatever the walls. */
    OFF("off", "Off"),

    /** Offered, whatever the walls. */
    ON("on", "On");

    /** What a room with no segment, or an unreadable one, is stored as. */
    public static final PortalRoomLive DEFAULT = AUTO;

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

    /** The explicit value for an answer: {@link #ON} or {@link #OFF}. */
    public static PortalRoomLive of(boolean on) {
        return on ? ON : OFF;
    }

    /** The value named by {@code segment}, or {@link #DEFAULT} when it is null, blank or unrecognised. */
    public static PortalRoomLive parse(String segment) {
        if (segment == null) return DEFAULT;
        String key = segment.trim().toLowerCase(Locale.ROOT);
        for (PortalRoomLive live : values()) {
            if (live.id.equals(key)) return live;
        }
        return DEFAULT;
    }
}
