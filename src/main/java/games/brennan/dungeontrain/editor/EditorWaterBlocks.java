package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.PlaceholderCollision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.BooleanSupplier;

/**
 * The editor's <b>Liquid blocks</b> setting (Settings → Liquid blocks | Half solid | Solid | Liquid):
 * while it is not Liquid, every liquid in the Train Editor world (water, lava, a mod's own) can be
 * stood on, pointed at, built against and broken like a block. That covers liquid an author placed
 * and liquid a block variant is showing, because the variant preview writes the real one into the
 * plot. It began as water only, which is why the names here and its config key say water.
 *
 * <p>The blocks stay ordinary liquid blocks: only the answers they give change, so nothing
 * about this can be saved into a template. A live train never sees it (the editor world is its own
 * dimension type), nor does a Test-the-Carriage copy, which has to behave as the train will.</p>
 *
 * <p>Client config, read as {@link games.brennan.dungeontrain.block.VariantPlaceholderBlock} reads
 * its own: in single player it is the server's answer too, and a dedicated server keeps normal
 * liquids. Asked by {@code LiquidBlockEditorSolidMixin} for every liquid block in the game, so the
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
     * How solid {@code state} at {@code pos} is. {@link PlaceholderCollision#AIR} means an
     * ordinary liquid, and is the answer for every other block and everywhere outside the editor's plots.
     */
    public static PlaceholderCollision modeAt(BlockState state, BlockGetter getter, BlockPos pos) {
        // Not a Level: the shape caches built at start-up, pathfinding regions, chunk meshing.
        if (!(getter instanceof Level level) || !VariantLiquids.isLiquid(state)) return PlaceholderCollision.AIR;
        PlaceholderCollision mode = ClientDisplayConfig.getWaterBlockCollision();
        if (mode == PlaceholderCollision.AIR || !EditorWorldLayout.isEditorWorld(level)) {
            return PlaceholderCollision.AIR;
        }
        return isInTest(level, pos) ? PlaceholderCollision.AIR : mode;
    }

    /** True when the liquid at {@code pos} acts as a block: it can be pointed at, built against and broken. */
    public static boolean isBlock(BlockState state, BlockGetter getter, BlockPos pos) {
        return modeAt(state, getter, pos) != PlaceholderCollision.AIR;
    }

    private static boolean isInTest(Level level, BlockPos pos) {
        return level instanceof ServerLevel serverLevel
            ? EditorSettingMode.isInTestCopy(serverLevel, pos)
            : clientInTest.getAsBoolean();
    }
}
