package games.brennan.dungeontrain.compat.photo;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import io.github.mortuusars.exposure.util.Codecs;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PackedByteCodecTest {

    private static final int MAX = 320 * 320;

    private final Codec<byte[]> exposure = Codecs.byteArrayCodec(0, MAX);
    private final Codec<byte[]> packed = new PackedByteCodec(exposure, 0, MAX);

    private static byte[] pixels(int count) {
        byte[] pixels = new byte[count];
        new Random(7).nextBytes(pixels);
        return pixels;
    }

    @Test
    void savesTheVerySameTagAndLoadsBack() {
        for (int size : new int[] {0, 1, 2, 1000, MAX}) {
            byte[] pixels = pixels(size);
            Tag theirs = exposure.encodeStart(NbtOps.INSTANCE, pixels).getOrThrow();
            Tag ours = packed.encodeStart(NbtOps.INSTANCE, pixels).getOrThrow();
            assertEquals(theirs, ours, size + " pixels");
            assertEquals(theirs.getId(), ours.getId(), size + " pixels");
            if (size == 0) continue;
            assertArrayEquals(pixels, exposure.parse(NbtOps.INSTANCE, ours).getOrThrow());
            assertArrayEquals(pixels, packed.parse(NbtOps.INSTANCE, theirs).getOrThrow());
        }
    }

    @Test
    void theTagIsACopy() {
        byte[] pixels = pixels(16);
        byte first = pixels[0];
        ByteArrayTag tag = (ByteArrayTag) packed.encodeStart(NbtOps.INSTANCE, pixels).getOrThrow();
        pixels[0]++;
        assertEquals(first, tag.getAsByteArray()[0]);
    }

    @Test
    void anythingElseIsExposuresOwn() {
        assertTrue(packed.encodeStart(NbtOps.INSTANCE, pixels(MAX + 1)).isError(), "too many pixels");
        byte[] pixels = pixels(5);
        JsonElement theirs = exposure.encodeStart(JsonOps.INSTANCE, pixels).getOrThrow();
        assertEquals(theirs, packed.encodeStart(JsonOps.INSTANCE, pixels).getOrThrow());
    }
}
