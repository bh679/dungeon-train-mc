package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.difficulty.EffectSoftCaps;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Permanent Instant Damage on undead heals at Regeneration's pace ({@link EffectSoftCaps#regenHealOnTick}).
 * Only for mobs saved by v0.2986.0, which gave it to undead in place of Regeneration. Newer ones get
 * {@code registry.effect.DegenerationEffect}.
 *
 * <p>Vanilla applies it in full every tick: level I alone would heal 80 HP/s. Potions, arrows and
 * timed effects are never permanent, so they keep vanilla's amounts.</p>
 */
@Mixin(targets = "net.minecraft.world.effect.HealOrHarmMobEffect")
public abstract class UndeadHarmingPaceMixin {

    @Shadow @Final private boolean isHarm;

    @Inject(method = "applyEffectTick", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$paceUndeadHealing(LivingEntity entity, int amplifier, CallbackInfoReturnable<Boolean> cir) {
        if (!isHarm || !entity.isInvertedHealAndHarm()) return;
        MobEffectInstance active = entity.getEffect(MobEffects.HARM);
        if (active == null || !active.isInfiniteDuration()) return;
        float heal = EffectSoftCaps.regenHealOnTick(entity.tickCount, amplifier, false);
        if (heal > 0.0F && entity.getHealth() < entity.getMaxHealth()) entity.heal(heal);
        cir.setReturnValue(true);
    }
}
