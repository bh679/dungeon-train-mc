package games.brennan.dungeontrain.editor;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The worldgen form of {@link ConnectPass}: track-side pieces (platforms, stairs, tunnels, tiles,
 * pillars) are written into a generating region, not a live level, and their fence / wall rows still
 * join (Auto) or keep their picked arms (Lock) once every cell of the stamp is in.
 */
final class ConnectPassWorldgenTest {

    /** A block map behind just enough of {@link LevelAccessor} for a wall's shape update. */
    private static LevelAccessor level(Map<BlockPos, BlockState> blocks) {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(),
            new Class<?>[] {LevelAccessor.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getBlockState" -> blocks.getOrDefault((BlockPos) args[0], Blocks.AIR.defaultBlockState());
                case "getFluidState" -> Fluids.EMPTY.defaultFluidState();
                case "setBlock" -> {
                    blocks.put(((BlockPos) args[0]).immutable(), (BlockState) args[1]);
                    yield true;
                }
                case "isClientSide" -> false;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "test level";
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    private static BlockState bareWall() {
        return Blocks.STONE_BRICK_WALL.defaultBlockState()
            .setValue(BlockStateProperties.NORTH_WALL, WallSide.NONE)
            .setValue(BlockStateProperties.EAST_WALL, WallSide.NONE)
            .setValue(BlockStateProperties.SOUTH_WALL, WallSide.NONE)
            .setValue(BlockStateProperties.WEST_WALL, WallSide.NONE);
    }

    @Test
    @DisplayName("Auto: a wall placed with no arms joins the solid block beside it once the scope closes")
    void autoJoinsNeighbour() {
        // A full block, not a second wall: wall-to-wall joins go through the #walls block tag, which a
        // unit test has no data pack to fill. A sturdy face joins without any tag.
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        LevelAccessor level = level(blocks);
        BlockPos a = new BlockPos(0, 64, 0);
        blocks.put(a, bareWall());
        blocks.put(a.east(), Blocks.STONE_BRICKS.defaultBlockState());
        try (ConnectPass.Scope s = ConnectPass.open()) {
            ConnectPass.note(level, a, VariantConnect.Mode.AUTO, bareWall());
        }
        assertNotEquals(WallSide.NONE, blocks.get(a).getValue(BlockStateProperties.EAST_WALL));
        assertEquals(WallSide.NONE, blocks.get(a).getValue(BlockStateProperties.WEST_WALL));
    }

    @Test
    @DisplayName("Lock: the arms the author picked are the ones placed, whatever the neighbours")
    void lockKeepsPickedArms() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        LevelAccessor level = level(blocks);
        BlockPos a = new BlockPos(0, 64, 0);
        BlockState picked = bareWall()
            .setValue(BlockStateProperties.NORTH_WALL, WallSide.LOW)
            .setValue(BlockStateProperties.SOUTH_WALL, WallSide.LOW);
        // Something since re-derived it with an east arm (a neighbour written later in the stamp).
        blocks.put(a, picked.setValue(BlockStateProperties.EAST_WALL, WallSide.LOW)
            .setValue(BlockStateProperties.NORTH_WALL, WallSide.NONE));
        blocks.put(a.east(), bareWall());
        try (ConnectPass.Scope s = ConnectPass.open()) {
            ConnectPass.note(level, a, VariantConnect.Mode.LOCK, picked);
        }
        BlockState now = blocks.get(a);
        assertEquals(WallSide.LOW, now.getValue(BlockStateProperties.NORTH_WALL));
        assertEquals(WallSide.LOW, now.getValue(BlockStateProperties.SOUTH_WALL));
        assertEquals(WallSide.NONE, now.getValue(BlockStateProperties.EAST_WALL));
        assertEquals(WallSide.NONE, now.getValue(BlockStateProperties.WEST_WALL));
    }

    @Test
    @DisplayName("Default does nothing")
    void defaultIgnored() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        LevelAccessor level = level(blocks);
        BlockPos a = new BlockPos(0, 64, 0);
        blocks.put(a, bareWall());
        blocks.put(a.east(), bareWall());
        ConnectPass.note(level, a, VariantConnect.Mode.DEFAULT, bareWall());
        assertEquals(bareWall(), blocks.get(a));
    }
}
