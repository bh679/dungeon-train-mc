package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.block.stage.PlaceholderBlockSet.Placeholder;
import games.brennan.dungeontrain.editor.TrackStageStore;
import games.brennan.dungeontrain.template.StagePalette;
import games.brennan.dungeontrain.template.TrackStage;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/**
 * The <b>Track Stage placeholder blocks</b> ({@code trackstage_*}): the same 69-slot catalogue as the
 * Stage blocks ({@link StagePlaceholderBlocks}), for track, pillar, adjunct and tunnel templates. They
 * resolve by {@link TrackStage} — the band the spot is in (Default, Nether, Deeper Dark), the same
 * split the track and tunnel templates change at — through that band's palette in
 * {@link TrackStageStore}, baked by {@code editor.TrackStagePaletteBaker}.
 *
 * <p>The swap runs at every track-side write (see {@code track.TrackStageResolution}); editor track
 * plots stay unresolved so a save keeps the placeholders.</p>
 */
public final class TrackStagePlaceholderBlocks {

    public static final String PREFIX = "trackstage_";

    /** The {@code trackstage_} set; its "stage id" is a {@link TrackStage} id. */
    public static final PlaceholderBlockSet SET = new PlaceholderBlockSet(PREFIX,
        id -> TrackStage.byId(id).map(TrackStageStore::paletteOf).orElse(null));

    private TrackStagePlaceholderBlocks() {}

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

    /** {@code state} as the real block of {@code stage}'s palette; non-members unchanged. */
    public static BlockState resolve(BlockState state, TrackStage stage) {
        return SET.resolve(state, paletteFor(stage));
    }

    public static StagePalette paletteFor(TrackStage stage) {
        return TrackStageStore.paletteOf(stage == null ? TrackStage.DEFAULT : stage);
    }
}
