package games.brennan.dungeontrain.portal;

import java.util.Locale;

/**
 * Whether every sign in an endless room is a gravestone naming a recently dead player.
 *
 * <p>Only an {@link PortalRoomMode#ENDLESS_REPETITION} room can, whatever this says — see
 * {@link PortalRoomSettings#marksGraves}. {@link PortalRoomGravestones} writes the signs.</p>
 *
 * <p>Stored as the eighteenth segment of the room's {@code mode} tag — see {@link PortalRoomSettings},
 * which owns the encoding. Off is never written, so every tag from before the setting existed reads
 * back as a room whose signs say what their author wrote.</p>
 */
public enum PortalRoomGraves {

    /** Signs keep the text they were built with. The default. */
    OFF("off", "Off"),

    /** Every standing and wall sign names one recent death. */
    ON("on", "On");

    /** What a room with no graves segment — or an unreadable one — behaves as. */
    public static final PortalRoomGraves DEFAULT = OFF;

    private final String id;
    private final String displayName;

    PortalRoomGraves(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** The on-disk / command-line token. */
    public String id() {
        return id;
    }

    /** Human-readable label for the editor row. */
    public String displayName() {
        return displayName;
    }

    /** The setting named by {@code segment}, or {@link #DEFAULT} when it is null, blank or unrecognised. */
    public static PortalRoomGraves parse(String segment) {
        if (segment == null) return DEFAULT;
        String key = segment.trim().toLowerCase(Locale.ROOT);
        for (PortalRoomGraves graves : values()) {
            if (graves.id.equals(key)) return graves;
        }
        return DEFAULT;
    }

    /** The setting after this one, wrapping — what the editor's cycling button steps through. */
    public PortalRoomGraves next() {
        PortalRoomGraves[] all = values();
        return all[(ordinal() + 1) % all.length];
    }
}
