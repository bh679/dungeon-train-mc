package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.nap.RespawnObelisks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes walking mobs path around BetterEnd's Respawn Obelisk instead of into it.
 *
 * <p><b>Why:</b> the obelisk is a pillar a little narrower than a block, and BetterEnd keeps vanilla's
 * default {@code isPathfindable}, which calls any block that isn't a full cube open. So the pathfinder
 * rated all three of its parts as air: a PlayerMob (or any mob) planned straight through the obelisk
 * and stood pushing against it.</p>
 *
 * <p><b>How:</b> every obelisk part rates {@link PathType#BLOCKED}. The part above is an obelisk too,
 * so the "jump on top" check fails as well and the path goes round.</p>
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorObeliskMixin {

    @Inject(method = "getPathTypeFromState(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$obeliskIsSolid(BlockGetter level, BlockPos pos, CallbackInfoReturnable<PathType> cir) {
        if (RespawnObelisks.isObeliskCached(level.getBlockState(pos))) {
            cir.setReturnValue(PathType.BLOCKED);
        }
    }
}
