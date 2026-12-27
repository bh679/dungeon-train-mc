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

import java.util.List;

/**
 * How a memorial's headstone stands. The template holds one block with a sign on its face and a head on top; the rest
 * of the shape is built from the same block, sign and head going up with it. A few carry the sign on top and no head,
 * and so does every wall or fence, whose face is too thin to hang one on.
 */
record MemorialHeadstone(Shape shape, boolean signOnTop) {

    /** One block of a shape: {@code side} across the room from the middle, {@code up} from the ground. */
    record Part(int side, int up) {}

    /** The shapes, how often each comes, and which block the sign hangs on. */
    enum Shape {
        ONE(0.57f, 0, new Part(0, 0)),
        TWO(0.20f, 1, new Part(0, 0), new Part(0, 1)),
        THREE(0.03f, 2, new Part(0, 0), new Part(0, 1), new Part(0, 2)),
        T(0.10f, 1, new Part(0, 0), new Part(0, 1), new Part(-1, 1), new Part(1, 1)),
        CROSS(0.10f, 1, new Part(0, 0), new Part(0, 1), new Part(-1, 1), new Part(1, 1), new Part(0, 2));

        final float chance;
        final int signUp;
        final List<Part> parts;

        Shape(float chance, int signUp, Part... parts) {
            this.chance = chance;
            this.signUp = signUp;
            this.parts = List.of(parts);
        }

        int height() {
            return 1 + parts.stream().mapToInt(Part::up).max().orElse(0);
        }

        /** The shape at {@code at}, from 0 to 1, along all of their chances. */
        static Shape at(float at) {
            float left = at;
            for (Shape shape : values()) {
                left -= shape.chance;
                if (left < 0) return shape;
            }
            return ONE;
        }
    }

    static final float SIGN_ON_TOP = 0.10f;

    /** The one that {@code seed} always gives. */
    static MemorialHeadstone roll(long seed) {
        RandomSource random = RandomSource.create(HashCommon.mix(seed));
        return new MemorialHeadstone(Shape.at(random.nextFloat()), random.nextFloat() < SIGN_ON_TOP);
    }

    /** Build the headstone behind the wall sign at {@code sign} this way. One rearranged in the editor is left as it is. */
    void build(ServerLevel level, BlockPos sign, int flags) {
        BlockState signState = level.getBlockState(sign);
        if (!(signState.getBlock() instanceof WallSignBlock)) return;
        Direction facing = signState.getValue(WallSignBlock.FACING);
        BlockPos stone = sign.relative(facing.getOpposite());
        BlockState stoneState = level.getBlockState(stone);
        BlockState above = level.getBlockState(stone.above());
        if (stoneState.isAir() || !(above.isAir() || above.getBlock() instanceof AbstractSkullBlock)) return;
        level.setBlock(sign, Blocks.AIR.defaultBlockState(), flags);
        level.setBlock(stone.above(), Blocks.AIR.defaultBlockState(), flags);
        raise(level, stone, stoneState, facing.getClockWise(), flags);
        BlockPos top = stone.above(shape.height());
        if (signOnTop || !stoneState.isFaceSturdy(level, stone, facing)) {
            level.setBlock(top, standing(signState.getBlock(), facing), flags);
        } else {
            level.setBlock(sign.above(shape.signUp), signState, flags);
            level.setBlock(top, above, flags);
        }
    }

    private void raise(ServerLevel level, BlockPos stone, BlockState state, Direction side, int flags) {
        List<BlockPos> blocks = shape.parts.stream().map(p -> stone.relative(side, p.side()).above(p.up()))
            .filter(pos -> pos.equals(stone) || level.getBlockState(pos).isAir()).toList();
        blocks.forEach(pos -> level.setBlock(pos, state, flags));
        // Walls and fences only join up once the whole shape stands.
        blocks.forEach(pos -> level.setBlock(pos, Block.updateFromNeighbourShapes(level.getBlockState(pos), level, pos), flags));
    }

    /** The standing kind of the wall sign {@code wall}, its front to {@code facing}. */
    static BlockState standing(Block wall, Direction facing) {
        Block sign = wall.asItem() instanceof SignItem item && item.getBlock() instanceof StandingSignBlock s ? s : Blocks.DARK_OAK_SIGN;
        return sign.defaultBlockState().setValue(StandingSignBlock.ROTATION, RotationSegment.convertToSegment(facing));
    }
}
