package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.SpawnCounters;
import games.brennan.dungeontrain.perf.SpawnCounters.Step;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Counts the natural spawner's tries, spawn-list lookups and built mobs for {@link SpawnCounters}.
 *
 * <p>Pure observation, {@code require = 0}; plain injections because MixinExtras isn't on the
 * unit-test classpath. Targets bytecode-verified against NeoForge 21.1.230.</p>
 */
@Mixin(NaturalSpawner.class)
public abstract class NaturalSpawnerCountMixin {

    @Inject(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
        at = @At("HEAD"), require = 0)
    private static void dungeonTrain$countAttempt(MobCategory category, ServerLevel level, ChunkAccess chunk, BlockPos pos,
                                                  NaturalSpawner.SpawnPredicate filter,
                                                  NaturalSpawner.AfterSpawnCallback callback, CallbackInfo ci) {
        SpawnCounters.count(Step.ATTEMPTS);
    }

    @Inject(method = "mobsAt", at = @At("HEAD"), require = 0)
    private static void dungeonTrain$countLookup(CallbackInfoReturnable<?> cir) {
        SpawnCounters.count(Step.LOOKUPS);
    }

    @Inject(method = "getMobForSpawn", at = @At("RETURN"), require = 0)
    private static void dungeonTrain$countBuilt(ServerLevel level, EntityType<?> type, CallbackInfoReturnable<Mob> cir) {
        if (cir.getReturnValue() != null) SpawnCounters.count(Step.BUILT);
    }
}
