package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.portal.PortalRoomGrowthLight;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Crops and stems in a daylit dimensional carriage grow by its daylight ({@link PortalRoomGrowthLight}).
 */
@Mixin({CropBlock.class, StemBlock.class})
public abstract class CropGrowthLightMixin {

    @ModifyExpressionValue(method = "randomTick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getRawBrightness(Lnet/minecraft/core/BlockPos;I)I"))
    private int dungeontrain$growByRoomDaylight(
            int light, BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        return PortalRoomGrowthLight.at(level, pos, light, 0);
    }
}
