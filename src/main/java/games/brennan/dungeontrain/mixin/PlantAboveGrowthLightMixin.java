package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.portal.PortalRoomGrowthLight;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Berry bushes and bamboo, as {@link CropGrowthLightMixin}. They check the light of the block above, but it is
 * the plant that has to be in the room, so one right under the ceiling still counts.
 */
@Mixin({SweetBerryBushBlock.class, BambooSaplingBlock.class, BambooStalkBlock.class})
public abstract class PlantAboveGrowthLightMixin {

    @ModifyExpressionValue(method = "randomTick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getRawBrightness(Lnet/minecraft/core/BlockPos;I)I"))
    private int dungeontrain$growByRoomDaylight(
            int light, BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        return PortalRoomGrowthLight.at(level, pos, light, 0);
    }
}
