package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.mixin.client.ParticleAgeAccessor;
import net.minecraft.client.particle.Particle;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The flames and sparks one comet has left in the air, kept so that hitting the train can make them linger: each
 * one's age and lifetime are both stretched {@value #TRAIN_HIT_SLOWDOWN} times. Vanilla fades a particle by the
 * share of its life gone by, so its look does not jump, and what is left of the fade runs that much slower.
 */
final class CometTail {

    /** How many times slower the tail of a comet that hit the train fades. */
    static final int TRAIN_HIT_SLOWDOWN = 5;

    private final List<Particle> particles;

    private CometTail(List<Particle> particles) {
        this.particles = particles;
    }

    static CometTail empty() {
        return new CometTail(List.of());
    }

    /** This tail without the particles that have burnt out, plus {@code fresh} (a null is one that never spawned). */
    CometTail with(List<Particle> fresh) {
        List<Particle> next = new ArrayList<>(particles.size() + fresh.size());
        for (Particle p : particles) addAlive(next, p);
        for (Particle p : fresh) addAlive(next, p);
        return new CometTail(List.copyOf(next));
    }

    /** The comet hit the train: whatever is still in the air fades {@value #TRAIN_HIT_SLOWDOWN} times slower. */
    void linger() {
        for (Particle p : particles) {
            if (!p.isAlive()) continue;
            ParticleAgeAccessor aged = (ParticleAgeAccessor) p;
            aged.dungeontrain$setAge(stretched(aged.dungeontrain$getAge()));
            p.setLifetime(stretched(p.getLifetime()));
        }
    }

    static int stretched(int ticks) {
        return ticks * TRAIN_HIT_SLOWDOWN;
    }

    private static void addAlive(List<Particle> out, @Nullable Particle p) {
        if (p != null && p.isAlive()) out.add(p);
    }
}
