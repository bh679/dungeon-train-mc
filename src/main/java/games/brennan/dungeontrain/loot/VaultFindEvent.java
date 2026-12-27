package games.brennan.dungeontrain.loot;

/**
 * What can happen to a number 1 vault find, as the relay names it ({@code POST /vault-finds/event},
 * {@code GET /vault-finds/history}) and as the Archive Bot words a line of its history. Pure.
 */
public enum VaultFindEvent {
    /** Pulled from a vault. Only the relay writes this one: it numbered the find. */
    FOUND("found"),
    /** With a player, no telling how they got it. */
    HELD("held"),
    SALE("sale"), BOUGHT("bought"),
    DRIFT("drift"), DRIFT_GIFT("driftgift"),
    ECHO("echo"), KILLED("killed"),
    GIFT("gift"), PICKED("picked"),
    ROOM("room"),
    USED("used"), BURNED("burned"), LOST("lost"), DESTROYED("destroyed");

    private final String wire;

    VaultFindEvent(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** Whether the item is gone after this. */
    public boolean ends() {
        return this == USED || this == BURNED || this == LOST || this == DESTROYED;
    }

    /** The event behind the relay's {@code wire} name; {@link #HELD} for one newer than this build. */
    public static VaultFindEvent of(String wire) {
        for (VaultFindEvent e : values()) if (e.wire.equals(wire)) return e;
        return HELD;
    }
}
