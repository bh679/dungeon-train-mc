package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

/**
 * Something one side did that the other must not miss: a swing, a hit, a block edit, an item changing
 * hands. Events ride inside every state packet until the other side says it has them, so each arrives
 * once and in the order it was sent.
 *
 * <p>Every event starts with {@code slot}: which player of the sending side it is about. Names cross
 * as text (item and block state names), never registry numbers, which two worlds may count differently.</p>
 *
 * <p>An event's body is at most {@link #MAX_BODY_BYTES} bytes. {@link #encode} throws on a longer one.</p>
 */
public sealed interface LiveRoomEvent {

    /** The longest body: its length is one byte on the wire. */
    int MAX_BODY_BYTES = 255;

    int KIND_SWING = 1;
    int KIND_HELD_ITEM = 2;
    int KIND_HIT = 3;
    int KIND_BLOCK_EDIT = 4;
    int KIND_HURT = 5;
    int KIND_EQUIP = 6;
    int KIND_CHAT = 7;
    int KIND_LOOK = 8;
    int KIND_ITEM_ASK = 9;
    int KIND_ITEM_GRANT = 10;

    int kind();

    int slot();

    /** An arm swing. */
    record Swing(int slot, boolean offhand) implements LiveRoomEvent {
        @Override public int kind() { return KIND_SWING; }
    }

    /** What a hand now holds. */
    record HeldItem(int slot, boolean offhand, ItemLook item) implements LiveRoomEvent {
        @Override public int kind() { return KIND_HELD_ITEM; }
    }

    /**
     * A swing that was in reach. A request: the world that owns the target works out the real damage.
     *
     * @param targetSlot    which player of the receiving side was struck
     * @param damage        what the attacker's world made of it, 0 to 655.35
     * @param knockbackYaw  degrees, in the room's own frame
     * @param chargePercent attack charge, 0 to 100
     */
    record Hit(int slot, int targetSlot, float damage, float knockbackYaw, boolean crit, int chargePercent,
               ItemLook weapon) implements LiveRoomEvent {
        @Override public int kind() { return KIND_HIT; }
    }

    /**
     * A block placed or broken, in room-local blocks.
     *
     * @param state the block state as text, {@code minecraft:oak_stairs[facing=north]}
     * @param cause the sender's own code for why (placed, broken, …)
     */
    record BlockEdit(int slot, int x, int y, int z, String state, int cause) implements LiveRoomEvent {
        @Override public int kind() { return KIND_BLOCK_EDIT; }
    }

    /** The answer to a {@link Hit}: the struck player's health afterwards, 0 to 655.35. */
    record Hurt(int slot, float healthAfter, int sourceKind, boolean dead) implements LiveRoomEvent {
        @Override public int kind() { return KIND_HURT; }
    }

    /** Armour and offhand. Sent at the match and on every change. */
    record Equip(int slot, ItemLook head, ItemLook chest, ItemLook legs, ItemLook feet, ItemLook offhand)
        implements LiveRoomEvent {
        @Override public int kind() { return KIND_EQUIP; }
    }

    /** A short line of text. */
    record Chat(int slot, String text) implements LiveRoomEvent {
        @Override public int kind() { return KIND_CHAT; }
    }

    /** Who a player is, so the other world can fetch their skin. */
    record Look(int slot, UUID profileId, String name) implements LiveRoomEvent {
        @Override public int kind() { return KIND_LOOK; }
    }

    /** "May I pick this up?" {@code itemRef} is the owning world's own handle for the lying item. */
    record ItemAsk(int slot, long itemRef) implements LiveRoomEvent {
        @Override public int kind() { return KIND_ITEM_ASK; }
    }

    /**
     * The answer to an {@link ItemAsk}. {@code slot} is the player who asked. When granted, the owning
     * world has already removed the item and {@code stack} holds it, in whatever bytes the two sides agree.
     */
    record ItemGrant(int slot, long itemRef, boolean granted, byte[] stack) implements LiveRoomEvent {
        @Override public int kind() { return KIND_ITEM_GRANT; }

        @Override public boolean equals(Object o) {
            return o instanceof ItemGrant g && slot == g.slot && itemRef == g.itemRef && granted == g.granted
                && Arrays.equals(stack, g.stack);
        }

        @Override public int hashCode() {
            return 31 * Long.hashCode(itemRef) + Arrays.hashCode(stack);
        }
    }

    /** A kind this build does not know. Kept, not dropped, so the numbering stays whole. */
    record Unknown(int kind, byte[] data) implements LiveRoomEvent {
        @Override public int slot() { return 0; }

        @Override public boolean equals(Object o) {
            return o instanceof Unknown u && kind == u.kind && Arrays.equals(data, u.data);
        }

        @Override public int hashCode() {
            return 31 * kind + Arrays.hashCode(data);
        }
    }

    /**
     * The body bytes for {@code event}.
     *
     * @throws IllegalArgumentException when it would not fit in {@link #MAX_BODY_BYTES}
     */
    static byte[] encode(LiveRoomEvent event) {
        ByteBuffer out = ByteBuffer.allocate(1024);
        try {
            write(event, out);
        } catch (java.nio.BufferOverflowException e) {
            throw new IllegalArgumentException("event body is over 1024 bytes, the most is " + MAX_BODY_BYTES);
        }
        if (out.position() > MAX_BODY_BYTES) {
            throw new IllegalArgumentException("event body is " + out.position() + " bytes, the most is " + MAX_BODY_BYTES);
        }
        return Arrays.copyOf(out.array(), out.position());
    }

    /**
     * The event in {@code data}.
     *
     * @throws RuntimeException when the bytes are not a whole event of that kind
     */
    static LiveRoomEvent decode(int kind, byte[] data) {
        ByteBuffer in = ByteBuffer.wrap(data);
        return switch (kind) {
            case KIND_SWING -> new Swing(WireBytes.u8(in), WireBytes.getFlag(in));
            case KIND_HELD_ITEM -> new HeldItem(WireBytes.u8(in), WireBytes.getFlag(in), ItemLook.read(in));
            case KIND_HIT -> new Hit(WireBytes.u8(in), WireBytes.u8(in), WireBytes.u16(in) / 100f,
                in.getShort() * 360f / 65536f, WireBytes.getFlag(in), WireBytes.u8(in), ItemLook.read(in));
            case KIND_BLOCK_EDIT -> new BlockEdit(WireBytes.u8(in), in.getShort(), in.getShort(), in.getShort(),
                WireBytes.getText(in), WireBytes.u8(in));
            case KIND_HURT -> new Hurt(WireBytes.u8(in), WireBytes.u16(in) / 100f, WireBytes.u8(in), WireBytes.getFlag(in));
            case KIND_EQUIP -> new Equip(WireBytes.u8(in), ItemLook.read(in), ItemLook.read(in), ItemLook.read(in),
                ItemLook.read(in), ItemLook.read(in));
            case KIND_CHAT -> new Chat(WireBytes.u8(in), WireBytes.getText(in));
            case KIND_LOOK -> new Look(WireBytes.u8(in), new UUID(in.getLong(), in.getLong()), WireBytes.getText(in));
            case KIND_ITEM_ASK -> new ItemAsk(WireBytes.u8(in), in.getInt() & 0xffffffffL);
            case KIND_ITEM_GRANT -> {
                int slot = WireBytes.u8(in);
                long ref = in.getInt() & 0xffffffffL;
                boolean granted = WireBytes.getFlag(in);
                byte[] stack = new byte[in.remaining()];
                in.get(stack);
                yield new ItemGrant(slot, ref, granted, stack);
            }
            default -> new Unknown(kind, data.clone());
        };
    }

    private static void write(LiveRoomEvent event, ByteBuffer out) {
        switch (event) {
            case Swing e -> {
                out.put((byte) e.slot());
                WireBytes.putFlag(out, e.offhand());
            }
            case HeldItem e -> {
                out.put((byte) e.slot());
                WireBytes.putFlag(out, e.offhand());
                e.item().write(out);
            }
            case Hit e -> {
                out.put((byte) e.slot()).put((byte) e.targetSlot());
                out.putShort((short) WireBytes.clampU16(Math.round(e.damage() * 100.0)));
                out.putShort((short) Math.round(e.knockbackYaw() * 65536.0 / 360.0));
                WireBytes.putFlag(out, e.crit());
                out.put((byte) Math.max(0, Math.min(100, e.chargePercent())));
                e.weapon().write(out);
            }
            case BlockEdit e -> {
                out.put((byte) e.slot());
                out.putShort((short) WireBytes.clampI16(e.x()));
                out.putShort((short) WireBytes.clampI16(e.y()));
                out.putShort((short) WireBytes.clampI16(e.z()));
                WireBytes.putText(out, e.state());
                out.put((byte) e.cause());
            }
            case Hurt e -> {
                out.put((byte) e.slot());
                out.putShort((short) WireBytes.clampU16(Math.round(e.healthAfter() * 100.0)));
                out.put((byte) e.sourceKind());
                WireBytes.putFlag(out, e.dead());
            }
            case Equip e -> {
                out.put((byte) e.slot());
                e.head().write(out);
                e.chest().write(out);
                e.legs().write(out);
                e.feet().write(out);
                e.offhand().write(out);
            }
            case Chat e -> {
                out.put((byte) e.slot());
                WireBytes.putText(out, e.text());
            }
            case Look e -> {
                out.put((byte) e.slot());
                out.putLong(e.profileId().getMostSignificantBits()).putLong(e.profileId().getLeastSignificantBits());
                WireBytes.putText(out, e.name());
            }
            case ItemAsk e -> {
                out.put((byte) e.slot());
                out.putInt((int) e.itemRef());
            }
            case ItemGrant e -> {
                out.put((byte) e.slot());
                out.putInt((int) e.itemRef());
                WireBytes.putFlag(out, e.granted());
                out.put(e.stack());
            }
            case Unknown e -> out.put(e.data());
        }
    }
}
