package games.brennan.dungeontrain.registry.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * "Server Test": a permanent marker effect shown in a Server Test world
 * ({@link games.brennan.dungeontrain.cheat.ServerTest}), the mode every dedicated-server world is in
 * while servers are still being tested. Purely cosmetic, like {@link TestModeEffect}: it tells the
 * player which mode they are in, and doubles as the client's signal that the run is off the record.
 * Its hover tooltip is {@link games.brennan.dungeontrain.client.ServerTestTooltip}.
 */
public final class ServerTestEffect extends MobEffect {

    /** Blue, apart from Free Play's and Test mode's colours. */
    private static final int PARTICLE_COLOUR = 0x378ADD;

    public ServerTestEffect() {
        // BENEFICIAL so it sits in the top row of the status HUD beside Free Play.
        super(MobEffectCategory.BENEFICIAL, PARTICLE_COLOUR);
    }

    /** Marker effect: never ticks anything. */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return false;
    }
}
