package games.brennan.dungeontrain.trader.broker;

import java.util.List;
import java.util.UUID;

/**
 * Who a Riding Trader (consignment broker) is. Every one is a different trader with access to the same
 * trade pool: each rolls a name, a coat colour, a parrot colour and the seed that picks the listings they show
 * ({@link BrokerBrowse}). Rolled from {@code (world seed, carriage index, cell)}, so the same carriage
 * always holds the same trader for everyone, and saved on the entity so a despawn snapshot restores them.
 */
public record BrokerIdentity(int nameIndex, int coat, int parrot, long browseSeed) {

    /**
     * Riding Trader names. Traders have no specified gender, so each is a themed word plus a plain
     * surname: train words, Minecraft words, trade words. Proper names, shown as written in every
     * language. The index is saved on entities: append only, never reorder.
     */
    public static final List<String> NAMES = List.of(
        // train
        "Junction Fenwick", "Ballast Moore", "Sleeper Crane", "Gauge Hollin", "Caboose Wick",
        "Signal Pryor", "Coupling Reed", "Lantern Ashby", "Whistle Penhallow", "Ticket Mallory",
        "Bogie Lark", "Railspike Dunn", "Carriage Thorne", "Vault Tumbler",
        // Minecraft
        "Redstone Hale", "Lapis Vane", "Obsidian Kemp", "Copper Wren", "Amethyst Rowe",
        "Cobble Finch", "Ender Gaunt", "Prismarine Pike", "Glowstone Merriweather", "Bedrock Lowe",
        "Quartz Oakes", "Sculk Fell", "Mossy Crabtree", "Shulker Stroud",
        // trade
        "Tally Blythe", "Barter Coombe", "Ledger Pell", "Escrow Grigg", "Margin Kettle",
        "Sterling Brigg", "Tithe Marlowe", "Bond Weatherby", "Haggle Tuck", "Invoice Hart",
        "Dividend Price", "Emerald Abernethy", "Quill Sparrow", "Consign Rook");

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

    /** Fallback for a broker spawned outside a carriage (command, spawn egg): rolled from their UUID. */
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
