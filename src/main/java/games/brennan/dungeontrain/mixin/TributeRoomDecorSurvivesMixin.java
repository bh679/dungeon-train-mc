package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.event.TributeRoomGuard;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps a live tribute room's frames and paintings on the wall.
 *
 * <p>Every 100 ticks a hanging entity asks whether it still {@code survives()}, and pops off, dropping
 * itself and what it holds, when it does not. Nothing has to hurt it for that: a minecart or boat
 * nudged against a frame is enough, since {@code survives()} also wants nothing solid in its space.
 * {@link TributeRoomGuard#keepsHanging} says no pop happens in a live room. Once the room is
 * gone from the registry (its structure is erased) the vanilla check applies again.</p>
 *
 * <p>The same call keeps a cushion DT carries on a train carriage: its check reads the world where it is
 * drawn, where a moving carriage has no floor ({@code TrainStaticContentsCarrier#isCarriedCushion}).</p>
 */
@Mixin(BlockAttachedEntity.class)
public abstract class TributeRoomDecorSurvivesMixin {

    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE",
                     target = "Lnet/minecraft/world/entity/decoration/BlockAttachedEntity;survives()Z"))
    private boolean dungeontrain$keepInLiveTributeRoom(BlockAttachedEntity self, Operation<Boolean> original) {
        return TributeRoomGuard.keepsHanging(self)
            || games.brennan.dungeontrain.train.TrainStaticContentsCarrier.isCarriedCushion(self)
            || original.call(self);
    }
}
