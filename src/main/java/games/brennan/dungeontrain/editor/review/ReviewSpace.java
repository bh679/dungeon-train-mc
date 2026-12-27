package games.brennan.dungeontrain.editor.review;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Whether a panel would stand inside a block. The server asks it to pick a cell, the client to fit the panel there. */
public final class ReviewSpace {

    private ReviewSpace() {}

    /**
     * Whether no block's shape reaches into {@code box}, as {@code reader} meets the blocks: a skybox block
     * has a shape only for a player who can build.
     */
    public static boolean isFree(BlockGetter level, AABB box, Player reader) {
        CollisionContext context = CollisionContext.of(reader);
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;
            AABB local = box.move(-pos.getX(), -pos.getY(), -pos.getZ());
            if (state.getShape(level, pos, context).toAabbs().stream().anyMatch(local::intersects)) return false;
        }
        return true;
    }
}
