package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.template.StageResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Swaps Track Stage placeholder blocks ({@code trackstage_*}) for the real blocks of the stage a
 * track tile, pillar, adjunct or tunnel lands in. The stage is the one carriages use for the same
 * spot: {@link StageResolver} over the {@link GateContext} the variant pick already reads.
 *
 * <p>Applied only on the generation paths ({@code TrackGenerator}, {@code TunnelPlacer}); editor
 * track plots are stamped elsewhere and keep their placeholders, so a save never loses them.</p>
 */
public final class TrackStageResolution {

    private TrackStageResolution() {}

    /** The stage for {@code ctx}, or null (no stage covers it ⇒ default palette). Silent. */
    @Nullable
    public static String stageAt(@Nullable GateContext ctx) {
        return StageResolver.stageIdQuiet(ctx);
    }

    /** {@code state} as stage {@code stageId}'s block when it is a Track Stage placeholder; else unchanged. */
    public static BlockState resolve(@Nullable BlockState state, @Nullable String stageId) {
        if (state == null || !TrackStagePlaceholderBlocks.isPlaceholder(state)) return state;
        return TrackStagePlaceholderBlocks.resolve(state, stageId);
    }

    /** A template-stamp processor resolving Track Stage placeholders for {@code stageId}. */
    public static StructureProcessor processor(@Nullable String stageId) {
        return new Processor(stageId);
    }

    /** Runtime-only (never serialised), like {@code train.StagePlaceholderProcessor}. */
    private static final class Processor extends StructureProcessor {

        private static final StructureProcessorType<Processor> TYPE =
            () -> com.mojang.serialization.MapCodec.unit(new Processor(null));

        private final String stageId;

        Processor(String stageId) {
            this.stageId = stageId;
        }

        @Override
        @Nullable
        public StructureTemplate.StructureBlockInfo processBlock(
            LevelReader world, BlockPos offset, BlockPos pivot,
            StructureTemplate.StructureBlockInfo source,
            StructureTemplate.StructureBlockInfo target,
            StructurePlaceSettings settings
        ) {
            if (target == null) return null;
            BlockState resolved = resolve(target.state(), stageId);
            if (resolved == target.state()) return target;
            return new StructureTemplate.StructureBlockInfo(target.pos(), resolved, target.nbt());
        }

        @Override
        protected StructureProcessorType<?> getType() {
            return TYPE;
        }
    }
}
