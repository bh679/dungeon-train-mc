package games.brennan.dungeontrain.compat.photo;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.nbt.NbtOps;

import java.nio.ByteBuffer;

/**
 * Exposure's codec for a photo's pixels, saving them to NBT in one piece instead of pixel by pixel.
 *
 * <p>Exposure makes one object per pixel (102,400 for a 320 by 320 photo) and the game then joins them back
 * into one byte array. A save does that on the server thread for every new photo: 13 to 15 ms each in a player
 * log of 27 Dec 2026, 2 ms on a fast machine, against 0.01 ms this way. The result is the same
 * {@code ByteArrayTag}, so saved photos read the same with or without this.</p>
 *
 * <p>Anything but a plain, non-empty, in-range array going to plain NBT is Exposure's own codec, untouched.</p>
 */
public record PackedByteCodec(Codec<byte[]> exposure, int minSize, int maxSize) implements Codec<byte[]> {

    @Override
    public <T> DataResult<T> encode(byte[] pixels, DynamicOps<T> ops, T prefix) {
        // An empty array is a different tag (an empty list) in Exposure's own codec.
        boolean plain = ops == NbtOps.INSTANCE && pixels.length > 0 && ops.empty().equals(prefix)
            && pixels.length >= minSize && pixels.length <= maxSize;
        // Copied: the tag must not change if the array does.
        return plain ? DataResult.success(ops.createByteList(ByteBuffer.wrap(pixels.clone())))
            : exposure.encode(pixels, ops, prefix);
    }

    @Override
    public <T> DataResult<Pair<byte[], T>> decode(DynamicOps<T> ops, T input) {
        return exposure.decode(ops, input);
    }
}
