package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.ship.sable.NearestDeckCell;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps mobs coming when their target stands on the join between two carriages.
 *
 * <p><b>Why:</b> the cell at the target's feet has no block under it in the carriage's plot, and
 * vanilla then scans <i>up</i> to the build limit for one. The mob walks to the highest place it can
 * reach instead of to the player.</p>
 *
 * <p><b>How:</b> such a target is swapped for the deck cell beside it before vanilla looks
 * ({@link NearestDeckCell}). Every other target passes through untouched. The swap is in the vanilla
 * method, so it holds with Sable Pathfinder and with Sable Mob Paths.</p>
 *
 * <p>The new cell is one short of the target, so the mob must stop one cell closer to it than it was
 * asked to. Otherwise a chasing zombie (accuracy 1) can stop two cells away, just out of reach.</p>
 */
@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationJoinTargetMixin extends PathNavigation {

    private GroundPathNavigationJoinTargetMixin(Mob mob, Level level) {
        super(mob, level);
    }

    @Shadow
    public abstract Path createPath(BlockPos pos, int accuracy);

    @Inject(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"), cancellable = true)
    private void dungeontrain$deckBesideJoin(BlockPos target, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (!(this.level instanceof ServerLevel server)) return;
        BlockPos deck = NearestDeckCell.forTarget(server, target);
        // The deck cell has a floor, so this call passes straight through the check above.
        if (!deck.equals(target)) cir.setReturnValue(createPath(deck, Math.max(0, accuracy - 1)));
    }
}
