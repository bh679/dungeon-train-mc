package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelRegionFile;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import games.brennan.dungeontrain.ship.sable.SableRegionIndex;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

/**
 * A chunk load in a region with no saved sub-levels does not open that region's file. Why, and the rule
 * that keeps saved trains from being missed, are on {@link SableRegionIndex}.
 *
 * <p>Saves are untouched: they still open, and create, the files they need.</p>
 *
 * <p>Every handler is {@code require = 0} and none is trusted on its own:
 * {@link games.brennan.dungeontrain.ship.sable.SableRegionShape} checks that the loaded Sable opens region
 * files only where these handlers are, and nothing is skipped unless it does. Bytecode-verified against
 * {@code sable-2.0.6+mc1.21.1}. <b>Re-verify on any {@code sable_version} bump</b>
 * ({@code SableRegionShapeTest} fails until you do).</p>
 */
@Mixin(value = SubLevelStorage.class, remap = false)
public abstract class SubLevelStorageEmptyRegionMixin {

    @Shadow
    @Final
    private Long2ObjectLinkedOpenHashMap<SubLevelRegionFile> regionCache;

    /** Null until the constructor has run, and for good if its handler did not apply. */
    @Unique
    private SableRegionIndex dungeontrain$regions;

    @Inject(method = "<init>", require = 0, at = @At("RETURN"))
    private void dungeontrain$indexRegions(Path folder, CallbackInfo ci) {
        dungeontrain$regions = SableRegionIndex.open(folder);
    }

    @Inject(method = "attemptLoadHoldingChunk", require = 0, at = @At("HEAD"), cancellable = true)
    private void dungeontrain$skipEmptyRegion(ChunkPos pos, CallbackInfoReturnable<SubLevelHoldingChunk> cir) {
        SableRegionIndex regions = dungeontrain$regions;
        if (regions == null || regions.mayHoldData(pos.getRegionX(), pos.getRegionZ())) return;
        SableRegionIndex.recordSkipped();
        cir.setReturnValue(null); // what Sable answers for a chunk its file has nothing for
    }

    @WrapOperation(method = "attemptLoadHoldingChunk", require = 0, at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/sublevel/storage/serialization/SubLevelStorage;getRegionFile(Lnet/minecraft/world/level/ChunkPos;)Ldev/ryanhcode/sable/sublevel/storage/region/SubLevelRegionFile;"))
    private SubLevelRegionFile dungeontrain$timeLookup(SubLevelStorage self, ChunkPos pos,
                                                       Operation<SubLevelRegionFile> original) {
        long start = System.nanoTime();
        try {
            return original.call(self, pos);
        } finally {
            SableRegionIndex.recordLookup(System.nanoTime() - start);
        }
    }

    /** HEAD, so that even an open that fails half way counts as one. */
    @Inject(method = "getRegionFile", require = 0, at = @At("HEAD"))
    private void dungeontrain$onRegionOpened(ChunkPos pos, CallbackInfoReturnable<SubLevelRegionFile> cir) {
        SableRegionIndex regions = dungeontrain$regions;
        if (regions != null) regions.onOpened(pos.getRegionX(), pos.getRegionZ());
    }

    /** The prune closes exactly the files that are empty now. */
    @Inject(method = "pruneCache", require = 0, at = @At("HEAD"))
    private void dungeontrain$onPrune(CallbackInfo ci) {
        SableRegionIndex regions = dungeontrain$regions;
        if (regions == null) return;
        regionCache.long2ObjectEntrySet().forEach(entry -> {
            if (entry.getValue().isEmpty()) regions.onEmpty(entry.getLongKey());
        });
    }
}
