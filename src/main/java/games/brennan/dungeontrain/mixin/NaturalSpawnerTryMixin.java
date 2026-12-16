package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.SpawnCounters;
import games.brennan.dungeontrain.perf.SpawnCounters.Step;
import games.brennan.dungeontrain.spawn.SealedSpawnStarts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ends a natural-spawn try that starts in sealed twin space ({@link SealedSpawnStarts}), and counts the
 * spawner's tries, spawn-list lookups and built mobs for {@link SpawnCounters}.
 *
 * <p>{@code require = 0}: without the early end the tries only cost time, because
 * {@code BasementSpawnGuard} still refuses their mobs. Plain injections because MixinExtras isn't on the
 * unit-test classpath. Targets bytecode-verified against NeoForge 21.1.230.</p>
 */
@Mixin(NaturalSpawner.class)
public abstract class NaturalSpawnerTryMixin {

    @Inject(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private static void dungeonTrain$startTry(MobCategory category, ServerLevel level, ChunkAccess chunk, BlockPos pos,
                                                  NaturalSpawner.SpawnPredicate filter,
                                                  NaturalSpawner.AfterSpawnCallback callback, CallbackInfo ci) {
        boolean sealed = SealedSpawnStarts.isSealed(level, pos);
        SpawnCounters.attempt(category == MobCategory.MONSTER, sealed);
        if (sealed && SealedSpawnStarts.ENABLED) ci.cancel();
    }

    @Inject(method = "mobsAt", at = @At("HEAD"), require = 0)
    private static void dungeonTrain$countLookup(ServerLevel level, StructureManager structures, ChunkGenerator generator,
                                                 MobCategory category, BlockPos pos, Holder<Biome> biome,
                                                 CallbackInfoReturnable<?> cir) {
        SpawnCounters.lookup(category == MobCategory.MONSTER);
    }

    @Inject(method = "getMobForSpawn", at = @At("RETURN"), require = 0)
    private static void dungeonTrain$countBuilt(ServerLevel level, EntityType<?> type, CallbackInfoReturnable<Mob> cir) {
        if (cir.getReturnValue() != null) SpawnCounters.count(Step.BUILT);
    }
}
