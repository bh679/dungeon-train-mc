package games.brennan.dungeontrain.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.block.tribute.TributeChestBlock;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitService;
import games.brennan.dungeontrain.portal.tribute.TributeTvButton;
import games.brennan.dungeontrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Puts the Tribute Chest in a tribute room each time the room stands, as {@link TributeTvButton} does the
 * TV's button, so every player's saved room has one. It goes beside the room's Ender Chest, on the first
 * free floor cell at its side, facing the same way; with no Ender Chest, or none with room beside it, it goes
 * on a free cell beside the TV's button. A room that already holds one keeps it.
 */
public final class TributeChestPlacement {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TributeChestPlacement() {}

    public static void place(ServerLevel level, BoundingBox room) {
        List<BlockPos> enderChests = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(room.minX(), room.minY(), room.minZ(), room.maxX(), room.maxY(), room.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (state.is(ModBlocks.TRIBUTE_CHEST.get())) return;
            if (state.is(Blocks.ENDER_CHEST)) enderChests.add(pos.immutable());
        }
        for (BlockPos ender : enderChests) {
            Direction facing = level.getBlockState(ender).getValue(EnderChestBlock.FACING);
            if (tryAt(level, room, facing, ender.relative(facing.getClockWise()), ender.relative(facing.getCounterClockWise()),
                    ender.relative(facing.getOpposite()), ender.relative(facing))) {
                return;
            }
        }
        if (!besideTvButton(level, room)) {
            LOGGER.debug("[DungeonTrain] tribute room: no free cell for the Tribute Chest in {}", room);
        }
    }

    private static boolean besideTvButton(ServerLevel level, BoundingBox room) {
        List<BlockPos> screen = new ArrayList<>();
        Direction facing = TributeRoomVisitService.screenBlocks(level, room, screen);
        if (screen.isEmpty()) return false;
        BlockPos button = TributeTvButton.buttonCell(TributeRoomVisitService.boxOf(screen), facing);
        if (button == null) return false;
        return tryAt(level, room, facing, button.relative(facing.getClockWise(), 2),
            button.relative(facing.getCounterClockWise(), 2), button.relative(facing, 2));
    }

    private static boolean tryAt(ServerLevel level, BoundingBox room, Direction facing, BlockPos... cells) {
        for (BlockPos cell : cells) {
            if (!fits(level, room, cell)) continue;
            BlockState chest = ModBlocks.TRIBUTE_CHEST.get().defaultBlockState().setValue(TributeChestBlock.FACING, facing);
            level.setBlock(cell, chest, Block.UPDATE_CLIENTS);
            return true;
        }
        return false;
    }

    /** Inside the room, empty, and standing on a full top face. */
    private static boolean fits(ServerLevel level, BoundingBox room, @Nullable BlockPos cell) {
        if (cell == null || !room.isInside(cell)) return false;
        BlockPos below = cell.below();
        return level.getBlockState(cell).isAir() && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }
}
