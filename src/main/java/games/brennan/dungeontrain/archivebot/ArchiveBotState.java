package games.brennan.dungeontrain.archivebot;

/**
 * What an Archive Bot is doing, synced to clients as one byte so the renderer can pick a face and an
 * animation. The byte values are a contract with the renderer: append new states, never renumber.
 */
public enum ArchiveBotState {
    IDLE(0),
    WALKING(1),
    SCANNING(2),
    RECEIVING(3),
    INTERACT(4),
    ERROR(5),
    /** Mulling over what it just scanned; only while it stands still. */
    THINKING(6);

    private static final ArchiveBotState[] BY_ID = values();

    private final byte id;

    ArchiveBotState(int id) {
        this.id = (byte) id;
    }

    /** The synced byte for this state. */
    public byte id() {
        return id;
    }

    /** The state for a synced byte; an unknown byte (a newer server) reads as {@link #IDLE}. */
    public static ArchiveBotState byId(byte id) {
        return id >= 0 && id < BY_ID.length ? BY_ID[id] : IDLE;
    }
}
