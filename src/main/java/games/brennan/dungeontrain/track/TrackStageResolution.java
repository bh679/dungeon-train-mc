package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.template.TrackStage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Swaps Track Stage placeholder blocks ({@code trackstage_*}) — and carriage Stage blocks
 * ({@code stage_*}) found in a track piece — for the real blocks of the
 * {@link TrackStage} a track tile, pillar, adjunct or tunnel lands in: the band of the phase in the
 * {@link GateContext} the variant pick already reads, so a crossfade's halves resolve apart.
 *
 * <p>Applied only on the generation paths ({@code TrackGenerator}, {@code TunnelPlacer}); editor
 * track plots are stamped elsewhere and keep their placeholders, so a save never loses them.</p>
 */
public final class TrackStageResolution {

    private TrackStageResolution() {}

    /** The track stage for {@code ctx}'s phase; {@link TrackStage#DEFAULT} with no context. */
    public static TrackStage stageAt(@Nullable GateContext ctx) {
        return ctx == null ? TrackStage.DEFAULT : TrackStage.forPhase(ctx.phase());
    }

    /** {@code state} as {@code stage}'s block when it is a Track Stage placeholder; else unchanged. */
    public static BlockState resolve(@Nullable BlockState state, @Nullable TrackStage stage) {
        if (state == null) return null;
        // A variant row's "nothing" option (the empty-placeholder marker) is air in the world — as on
        // carriages (VariantPlaceholderAirProcessor) and tunnels (MultiBlockVariants) — never the marker.
        if (games.brennan.dungeontrain.editor.CarriageVariantBlocks.isEmptyPlaceholder(state)) {
            return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        }
        if (TrackStagePlaceholderBlocks.isPlaceholder(state)) return TrackStagePlaceholderBlocks.resolve(state, stage);
        // A carriage Stage block in a track piece has no carriage stage to resolve by. It resolves as
        // its Track Stage twin would, by the band's palette — rather than standing in the world as a
        // placeholder.
        if (games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.isPlaceholder(state)) {
            return games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.resolve(
                state, TrackStagePlaceholderBlocks.paletteFor(stage));
        }
        return state;
    }

    /** A template-stamp processor resolving Track Stage placeholders for {@code stage}. */
    public static StructureProcessor processor(@Nullable TrackStage stage) {
        return new Processor(stage);
    }

    /** Runtime-only (never serialised), like {@code train.StagePlaceholderProcessor}. */
    private static final class Processor extends StructureProcessor {

        private static final StructureProcessorType<Processor> TYPE =
            () -> com.mojang.serialization.MapCodec.unit(new Processor(null));

        private final TrackStage stage;

        Processor(TrackStage stage) {
            this.stage = stage;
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
            BlockState resolved = resolve(target.state(), stage);
            if (resolved == target.state()) return target;
            return new StructureTemplate.StructureBlockInfo(target.pos(), resolved, target.nbt());
        }

        @Override
        protected StructureProcessorType<?> getType() {
            return TYPE;
        }
    }
}
