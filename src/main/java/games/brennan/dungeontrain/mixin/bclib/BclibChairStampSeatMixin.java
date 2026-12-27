package games.brennan.dungeontrain.mixin.bclib;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import games.brennan.dungeontrain.compat.ChairStampSeats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.betterx.bclib.furniture.block.AbstractChair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Chairs DT builds get no seat until someone sits in them. BCLib spawns a seat in
 * {@code AbstractChair.onPlace}; for a stamped chair that seat can vanish on the player's client while
 * the server keeps it, and sitting on it drops the player through the floor. See
 * {@link ChairStampSeats} for the full account and the rule. The click path ({@code useItemOn}) still
 * creates the seat when someone sits. Guarded by {@code ThirdPartyMixinPlugin}
 * ({@code compat/mixinguard/ThirdPartyMixinTargets}).
 */
@Mixin(value = AbstractChair.class, remap = false)
public abstract class BclibChairStampSeatMixin {

    @WrapWithCondition(method = "onPlace", at = @At(value = "INVOKE",
        target = "Lorg/betterx/bclib/furniture/block/AbstractChair;createEntity(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lorg/betterx/bclib/furniture/entity/EntityChair;"))
    private boolean dungeontrain$noSeatWhileBuilding(AbstractChair chair, BlockState state, Level level, BlockPos pos) {
        return !ChairStampSeats.skipPlacementSeat(level, pos);
    }
}
