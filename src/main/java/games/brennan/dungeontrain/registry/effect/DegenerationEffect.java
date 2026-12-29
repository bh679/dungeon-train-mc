package games.brennan.dungeontrain.registry.effect;

import games.brennan.dungeontrain.difficulty.EffectSoftCaps;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * "Degeneration": Regeneration for the undead, who refuse the real one. Heals anything Instant Damage
 * would heal at exactly Regeneration's pace, and hurts everything else at the same pace, to death.
 *
 * <p>Undead that roll Regeneration get this instead ({@code difficulty.DifficultyApplier}). The amounts
 * are {@link EffectSoftCaps#regenHealOnTick} and {@link EffectSoftCaps#degenerationDamageOnTick}.</p>
 */
public final class DegenerationEffect extends MobEffect {

    /** The icon's green, for particles. */
    private static final int PARTICLE_COLOUR = 0x05CC05;

    public DegenerationEffect() {
        super(MobEffectCategory.HARMFUL, PARTICLE_COLOUR);
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        boolean player = entity instanceof Player;
        if (entity.isInvertedHealAndHarm()) {
            float heal = EffectSoftCaps.regenHealOnTick(entity.tickCount, amplifier, player);
            if (heal > 0.0F && entity.getHealth() < entity.getMaxHealth()) entity.heal(heal);
            return true;
        }
        float damage = EffectSoftCaps.degenerationDamageOnTick(entity.tickCount, amplifier, player);
        if (damage > 0.0F) entity.hurt(entity.damageSources().magic(), damage);
        return true;
    }

    /** Every tick: the pace depends on the entity, which only {@link #applyEffectTick} is given. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return true;
    }
}
