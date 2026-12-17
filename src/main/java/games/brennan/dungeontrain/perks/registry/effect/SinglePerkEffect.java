package games.brennan.dungeontrain.perks.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * One perk shown as its own effect, while the player holds it (amplifier = rank - 1), kept by
 * {@link games.brennan.dungeontrain.perks.PerksStatusEffect}. Shown instead of the single Perks effect
 * when the player picks one effect per perk ({@code client/perks/PerksEffectClient}). Named with the
 * perk's own lang key, so it needs no translation of its own; its icon is an existing item
 * ({@link games.brennan.dungeontrain.perks.PerkEffectIcons}). Purely cosmetic.
 */
public final class SinglePerkEffect extends MobEffect {

    private static final int PARTICLE_COLOUR = 0x9B6BFF;

    private final String perkId;

    public SinglePerkEffect(String perkId) {
        super(MobEffectCategory.BENEFICIAL, PARTICLE_COLOUR);
        this.perkId = perkId;
    }

    /** The perk this effect stands for. */
    public String perkId() {
        return perkId;
    }

    @Override
    protected String getOrCreateDescriptionId() {
        return "perk.dungeontrain." + perkId + ".name";
    }

    /** Marker effect: never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
