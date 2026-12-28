package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.portal.PortalRoomGrowthLight;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Saplings in a daylit dimensional carriage grow by its daylight ({@link PortalRoomGrowthLight#forSapling}).
 */
@Mixin(SaplingBlock.class)
public abstract class SaplingGrowthLightMixin {

    @ModifyExpressionValue(method = "randomTick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxLocalRawBrightness(Lnet/minecraft/core/BlockPos;)I"))
    private int dungeontrain$growByRoomDaylight(
            int light, BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        return PortalRoomGrowthLight.forSapling(level, pos, light, level.getSkyDarken());
    }
}
