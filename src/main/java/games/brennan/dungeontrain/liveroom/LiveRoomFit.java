package games.brennan.dungeontrain.liveroom;

import java.nio.ByteBuffer;
import java.util.zip.CRC32;

/**
 * What must be the same in two worlds for a room copied from one to fit the other: the carriage size,
 * so the copy has the same shape, and the block list, so every block in it means the same thing in both.
 *
 * @param length    the world's carriage length in blocks
 * @param width     its width
 * @param height    its height
 * @param blockList {@link LiveRoomBlockList#hash}: one number for every block the world knows
 */
public record LiveRoomFit(int length, int width, int height, int blockList) {

    /**
     * The size key a look carries: one number, equal in two worlds when all four parts are equal. The
     * relay only checks that two worlds' numbers are the same.
     */
    public int key() {
        ByteBuffer parts = ByteBuffer.allocate(16).putInt(length).putInt(width).putInt(height).putInt(blockList);
        CRC32 sum = new CRC32();
        sum.update(parts.array());
        return (int) sum.getValue();
    }
}
