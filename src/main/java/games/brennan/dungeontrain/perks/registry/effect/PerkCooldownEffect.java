package games.brennan.dungeontrain.perks.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.neoforge.common.EffectCure;

import java.util.Set;

/**
 * A perk's cooldown shown as an effect ("Totem Cooldown", "Convert Cooldown", …): its time left is the
 * perk's own time left, kept in step by {@link games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects}.
 * Purely a display: no tick, no attributes, and nothing cures it, since clearing it would not end the
 * cooldown it shows.
 */
public final class PerkCooldownEffect extends MobEffect {

    public PerkCooldownEffect(int colour) {
        // NEUTRAL, so the icon sits in the second row of the status area, apart from buffs.
        super(MobEffectCategory.NEUTRAL, colour);
    }

    /** Marker effect: never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }

    /** No cures: milk and a totem pop leave it be. */
    @Override
    public void fillEffectCures(Set<EffectCure> cures, MobEffectInstance effectInstance) {
    }
}
