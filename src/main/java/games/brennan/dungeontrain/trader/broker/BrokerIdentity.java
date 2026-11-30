package games.brennan.dungeontrain.trader.broker;

import java.util.List;
import java.util.UUID;

/**
 * Who a consignment broker is. Every broker is a different person with access to the same trade pool:
 * each rolls a name, a coat colour, a parrot colour and the seed that picks the listings he shows
 * ({@link BrokerBrowse}). Rolled from {@code (world seed, carriage index, cell)}, so the same carriage
 * always holds the same broker for everyone, and saved on the entity so a despawn snapshot restores him.
 */
public record BrokerIdentity(int nameIndex, int coat, int parrot, long browseSeed) {

    /** Old-fashioned names, men and women. Proper names, shown as written in every language. */
    public static final List<String> NAMES = List.of(
        "Ambrose Tally", "Silas Penwright", "Hester Quill", "Otto Ledger", "Mabel Crane",
        "Cornelius Vane", "Agatha Pell", "Bartholomew Finch", "Edith Marlowe", "Josiah Hart",
        "Winifred Coombe", "Thaddeus Brigg", "Lavinia Stroud", "Ezra Kettle", "Prudence Ashby",
        "Gideon Hale", "Beatrix Wren", "Mortimer Glass", "Clementine Rook", "Barnaby Oakes",
        "Theodora Lark", "Rufus Abernethy", "Ottilie Sparrow", "Horace Penhallow", "Cordelia Mott",
        "Ignatius Fell", "Henrietta Blythe", "Leopold Crabtree", "Rosalind Thorne", "Percival Dunn",
        "Augusta Kemp", "Lucius Weatherby", "Matilda Grigg", "Septimus Rowe", "Eudora Price",
        "Archibald Lowe", "Florence Tuck", "Cyrus Merriweather", "Philippa Gaunt", "Erasmus Pike");

    /**
     * Coat colours: the vanilla robe's blue is re-hued to {@code hueDegrees}, its lightness scaled by
     * {@code lightness} and saturation by {@code saturation}. Index order is saved on entities: append only.
     */
    public enum Coat {
        OXBLOOD(350, 0.95f, 1.1f),
        RUST(15, 0.95f, 1.0f),
        MUSTARD(42, 1.15f, 1.0f),
        FOREST(130, 0.80f, 0.8f),
        TEAL(180, 0.85f, 0.9f),
        NAVY(225, 0.75f, 1.0f),
        PLUM(300, 0.85f, 0.9f),
        CHARCOAL(0, 0.75f, 0.0f);

        public final int hueDegrees;
        public final float lightness;
        public final float saturation;

        Coat(int hueDegrees, float lightness, float saturation) {
            this.hueDegrees = hueDegrees;
            this.lightness = lightness;
            this.saturation = saturation;
        }

        public static Coat byIndex(int index) {
            Coat[] all = values();
            return all[Math.floorMod(index, all.length)];
        }
    }

    /** Vanilla's five parrot colours, in {@code Parrot.Variant} id order. */
    public static final int PARROT_COLOURS = 5;

    private static final long SALT = 0xB40C_E85A_1DE7_1717L;

    public BrokerIdentity {
        nameIndex = Math.floorMod(nameIndex, NAMES.size());
        coat = Math.floorMod(coat, Coat.values().length);
        parrot = Math.floorMod(parrot, PARROT_COLOURS);
    }

    public String name() {
        return NAMES.get(nameIndex);
    }

    public Coat coatColour() {
        return Coat.byIndex(coat);
    }

    /** The broker seated at {@code cell} (a packed local position) of carriage {@code carriageIndex}. */
    public static BrokerIdentity roll(long worldSeed, int carriageIndex, long cell) {
        long h = mix(mix(worldSeed ^ SALT, carriageIndex), cell);
        return fromHash(h);
    }

    /** Fallback for a broker spawned outside a carriage (command, spawn egg): rolled from his UUID. */
    public static BrokerIdentity fromUuid(UUID uuid) {
        return fromHash(mix(uuid.getMostSignificantBits() ^ SALT, uuid.getLeastSignificantBits()));
    }

    private static BrokerIdentity fromHash(long h) {
        long a = mix(h, 1);
        long b = mix(h, 2);
        long c = mix(h, 3);
        long d = mix(h, 4);
        return new BrokerIdentity(
            (int) Math.floorMod(a, (long) NAMES.size()),
            (int) Math.floorMod(b, (long) Coat.values().length),
            (int) Math.floorMod(c, (long) PARROT_COLOURS),
            d);
    }

    /** SplitMix64 finaliser over {@code (seed, key)}: the one hash every broker roll uses. */
    static long mix(long seed, long key) {
        long h = seed + key * 0x9E37_79B9_7F4A_7C15L;
        h = (h ^ (h >>> 30)) * 0xBF58_476D_1CE4_E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D0_49BB_1331_11EBL;
        return h ^ (h >>> 31);
    }
}
