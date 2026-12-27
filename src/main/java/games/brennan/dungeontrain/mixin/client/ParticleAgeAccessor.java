package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reaches how old a vanilla {@link Particle} is, so a comet's tail can be slowed mid-fade ({@code CometTail}). */
@Mixin(Particle.class)
public interface ParticleAgeAccessor {

    @Accessor("age")
    int dungeontrain$getAge();

    @Accessor("age")
    void dungeontrain$setAge(int age);
}
