package games.brennan.dungeontrain.perks.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * "Chest Sense" — a marker effect held while the Chest Sense perk's outlines glow (given on each pulse by
 * {@link games.brennan.dungeontrain.perks.effects.hoarder.ChestSenseEvents}, for the glow's length). Purely
 * cosmetic: no gameplay tick, no attributes. Its icon is the vanilla chest, drawn by
 * {@link games.brennan.dungeontrain.client.ChestSenseEffectClient}, so it has no texture of its own.
 */
public final class ChestSenseEffect extends MobEffect {

    /** Chest Sense's gold, as in its outline for an unknown rarity. */
    private static final int PARTICLE_COLOUR = 0xFFD140;

    public ChestSenseEffect() {
        // BENEFICIAL so the icon sits in the top row of the status area.
        super(MobEffectCategory.BENEFICIAL, PARTICLE_COLOUR);
    }

    /** Marker effect — never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
