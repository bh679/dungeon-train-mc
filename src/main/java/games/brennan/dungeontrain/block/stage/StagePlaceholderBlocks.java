package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.block.stage.PlaceholderBlockSet.Placeholder;
import games.brennan.dungeontrain.block.stage.StageStoneFamily.StoneKind;
import games.brennan.dungeontrain.editor.StageBlockReplacer;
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



/**
 * The <b>stage placeholder blocks</b> — mod blocks a builder places in a carriage part / contents
 * template that are swapped for a real block of whichever {@link Stage} the carriage lands in at
 * generation time, so one build serves every stage.
 *
 * <p>Sixty-nine blocks: ten solid slots ({@code stage_block_1..10}, the stage's most-used full
 * cubes, looping when a stage has fewer), two stairs and two slab slots derived from the first two
 * solids, a button and a pressure plate, the fourteen-block wood set ({@code stage_log} …
 * {@code stage_leaves}) resolved through the stage's {@link StageWoodFamily}, and the
 * twenty-eight-block stone set ({@code stage_stone_<kind>[_stairs|_slab|_wall]} for the seven
 * {@link StoneKind}s) resolved through its {@link StageStoneFamily}, and six colour slots
 * ({@code stage_terracotta_<role>} / {@code stage_concrete_<role>} for the {@link #COLOUR_ROLES})
 * read straight from the stage's author-chosen colours, plus two stained glass, two stained glass
 * pane and one glazed terracotta slot in the stage's {@link StageAccentColour}s, the Stage Pedestal, and
 * the {@link #FURNITURE}: BetterNether / BetterEnd's chair, taburet and bar stool and VanillaBackport's shelf
 * in the stage's wood ({@link StageWoodFamily#furniture}, {@link StageWoodFamily#shelf}), and the two {@link #SIGNS}. Each placeholder
 * extends the matching vanilla base class so builders orient it normally and the block-state
 * properties carry over on swap via {@link StageBlockReplacer#transfer}.</p>
 *
 * <p>Which block each slot becomes is read from the stage's baked {@link StagePalette}
 * ({@code editor.StagePaletteBaker}); a stage with no palette, or no stage in scope, resolves through
 * {@link StagePalette#DEFAULT} so a placeholder never reaches a live world outside the editor. The
 * swap itself runs in {@code train.StagePlaceholderProcessor} (template stamps) and the three
 * variant-sidecar appliers (see {@link #resolve(BlockState, String)}).</p>
 *
 * <p>The catalogue itself lives in {@link PlaceholderBlockSet}; this class is the {@code stage_} set's
 * static face. The Track Stage set ({@code trackstage_*}, {@link TrackStagePlaceholderBlocks}) is the
 * same catalogue under its own prefix and its own per-stage palette.</p>
 */
public final class StagePlaceholderBlocks {

    /** The {@code stage_} set, resolved through each stage's {@link Stage#palette()}. */
    public static final PlaceholderBlockSet SET = new PlaceholderBlockSet("stage_",
        id -> StageStore.get(id.toLowerCase(Locale.ROOT)).map(Stage::palette).orElse(null), true);

    /** The Stage Pedestal's registry name: a BetterEnd pedestal of the stage's stone, holding one loot item. */
    public static final String PEDESTAL = "stage_pedestal";

    /** The furniture and shelf placeholders: carriage set only, after the pedestal (no Track Stage twins). */
    public static final List<String> FURNITURE = List.of("stage_chair", "stage_taburet", "stage_bar_stool", "stage_shelf");

    /** The sign placeholders: carriage set only, like the furniture. Each also has a wall block ({@link StageSigns}). */
    public static final List<String> SIGNS = List.of(StageSigns.SIGN, StageSigns.HANGING_SIGN);

    /** Colour-slot roles, in palette slot order (0 primary, 1 secondary, 2 background). */
    public static final List<String> COLOUR_ROLES = PlaceholderBlockSet.COLOUR_ROLES;

    /** Glass-slot roles: the accent colour, then the second accent. */
    public static final List<String> GLASS_ROLES = PlaceholderBlockSet.GLASS_ROLES;

    private StagePlaceholderBlocks() {}

    /** Register every placeholder block + block item on the mod's deferred registers. */
    public static void register(DeferredRegister.Blocks blocks, DeferredRegister.Items items) {
        SET.register(blocks, items);
    }

    /** Registered block items in slot order — the creative tab feed. */
    public static List<DeferredItem<BlockItem>> items() {
        return SET.items();
    }

    /** The registered Stage Pedestal block (its block-entity type's only block). */
    public static Block pedestalBlock() {
        for (DeferredBlock<Block> block : SET.blocks()) {
            if (block.getId().getPath().equals(PEDESTAL)) return block.get();
        }
        throw new IllegalStateException("Stage Pedestal is not registered");
    }

    /** Registered blocks in slot order. */
    public static List<DeferredBlock<Block>> blocks() {
        return SET.blocks();
    }

    /** The default state of the placeholder registered as {@code name}, or null. */
    public static BlockState defaultState(String name) {
        return SET.defaultState(name);
    }

    /** The catalogue in slot order — the Stage Palette panel's row feed. */
    public static List<Placeholder> placeholders() {
        return SET.placeholders();
    }

    /** What {@code p} becomes under {@code palette}: the user override when set, else the derived slot. */
    public static String effectiveTarget(Placeholder p, StagePalette palette) {
        return PlaceholderBlockSet.effectiveTarget(p, palette);
    }

    /** True when {@code p} only repeats an earlier slot under {@code palette} (looped list read). */
    public static boolean isRepeat(Placeholder p, StagePalette palette) {
        return PlaceholderBlockSet.isRepeat(p, palette);
    }

    /** All placeholder registry names (without namespace), slot order. */
    public static List<String> names() {
        return SET.names();
    }

    /** True when {@code block} is one of the stage placeholders. */
    public static boolean isPlaceholder(Block block) {
        return SET.isPlaceholder(block);
    }

    /** True when {@code state} is a stage placeholder. */
    public static boolean isPlaceholder(BlockState state) {
        return SET.isPlaceholder(state);
    }

    /**
     * The real block state {@code state} becomes in stage {@code stageId}, block-state properties
     * copied over ({@link StageBlockReplacer#transfer}). Non-placeholders come back unchanged; a null /
     * unknown / unbaked stage resolves through {@link StagePalette#DEFAULT}.
     */
    public static BlockState resolve(BlockState state, String stageId) {
        return SET.resolve(state, stageId);
    }

    /** {@link #resolve(BlockState, String)} against an explicit palette. */
    public static BlockState resolve(BlockState state, StagePalette palette) {
        return SET.resolve(state, palette);
    }

    /** The baked palette of {@code stageId}, or {@link StagePalette#DEFAULT}. */
    public static StagePalette paletteFor(String stageId) {
        return SET.paletteFor(stageId);
    }

    /** {@code stage_stone_<kind>}; the plain kind is {@code stage_stone} itself. */
    static String stoneName(StoneKind kind) {
        return SET.stoneName(kind);
    }
}
