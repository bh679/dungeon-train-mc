package games.brennan.dungeontrain.loot;

/**
 * How a number 1 vault find ended, as the relay names it ({@code POST /vault-finds/fate}) and as the
 * Archive Bot's items board shows it ("Burned by Ada"). Pure.
 */
public enum VaultFindFate {
    USED("used"), BURNED("burned"), LOST("lost"), DESTROYED("destroyed");

    /** The {@link #code} of an item that still exists. */
    public static final int NONE = 0;

    private final String wire;

    VaultFindFate(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** This fate as a number on a board row; {@link #NONE} is none. */
    public int code() {
        return ordinal() + 1;
    }

    /** The code of the relay's {@code wire} name: {@link #NONE} for "", and "destroyed" for one newer than this build. */
    public static int codeOf(String wire) {
        if (wire == null || wire.isEmpty()) return NONE;
        for (VaultFindFate f : values()) if (f.wire.equals(wire)) return f.code();
        return DESTROYED.code();
    }

    /** The wire name behind {@link #code}, or "" for none. */
    public static String wireOf(int code) {
        return code >= 1 && code <= values().length ? values()[code - 1].wire : "";
    }
}
