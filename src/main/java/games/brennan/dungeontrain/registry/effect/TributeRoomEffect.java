package games.brennan.dungeontrain.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * "Tribute Room": a marker held while a player is visiting their own Tribute Room (see
 * {@link games.brennan.dungeontrain.event.TributeRoomEffectEvents}). Purely a label: no gameplay tick, no
 * attributes. Drawn without a timer by {@link games.brennan.dungeontrain.client.UntimedEffectClient}.
 */
public final class TributeRoomEffect extends MobEffect {

    /** Furnace orange, after the powered minecart on its icon. */
    private static final int PARTICLE_COLOUR = 0xD9822B;

    public TributeRoomEffect() {
        // BENEFICIAL so the icon sits in the top row of the status area, beside the mod's other markers.
        super(MobEffectCategory.BENEFICIAL, PARTICLE_COLOUR);
    }

    /** Marker effect: never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
