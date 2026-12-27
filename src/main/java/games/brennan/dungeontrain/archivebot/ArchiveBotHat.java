package games.brennan.dungeontrain.archivebot;

import net.minecraft.util.RandomSource;

import java.util.Locale;
import java.util.UUID;

/**
 * The hat an Archive Bot wears, if any. Rolled once per bot ({@link #roll}), saved by id and synced as
 * one byte. The bytes and ids are a contract with saves and the renderer: append new hats, never renumber.
 *
 * <p>Full-head hats cover the head and hide the reading lamp; the rest perch beside it. Their shapes
 * live in {@code assets/dungeontrain/archive_bot/hats.json}, keyed by {@link #id()}.</p>
 */
public enum ArchiveBotHat {
    NONE(0, false),
    PARTY(1, false),
    COWBOY(2, true),
    WIZARD(3, false),
    CHEF(4, true),
    TOP_HAT(5, false),
    PROPELLER(6, false),
    BEANIE(7, true),
    CROWN(8, true);

    /** One bot in this many wears a hat; the hats share that chance evenly. */
    public static final int ONE_IN = 20;
    /** Keeps a bot's hat roll independent of its name roll, which is seeded from the same UUID. */
    private static final long SALT = 0x6A09E667F3BCC909L;

    private static final ArchiveBotHat[] BY_ID = values();

    private final byte id;
    private final boolean coversLamp;

    ArchiveBotHat(int id, boolean coversLamp) {
        this.id = (byte) id;
        this.coversLamp = coversLamp;
    }

    /** The synced byte. */
    public byte byteId() {
        return id;
    }

    /** The saved id and the key of its shape in the hats JSON, e.g. {@code top_hat}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Whether the hat covers the whole head, lamp included. */
    public boolean coversLamp() {
        return coversLamp;
    }

    /** The hat for a synced byte; an unknown byte (a newer server) reads as {@link #NONE}. */
    public static ArchiveBotHat byByte(byte id) {
        return id >= 0 && id < BY_ID.length ? BY_ID[id] : NONE;
    }

    /** The hat for a saved id; anything unknown reads as {@link #NONE}. */
    public static ArchiveBotHat byId(String id) {
        for (ArchiveBotHat hat : BY_ID) {
            if (hat.id().equals(id)) return hat;
        }
        return NONE;
    }

    /** The hat a bot with this UUID wears: the same every time it is asked. */
    public static ArchiveBotHat rollFor(UUID id) {
        return roll(RandomSource.create(id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ SALT));
    }

    /** One bot's hat: none, or (one time in {@link #ONE_IN}) any hat with equal chance. */
    public static ArchiveBotHat roll(RandomSource random) {
        if (random.nextInt(ONE_IN) != 0) return NONE;
        return BY_ID[1 + random.nextInt(BY_ID.length - 1)];
    }
}
