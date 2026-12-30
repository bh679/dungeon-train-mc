package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;

/**
 * What an item looks like from across the room: enough to draw it, never enough to make one.
 *
 * <p>The id is the item's name ({@code minecraft:iron_sword}), not its registry number: two worlds on
 * the same build can still number their items differently when their other mods differ.</p>
 *
 * @param id    the item's registry name, or {@code ""} for nothing
 * @param count 0 to 255
 * @param glint whether it shimmers as an enchanted item does
 */
public record ItemLook(String id, int count, boolean glint) {

    public static final ItemLook NOTHING = new ItemLook("", 0, false);

    void write(ByteBuffer out) {
        WireBytes.putText(out, id);
        out.put((byte) Math.max(0, Math.min(255, count)));
        WireBytes.putFlag(out, glint);
    }

    static ItemLook read(ByteBuffer in) {
        return new ItemLook(WireBytes.getText(in), WireBytes.u8(in), WireBytes.getFlag(in));
    }
}
