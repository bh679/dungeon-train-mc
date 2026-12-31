package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.train.chatplant.PlantTags;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A mushroom sent by the Live chat does not spread over the train ({@link PlantTags}). */
@Mixin(MushroomBlock.class)
public abstract class SentMushroomStaysMixin {

    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$stay(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (PlantTags.isHeld(level, pos)) ci.cancel();
    }
}
