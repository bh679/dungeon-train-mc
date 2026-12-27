package games.brennan.dungeontrain.train.memorial;

import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.SignItem;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RotationSegment;

/**
 * How a memorial's headstone stands. The template holds one block with a sign on its face and a head on top; some are
 * built taller from the same block, sign and head going up with it, and a few carry the sign on top and no head.
 *
 * @param height    blocks tall, 1 to 3
 * @param signOnTop the sign stands on the headstone, where the head would be
 */
record MemorialHeadstone(int height, boolean signOnTop) {

    static final float THREE_TALL = 0.03f;
    static final float TWO_TALL = 0.25f;
    static final float SIGN_ON_TOP = 0.10f;

    /** The one that {@code seed} always gives. */
    static MemorialHeadstone roll(long seed) {
        RandomSource random = RandomSource.create(HashCommon.mix(seed));
        float tall = random.nextFloat();
        return new MemorialHeadstone(tall < THREE_TALL ? 3 : tall < THREE_TALL + TWO_TALL ? 2 : 1, random.nextFloat() < SIGN_ON_TOP);
    }

    /** Build the headstone behind the wall sign at {@code sign} this way. One rearranged in the editor is left as it is. */
    void build(ServerLevel level, BlockPos sign, int flags) {
        BlockState signState = level.getBlockState(sign);
        if (!(signState.getBlock() instanceof WallSignBlock) || (height == 1 && !signOnTop)) return;
        Direction facing = signState.getValue(WallSignBlock.FACING);
        BlockPos stone = sign.relative(facing.getOpposite());
        BlockState stoneState = level.getBlockState(stone);
        BlockState above = level.getBlockState(stone.above());
        if (stoneState.isAir() || !(above.isAir() || above.getBlock() instanceof AbstractSkullBlock)) return;
        level.setBlock(sign, Blocks.AIR.defaultBlockState(), flags);
        level.setBlock(stone.above(), Blocks.AIR.defaultBlockState(), flags);
        for (int up = 1; up < height; up++) level.setBlock(stone.above(up), stoneState, flags);
        if (signOnTop) {
            level.setBlock(stone.above(height), standing(signState.getBlock(), facing), flags);
        } else {
            level.setBlock(sign.above(height - 1), signState, flags);
            level.setBlock(stone.above(height), above, flags);
        }
    }

    /** The standing kind of the wall sign {@code wall}, its front to {@code facing}. */
    static BlockState standing(Block wall, Direction facing) {
        Block sign = wall.asItem() instanceof SignItem item && item.getBlock() instanceof StandingSignBlock s ? s : Blocks.DARK_OAK_SIGN;
        return sign.defaultBlockState().setValue(StandingSignBlock.ROTATION, RotationSegment.convertToSegment(facing));
    }
}
