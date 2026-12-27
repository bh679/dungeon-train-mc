package games.brennan.dungeontrain.archivebot.archive;

/**
 * Where a number 1 vault find is, as the relay says it ({@code state} of {@code GET /vault-finds/firsts})
 * and as a row of the items board carries it (its place). Pure.
 */
public enum ItemPlace {
    PLAYER(""), ECHO("echo"), SALE("sale"), DRIFT("drift"), GONE("gone");

    private final String wire;

    ItemPlace(String wire) {
        this.wire = wire;
    }

    /** This place as a number on a board row; 0 is with a player. */
    public int code() {
        return ordinal();
    }

    /** Whether the row names somebody: the player who has it, or whose echo does. */
    boolean named() {
        return this == PLAYER || this == ECHO;
    }

    /** The place behind the relay's {@code wire} name; {@link #PLAYER} for one newer than this build. */
    static ItemPlace of(String wire) {
        for (ItemPlace p : values()) if (p.wire.equals(wire)) return p;
        return PLAYER;
    }

    /** The place behind {@link #code}; {@link #PLAYER} for one newer than this build. */
    public static ItemPlace of(int code) {
        return code >= 0 && code < values().length ? values()[code] : PLAYER;
    }
}
