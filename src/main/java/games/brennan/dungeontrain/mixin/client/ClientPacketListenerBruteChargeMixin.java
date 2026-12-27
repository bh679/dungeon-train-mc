package games.brennan.dungeontrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.compat.BruteCharge;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Moves a charging brute straight to where the server says it is; see {@link BruteCharge}.
 *
 * <p>Changes the step count where the packet is handled, not in {@code lerpTo}: on a carriage Sable
 * hands that same count to its own plot-space smoothing, which never reads {@code lerpTo}'s.</p>
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerBruteChargeMixin {

    @ModifyExpressionValue(method = {"handleMoveEntity", "handleTeleportEntity"},
        at = @At(value = "CONSTANT", args = "intValue=3"))
    private int dungeontrain$chargeWithoutLag(int steps, @Local Entity entity) {
        return BruteCharge.lerpSteps(BruteCharge.isCharging(entity), steps);
    }
}
