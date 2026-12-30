package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.serialization.Codec;
import games.brennan.dungeontrain.compat.photo.PackedByteCodec;
import io.github.mortuusars.exposure.util.Codecs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Photos are saved in one piece, not pixel by pixel ({@link PackedByteCodec}). */
@Mixin(value = Codecs.class, remap = false)
public abstract class ExposureByteCodecMixin {

    @ModifyReturnValue(method = "byteArrayCodec(II)Lcom/mojang/serialization/Codec;", at = @At("RETURN"), require = 0)
    private static Codec<byte[]> dungeontrain$inOnePiece(Codec<byte[]> exposure, int minSize, int maxSize) {
        return new PackedByteCodec(exposure, minSize, maxSize);
    }
}
