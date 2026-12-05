package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.difficulty.EnchantSoftCurves;
import net.minecraft.world.damagesource.CombatRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Protection enchantments past vanilla's 20-point ceiling keep blocking more, following
 * {@link EnchantSoftCurves#protectionDamageTaken}, which never reaches 100%. At 20 points or fewer
 * vanilla runs unchanged.
 */
@Mixin(CombatRules.class)
public abstract class CombatRulesMagicAbsorbMixin {

    @Inject(method = "getDamageAfterMagicAbsorb", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$softProtection(float damage, float protection,
                                                    CallbackInfoReturnable<Float> cir) {
        if (!(protection > EnchantSoftCurves.VANILLA_PROTECTION_CAP)) return;
        cir.setReturnValue(damage * EnchantSoftCurves.protectionDamageTaken(protection));
    }
}
