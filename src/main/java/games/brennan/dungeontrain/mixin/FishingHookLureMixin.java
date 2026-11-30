package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.difficulty.EnchantSoftCurves;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lure past III shortens the wait without ever making it impossible. Vanilla sets
 * {@code timeUntilLured = roll; timeUntilLured = timeUntilLured - lureSpeed}, so at Lure VI+ the
 * wait is never above zero and no fish bites. This swaps the subtracted {@code lureSpeed} for
 * whatever leaves {@link EnchantSoftCurves#lureWait} as the result: vanilla up to Lure III.
 * {@code timeUntilLured} already holds the roll when the field is read (the only read of
 * {@code lureSpeed} in {@code catchingFish}).
 */
@Mixin(FishingHook.class)
public abstract class FishingHookLureMixin {

    @Shadow private int timeUntilLured;

    @ModifyExpressionValue(method = "catchingFish",
        at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/projectile/FishingHook;lureSpeed:I"))
    private int dungeontrain$softLure(int lureSpeed) {
        if (lureSpeed <= EnchantSoftCurves.LURE_III_TICKS) return lureSpeed;
        int roll = this.timeUntilLured;
        return roll - EnchantSoftCurves.lureWait(roll, lureSpeed);
    }
}
