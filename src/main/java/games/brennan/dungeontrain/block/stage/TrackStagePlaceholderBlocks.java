package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.block.stage.PlaceholderBlockSet.Placeholder;
import games.brennan.dungeontrain.editor.StageStore;
import games.brennan.dungeontrain.template.Stage;
import games.brennan.dungeontrain.template.StagePalette;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The <b>Track Stage placeholder blocks</b> ({@code trackstage_*}): the same 69-slot catalogue as the
 * Stage blocks ({@link StagePlaceholderBlocks}), for track, pillar, adjunct and tunnel templates. Each
 * resolves through the stage's own {@link Stage#trackPalette()}, baked by
 * {@code editor.TrackStagePaletteBaker} from the track-side templates linked to that stage.
 *
 * <p>A stage whose track palette is not baked yet resolves through its Stage palette, so an unbaked
 * stage still gets that stage's look rather than plain stone. The swap runs at every track-side write
 * (see {@code train.TrackStageResolution}); editor track plots stay unresolved so a save keeps the
 * placeholders.</p>
 */
public final class TrackStagePlaceholderBlocks {

    public static final String PREFIX = "trackstage_";

    /** The {@code trackstage_} set. */
    public static final PlaceholderBlockSet SET = new PlaceholderBlockSet(PREFIX,
        TrackStagePlaceholderBlocks::paletteOf);

    private TrackStagePlaceholderBlocks() {}

    /** A stage's track palette, its Stage palette while the track one is unbaked, else null. */
    private static StagePalette paletteOf(String stageId) {
        Optional<Stage> stage = StageStore.get(stageId.toLowerCase(Locale.ROOT));
        if (stage.isEmpty()) return null;
        return effectivePalette(stage.get());
    }

    /** What {@code stage}'s Track Stage blocks read: its track palette, else its Stage palette. */
    public static StagePalette effectivePalette(Stage stage) {
        if (stage == null) return StagePalette.DEFAULT;
        if (stage.trackPalette() != null) return stage.trackPalette();
        return stage.palette() != null ? stage.palette() : StagePalette.DEFAULT;
    }

    public static void register(DeferredRegister.Blocks blocks, DeferredRegister.Items items) {
        SET.register(blocks, items);
    }

    public static List<DeferredItem<BlockItem>> items() {
        return SET.items();
    }

    public static List<DeferredBlock<Block>> blocks() {
        return SET.blocks();
    }

    public static List<Placeholder> placeholders() {
        return SET.placeholders();
    }

    public static List<String> names() {
        return SET.names();
    }

    public static boolean isPlaceholder(Block block) {
        return SET.isPlaceholder(block);
    }

    public static boolean isPlaceholder(BlockState state) {
        return SET.isPlaceholder(state);
    }

    /** {@code state} as the real block of stage {@code stageId}'s track palette; non-members unchanged. */
    public static BlockState resolve(BlockState state, String stageId) {
        return SET.resolve(state, stageId);
    }

    public static StagePalette paletteFor(String stageId) {
        return SET.paletteFor(stageId);
    }
}
