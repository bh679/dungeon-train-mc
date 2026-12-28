package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.portal.PortalRoomGrowthLight;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Grass and mycelium in a daylit dimensional carriage spread by its daylight ({@link PortalRoomGrowthLight}).
 */
@Mixin(SpreadingSnowyDirtBlock.class)
public abstract class SpreadingSnowyDirtBlockGrowthLightMixin {

    @ModifyExpressionValue(method = "randomTick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxLocalRawBrightness(Lnet/minecraft/core/BlockPos;)I"))
    private int dungeontrain$growByRoomDaylight(
            int light, BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        return PortalRoomGrowthLight.at(level, pos, light, level.getSkyDarken());
    }
}
