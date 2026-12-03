package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.util.StrictBase64;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

/**
 * The item hash an exact ask matches on ({@code hash2}), computed from a lot's blob so the relay can
 * work it out from the same bytes and never has to take the payer's word for it.
 *
 * <p>A canonical walk of the stack's binary NBT: compound keys sorted by their raw bytes, strings and
 * numbers kept as their raw bytes, the root {@code count} left out, and DT's cosmetic first-holder
 * history ({@link ItemProvenance#TAG} in {@code minecraft:custom_data}) left out, with a
 * {@code custom_data} or {@code components} it empties removed too. SHA-256 of the result, as 64 hex.
 * The relay's {@code market-hash.js} is the same walk; both are checked against one shared vector file.</p>
 *
 * <p>Pure: no registries, no game state.</p>
 */
public final class MarketHash {

    /** Same byte budget as {@link MarketWire#decode}'s NBT reader. */
    static final int MAX_BYTES = 4 << 20;
    static final int MAX_DEPTH = 512;

    private static final byte END = 0, BYTE_ARRAY = 7, STRING = 8, LIST = 9, COMPOUND = 10, INT_ARRAY = 11, LONG_ARRAY = 12;
    private static final int[] FIXED = {0, 1, 2, 4, 8, 4, 8};
    private static final byte[] COUNT = bytes("count");
    private static final byte[] COMPONENTS = bytes("components");
    private static final byte[] CUSTOM_DATA = bytes("minecraft:custom_data");
    private static final byte[] PROVENANCE = bytes(ItemProvenance.TAG);

    private MarketHash() {}

    /** {@code hash2} of a lot's gzip+base64 blob, or empty when it can't be read. */
    public static Optional<String> ofBlob(String b64) {
        if (b64 == null || b64.isEmpty()) return Optional.empty();
        try {
            return ofCompressed(StrictBase64.decode(b64));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** {@code hash2} of gzip'd NBT bytes, or empty when they can't be read. */
    public static Optional<String> ofCompressed(byte[] gz) {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            byte[] raw = in.readNBytes(MAX_BYTES + 1);
            if (raw.length > MAX_BYTES) return Optional.empty();
            return ofRaw(raw);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** {@code hash2} of uncompressed NBT (a named root compound), or empty when it can't be read. */
    public static Optional<String> ofRaw(byte[] raw) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
            if (in.readByte() != COMPOUND) return Optional.empty();
            in.skipNBytes(in.readUnsignedShort()); // root name
            Compound root = (Compound) read(in, COMPOUND, 0);
            root.remove(COUNT);
            dropProvenance(root);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            out.writeByte(COMPOUND);
            write(out, root);
            return Optional.of(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(buf.toByteArray())));
        } catch (IOException | RuntimeException | NoSuchAlgorithmException e) {
            return Optional.empty();
        }
    }

    private static void dropProvenance(Compound root) {
        if (!(root.get(COMPONENTS) instanceof Compound comps)) return;
        if (!(comps.get(CUSTOM_DATA) instanceof Compound data)) return;
        data.remove(PROVENANCE);
        if (data.entries.isEmpty()) comps.remove(CUSTOM_DATA);
        if (comps.entries.isEmpty()) root.remove(COMPONENTS);
    }

    // ---- a minimal NBT tree: compounds and lists as nodes, everything else as its raw payload bytes ----

    private interface Node {}

    private record Raw(byte[] payload) implements Node {}

    private record ListNode(byte inner, List<Node> items) implements Node {}

    private record Entry(byte type, byte[] key, Node value) {}

    private static final class Compound implements Node {
        final List<Entry> entries = new ArrayList<>();

        Node get(byte[] key) {
            for (Entry e : entries) if (Arrays.equals(e.key(), key)) return e.value();
            return null;
        }

        void remove(byte[] key) {
            entries.removeIf(e -> Arrays.equals(e.key(), key));
        }
    }

    private static Node read(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("too deep");
        if (type >= 1 && type <= 6) return new Raw(in.readNBytes(FIXED[type]));
        switch (type) {
            case BYTE_ARRAY: return raw(in, 4, 1);
            case INT_ARRAY: return raw(in, 4, 4);
            case LONG_ARRAY: return raw(in, 4, 8);
            case STRING: {
                int n = in.readUnsignedShort();
                byte[] b = new byte[2 + n];
                b[0] = (byte) (n >>> 8);
                b[1] = (byte) n;
                in.readFully(b, 2, n);
                return new Raw(b);
            }
            case LIST: {
                byte inner = in.readByte();
                int n = in.readInt();
                if (n < 0) throw new IOException("bad list");
                List<Node> items = new ArrayList<>();
                for (int i = 0; i < n; i++) items.add(read(in, inner, depth + 1));
                return new ListNode(inner, items);
            }
            case COMPOUND: {
                Compound c = new Compound();
                for (;;) {
                    byte t = in.readByte();
                    if (t == END) return c;
                    byte[] key = new byte[in.readUnsignedShort()];
                    in.readFully(key);
                    c.remove(key);
                    c.entries.add(new Entry(t, key, read(in, t, depth + 1)));
                }
            }
            default: throw new IOException("bad tag " + type);
        }
    }

    /** An array payload: its 4-byte length then length × {@code width} bytes, kept whole. */
    private static Raw raw(DataInputStream in, int lenBytes, int width) throws IOException {
        int n = in.readInt();
        if (n < 0 || (long) n * width > MAX_BYTES) throw new IOException("bad array");
        byte[] b = new byte[lenBytes + n * width];
        b[0] = (byte) (n >>> 24);
        b[1] = (byte) (n >>> 16);
        b[2] = (byte) (n >>> 8);
        b[3] = (byte) n;
        in.readFully(b, lenBytes, n * width);
        return new Raw(b);
    }

    private static void write(DataOutputStream out, Node node) throws IOException {
        if (node instanceof Raw r) {
            out.write(r.payload());
        } else if (node instanceof ListNode l) {
            out.writeByte(l.inner());
            out.writeInt(l.items().size());
            for (Node n : l.items()) write(out, n);
        } else {
            List<Entry> sorted = new ArrayList<>(((Compound) node).entries);
            sorted.sort((a, b) -> Arrays.compareUnsigned(a.key(), b.key()));
            for (Entry e : sorted) {
                out.writeByte(e.type());
                out.writeShort(e.key().length);
                out.write(e.key());
                write(out, e.value());
            }
            out.writeByte(END);
        }
    }

    private static byte[] bytes(String s) {
        // Keys here are ASCII, where modified UTF-8 and UTF-8 agree.
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
