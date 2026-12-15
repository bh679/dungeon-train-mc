package games.brennan.dungeontrain.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A block picked up from one cell of a tribute room and put down in another as it was, with whatever it
 * holds. A door, tall plant or bed goes whole; half of a double chest leaves as a single chest with its
 * own half of the items, and the half left behind becomes one too. Nothing is dropped and no neighbour
 * is told, so nothing around it pops off.
 */
final class TributeRoomBlockMove {

    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record Part(BlockPos from, BlockState state, @Nullable CompoundTag data) {}

    private final List<Part> parts;

    private TributeRoomBlockMove(List<Part> parts) {
        this.parts = List.copyOf(parts);
    }

    /** The block at {@code pos} with its other half, if it has one. Reads only. */
    static TributeRoomBlockMove of(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockPos other = otherHalf(state, pos);
        List<BlockPos> cells = new ArrayList<>(List.of(pos));
        if (other != null && level.getBlockState(other).is(state.getBlock())) {
            // A lower half first: it is the one that needs the floor.
            cells.add(other.getY() < pos.getY() ? 0 : 1, other);
        }
        return new TributeRoomBlockMove(cells.stream().map(p -> {
            BlockEntity be = level.getBlockEntity(p);
            return new Part(p, level.getBlockState(p), be == null ? null : be.saveWithFullMetadata(level.registryAccess()));
        }).toList());
    }

    @Nullable
    private static BlockPos otherHalf(BlockState state, BlockPos pos) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
        }
        return state.getBlock() instanceof BedBlock ? pos.relative(BedBlock.getConnectedDirection(state)) : null;
    }

    /** The state of the first block, the one the others are measured from. */
    BlockState state() {
        return parts.getFirst().state();
    }

    List<Vec3i> shape() {
        BlockPos first = parts.getFirst().from();
        return parts.stream().<Vec3i>map(p -> p.from().subtract(first)).toList();
    }

    /** Put it down with its first block at {@code to}; every cell it came from is left empty. */
    void to(ServerLevel level, BlockPos to) {
        for (Part part : parts) lift(level, part);
        BlockPos first = parts.getFirst().from();
        for (Part part : parts) {
            BlockPos pos = to.offset(part.from().subtract(first));
            BlockState state = part.state().hasProperty(ChestBlock.TYPE)
                ? part.state().setValue(ChestBlock.TYPE, ChestType.SINGLE) : part.state();
            level.setBlock(pos, state, FLAGS);
            BlockEntity be = part.data() == null ? null : level.getBlockEntity(pos);
            if (be == null) continue;
            be.loadWithComponents(part.data(), level.registryAccess());
            be.setChanged();
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
    }

    private static void lift(ServerLevel level, Part part) {
        BlockState state = part.state();
        if (state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = part.from().relative(ChestBlock.getConnectedDirection(state));
            BlockState half = level.getBlockState(other);
            if (half.is(state.getBlock())) level.setBlock(other, half.setValue(ChestBlock.TYPE, ChestType.SINGLE), FLAGS);
        }
        // First, or a container spills what it holds as its block goes.
        level.removeBlockEntity(part.from());
        level.setBlock(part.from(), Blocks.AIR.defaultBlockState(), FLAGS);
    }
}
