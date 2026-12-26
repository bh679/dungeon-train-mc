package games.brennan.dungeontrain.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * "Phantom Skies": a marker held while the late-run phantoms can spawn on the player (see
 * {@link games.brennan.dungeontrain.event.PhantomSkiesEffectEvents}). Purely a warning: no gameplay tick, no
 * attributes. Drawn without a timer by {@link games.brennan.dungeontrain.client.UntimedEffectClient}.
 */
public final class PhantomSkiesEffect extends MobEffect {

    /** Phantom hide blue. */
    private static final int PARTICLE_COLOUR = 0x43518A;

    public PhantomSkiesEffect() {
        // BENEFICIAL so the icon sits in the top row of the status area, beside the mod's other markers.
        super(MobEffectCategory.BENEFICIAL, PARTICLE_COLOUR);
    }

    /** Marker effect — never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
