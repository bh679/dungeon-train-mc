package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.vista.TvBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The two buttons under a tribute room's TV, worked by {@code TributeTvClientEvents}: the middle one is
 * Next Screen on the picture, as a click on the TV would be, and the one to its right (as the viewer
 * faces the TV) brings the picture up fullscreen.
 *
 * <p>Stamped each time a room stands rather than saved in the template, so every player's saved room
 * gets them as well as the bare template. They sit on the front of the TV stand (the blocks under the
 * TV's bottom row), facing the way the TV does, and each only where its cell is free.</p>
 */
public final class TributeTvButton {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TributeTvButton() {}

    /** Whether {@code state} is the block the fullscreen button is made of. */
    public static boolean isFullscreenButton(BlockState state) {
        return state != null && state.is(Blocks.SPRUCE_BUTTON);
    }

    /** Whether {@code state} is the block the Next button is made of. */
    public static boolean isNextButton(BlockState state) {
        return state != null && state.is(Blocks.POLISHED_BLACKSTONE_BUTTON);
    }

    /** The cell the button stands in for a TV filling {@code screen} and facing {@code facing}; null for a vertical facing. */
    @Nullable
    public static BlockPos buttonCell(BoundingBox screen, Direction facing) {
        if (facing.getAxis().isVertical()) return null;
        boolean alongZ = facing.getAxis() == Direction.Axis.Z;
        // The front layer of the TV in the way it faces, the middle of its bottom row across.
        int front = alongZ ? (facing.getStepZ() > 0 ? screen.maxZ() : screen.minZ())
                           : (facing.getStepX() > 0 ? screen.maxX() : screen.minX());
        int middle = alongZ ? Math.floorDiv(screen.minX() + screen.maxX(), 2) : Math.floorDiv(screen.minZ() + screen.maxZ(), 2);
        BlockPos stand = alongZ ? new BlockPos(middle, screen.minY() - 1, front) : new BlockPos(front, screen.minY() - 1, middle);
        return stand.relative(facing);
    }

    /**
     * The cell the fullscreen button stands in: one to the viewer's right of {@link #buttonCell}. Null for
     * a vertical facing, and for a TV too narrow to have stand there.
     */
    @Nullable
    public static BlockPos fullscreenCell(BoundingBox screen, Direction facing) {
        BlockPos next = buttonCell(screen, facing);
        if (next == null) return null;
        BlockPos cell = next.relative(facing.getCounterClockWise());
        return screen.isInside(tvAbove(cell, facing)) ? cell : null;
    }

    /** A block of the TV the button at {@code button}, facing {@code facing}, sits under: back onto the stand, then up. */
    public static BlockPos tvAbove(BlockPos button, Direction facing) {
        return button.relative(facing.getOpposite()).above();
    }

    /** Whether {@code state} at {@code pos} is one of the two buttons, on a wall under a TV. */
    public static boolean isUnderTv(BlockGetter level, BlockPos pos, BlockState state) {
        return (isNextButton(state) || isFullscreenButton(state))
            && state.getValue(ButtonBlock.FACE) == AttachFace.WALL
            && TvBlocks.isTelevision(level.getBlockState(tvAbove(pos, state.getValue(ButtonBlock.FACING))));
    }

    /**
     * Put the buttons under the TV in {@code room}. Leaves alone a room with no TV; a button with no stand
     * behind it, or with something already in its cell, is left out, and one already there stays as it is.
     */
    public static void place(ServerLevel level, BoundingBox room) {
        TributeMainScreen.Screen screen = TributeMainScreen.find(level, room).orElse(null);
        if (screen == null) return;
        Direction facing = screen.facing();
        placeAt(level, buttonCell(screen.box(), facing), facing, Blocks.POLISHED_BLACKSTONE_BUTTON);
        placeAt(level, fullscreenCell(screen.box(), facing), facing, Blocks.SPRUCE_BUTTON);
    }

    private static void placeAt(ServerLevel level, @Nullable BlockPos cell, Direction facing, Block buttonBlock) {
        if (cell == null) return;
        BlockPos stand = cell.relative(facing.getOpposite());
        BlockState there = level.getBlockState(cell);
        if (there.is(buttonBlock)) return;
        if (level.getBlockState(stand).isAir() || !there.isAir()) {
            LOGGER.debug("[DungeonTrain] tribute room: no TV button at {} (stand {}, cell holds {})", cell, level.getBlockState(stand), there);
            return;
        }
        BlockState button = buttonBlock.defaultBlockState()
            .setValue(ButtonBlock.FACE, AttachFace.WALL)
            .setValue(ButtonBlock.FACING, facing);
        // No neighbour updates: the stand is a stair whose front is not a full face, and an update
        // would have the button check its support and drop.
        level.setBlock(cell, button, Block.UPDATE_CLIENTS);
    }
}
