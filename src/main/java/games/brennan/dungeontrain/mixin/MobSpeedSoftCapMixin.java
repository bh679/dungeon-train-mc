package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.difficulty.EffectSoftCaps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Speed V and above on anything but a player follows {@link EffectSoftCaps#mobSpeedBonus} instead of
 * vanilla's +20% per level.
 *
 * <p>Vanilla has just put its own modifier on when these run, so this swaps the amount under the same
 * id: taking the effect off, or dropping to a lower level, still clears it the vanilla way.</p>
 */
@Mixin(LivingEntity.class)
public abstract class MobSpeedSoftCapMixin {

    @Unique
    private static final ResourceLocation dungeontrain$SPEED_MODIFIER =
            ResourceLocation.withDefaultNamespace("effect.speed");

    @Inject(method = "onEffectAdded", at = @At("TAIL"))
    private void dungeontrain$softCapAddedSpeed(MobEffectInstance effect, Entity source, CallbackInfo ci) {
        dungeontrain$softCapSpeed(effect);
    }

    @Inject(method = "onEffectUpdated", at = @At("TAIL"))
    private void dungeontrain$softCapUpdatedSpeed(MobEffectInstance effect, boolean forced, Entity source,
                                                  CallbackInfo ci) {
        if (forced) dungeontrain$softCapSpeed(effect);
    }

    @Unique
    private void dungeontrain$softCapSpeed(MobEffectInstance effect) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self instanceof Player || self.level().isClientSide) return;
        if (!effect.is(MobEffects.MOVEMENT_SPEED) || !EffectSoftCaps.isSoftCapped(effect.getAmplifier())) return;
        AttributeInstance speed = self.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        speed.addOrReplacePermanentModifier(new AttributeModifier(dungeontrain$SPEED_MODIFIER,
                EffectSoftCaps.mobSpeedBonus(effect.getAmplifier()), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }
}
