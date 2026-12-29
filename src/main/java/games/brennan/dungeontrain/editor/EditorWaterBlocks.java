package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.PlaceholderCollision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.BooleanSupplier;

/**
 * The editor's <b>Water blocks</b> setting (Settings → Water blocks | Half solid | Solid | Water):
 * while it is not Water, water in the Train Editor world can be stood on, pointed at, built against
 * and broken like a block. That covers water an author placed and water a block variant is showing,
 * because the variant preview writes real water into the plot.
 *
 * <p>The blocks stay ordinary {@code minecraft:water}: only the answers they give change, so nothing
 * about this can be saved into a template. A live train never sees it (the editor world is its own
 * dimension type), nor does a Test-the-Carriage copy, which has to behave as the train will.</p>
 *
 * <p>Client config, read as {@link games.brennan.dungeontrain.block.VariantPlaceholderBlock} reads
 * its own: in single player it is the server's answer too, and a dedicated server keeps normal
 * water. Asked by {@code LiquidBlockEditorSolidMixin} for every water block in the game, so the
 * cheapest checks come first.</p>
 */
public final class EditorWaterBlocks {

    /** Whether this client's player is in a test copy; set by the client, so no client class loads on a server. */
    private static volatile BooleanSupplier clientInTest = () -> false;

    private EditorWaterBlocks() {}

    /** Client setup: how to tell that this client's player is standing in a test copy. */
    public static void setClientTestCheck(BooleanSupplier check) {
        clientInTest = check;
    }

    /**
     * How solid {@code state} at {@code pos} is. {@link PlaceholderCollision#AIR} means ordinary
     * water, and is the answer for every other liquid and everywhere outside the editor's plots.
     */
    public static PlaceholderCollision modeAt(BlockState state, BlockGetter getter, BlockPos pos) {
        // Not a Level: the shape caches built at start-up, pathfinding regions, chunk meshing.
        if (!(getter instanceof Level level) || !state.is(Blocks.WATER)) return PlaceholderCollision.AIR;
        PlaceholderCollision mode = ClientDisplayConfig.getWaterBlockCollision();
        if (mode == PlaceholderCollision.AIR || !EditorWorldLayout.isEditorWorld(level)) {
            return PlaceholderCollision.AIR;
        }
        return isInTest(level, pos) ? PlaceholderCollision.AIR : mode;
    }

    /** True when the water at {@code pos} acts as a block: it can be pointed at, built against and broken. */
    public static boolean isBlock(BlockState state, BlockGetter getter, BlockPos pos) {
        return modeAt(state, getter, pos) != PlaceholderCollision.AIR;
    }

    private static boolean isInTest(Level level, BlockPos pos) {
        return level instanceof ServerLevel serverLevel
            ? EditorSettingMode.isInTestCopy(serverLevel, pos)
            : clientInTest.getAsBoolean();
    }
}
