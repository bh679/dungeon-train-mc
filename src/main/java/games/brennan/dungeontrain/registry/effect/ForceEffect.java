package games.brennan.dungeontrain.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * A marker for a force moving the player: "Windswept" (the wind) and "Gravity Well" (a sphere's pull). Only
 * the player's own client holds it, put on and taken off by
 * {@link games.brennan.dungeontrain.client.ForceEffectClient}; the server never has it, so it is neither
 * saved nor seen by others. Purely cosmetic: no gameplay tick, no attributes.
 */
public final class ForceEffect extends MobEffect {

    public ForceEffect(int colour) {
        // BENEFICIAL so the icon sits in the top row of the status area, beside the mod's other markers.
        super(MobEffectCategory.BENEFICIAL, colour);
    }

    /** Marker effect — never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
