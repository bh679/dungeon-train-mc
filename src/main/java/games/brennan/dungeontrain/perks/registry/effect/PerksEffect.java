package games.brennan.dungeontrain.perks.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * "Perks": a marker effect held while the player has at least one perk at rank 1 or more
 * ({@link games.brennan.dungeontrain.perks.PerksStatusEffect}). Purely cosmetic: no gameplay tick, no
 * attributes. Its icon is the Cosmic Apple, drawn by {@code client/perks/PerksEffectClient}, and its
 * inventory tooltip lists the perks held.
 */
public final class PerksEffect extends MobEffect {

    /** The cosmic apple's violet. */
    private static final int PARTICLE_COLOUR = 0x9B6BFF;

    public PerksEffect() {
        // BENEFICIAL so the icon sits in the top row of the status area.
        super(MobEffectCategory.BENEFICIAL, PARTICLE_COLOUR);
    }

    /** Marker effect: never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
