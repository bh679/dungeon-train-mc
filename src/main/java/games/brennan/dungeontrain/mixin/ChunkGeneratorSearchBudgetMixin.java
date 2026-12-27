package games.brennan.dungeontrain.mixin;

import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.difficulty.StructureSearchBudget;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gives structure searches that run off the server thread a time limit ({@link StructureSearchBudget}).
 *
 * <p>Async Locator Refined runs these searches on background threads but holds {@code StructureCheck}'s lock for each
 * candidate, and the server thread waits on that same lock. A search that finds nothing in DT's world ran for 29 minutes
 * and kept the server stalling 1-9 s at a time. Once the limit is spent, {@code getStructureGeneratingAt} (which both
 * vanilla search loops call per candidate) answers "nothing here", so the rest of the loop is arithmetic only and the
 * search returns {@code null}. Searches on the server thread are left as vanilla runs them.</p>
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorSearchBudgetMixin {

    @Unique
    private static final Logger dungeontrain$LOGGER = LogUtils.getLogger();

    @Inject(method = "findNearestMapStructure", at = @At("HEAD"), require = 1)
    private void dungeontrain$beginSearchBudget(ServerLevel level, HolderSet<Structure> structures, BlockPos pos,
                                                int searchRadius, boolean skipKnownStructures,
                                                CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        if (level.getServer().isSameThread()) {
            StructureSearchBudget.end();
        } else {
            StructureSearchBudget.begin(Util.getMillis());
        }
    }

    @Inject(method = "getStructureGeneratingAt", at = @At("HEAD"), cancellable = true, require = 1)
    private static void dungeontrain$stopWhenBudgetSpent(Set<Holder<Structure>> structures, LevelReader level,
                                                         StructureManager structureManager, boolean skipKnownStructures,
                                                         StructurePlacement placement, ChunkPos chunkPos,
                                                         CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        if (StructureSearchBudget.isSpent(Util.getMillis())) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "findNearestMapStructure", at = @At("RETURN"), require = 1)
    private void dungeontrain$endSearchBudget(ServerLevel level, HolderSet<Structure> structures, BlockPos pos,
                                              int searchRadius, boolean skipKnownStructures,
                                              CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        if (StructureSearchBudget.wasCut()) {
            dungeontrain$LOGGER.info("[DungeonTrain] Structure search for {} near {} gave up after {} ms (background"
                            + " search time limit; keeps the server thread from waiting on it)",
                    dungeontrain$describe(structures), pos.toShortString(), StructureSearchBudget.SEARCH_BUDGET_MS);
        }
        StructureSearchBudget.end();
    }

    @Unique
    private static String dungeontrain$describe(HolderSet<Structure> structures) {
        return structures.stream()
                .map(holder -> holder.unwrapKey().map(key -> key.location().toString()).orElse("?"))
                .collect(Collectors.joining(",", "[", "]"));
    }
}
