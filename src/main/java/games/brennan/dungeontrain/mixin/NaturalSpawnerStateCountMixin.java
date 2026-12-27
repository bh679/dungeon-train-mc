package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.SpawnCounters;
import games.brennan.dungeontrain.perf.SpawnCounters.Step;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells a spawned mob from a refused one for {@link SpawnCounters}. The spawner calls
 * {@code afterSpawn} straight after {@code addFreshEntityWithPassengers} whether or not the mob
 * joined, so a refused mob is seen here with {@code isSpawnCancelled} set.
 *
 * <p>Pure observation, {@code require = 0}.</p>
 */
@Mixin(NaturalSpawner.SpawnState.class)
public abstract class NaturalSpawnerStateCountMixin {

    @Inject(method = "afterSpawn", at = @At("HEAD"), require = 0)
    private void dungeonTrain$countOutcome(Mob mob, ChunkAccess chunk, CallbackInfo ci) {
        SpawnCounters.count(mob.isSpawnCancelled() ? Step.REFUSED : Step.ADDED);
    }
}
