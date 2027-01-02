package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.editor.SignVariants;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HangingSignItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SignItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.WoodType;

import java.util.function.Supplier;

/**
 * The Stage Sign and Stage Hanging Sign: vanilla signs (text, dye, glow ink, wax, placing) that become the
 * stage's own wood at generation. Each is one item and one palette slot over two blocks, floor or ceiling and
 * wall; a wall block resolves to the wall sign of whatever its slot resolves to ({@link #mountedLike}).
 *
 * <p>They share one {@link WoodType} of their own, so {@link SignVariants} sees the four as one wood and the
 * block-variant menu's mount, Auto and text options work on them.</p>
 */
public final class StageSigns {

    public static final String SIGN = "stage_sign";
    public static final String HANGING_SIGN = "stage_hanging_sign";

    /** Names the sign textures: {@code textures/entity/signs/[hanging/]stage.png}. */
    public static final WoodType WOOD_TYPE = WoodType.register(new WoodType("dungeontrain:stage", BlockSetType.OAK));

    /** Vanilla's sign stack size. */
    private static final int STACK_SIZE = 16;

    private StageSigns() {}

    /** True when placeholder {@code name} is one of the two signs. */
    static boolean isSignSlot(String name) {
        return name.equals(SIGN) || name.equals(HANGING_SIGN);
    }

    /** The wall block's registry name: {@code stage_wall_sign} / {@code stage_wall_hanging_sign}. */
    static String wallName(String slot) {
        return slot.equals(SIGN) ? "stage_wall_sign" : "stage_wall_hanging_sign";
    }

    static Supplier<Block> floorFactory() {
        return () -> new Standing(copyOf(Blocks.OAK_SIGN));
    }

    static Supplier<Block> ceilingFactory() {
        return () -> new Ceiling(copyOf(Blocks.OAK_HANGING_SIGN));
    }

    static Supplier<Block> wallFactory(String slot) {
        return slot.equals(SIGN)
            ? () -> new Wall(copyOf(Blocks.OAK_WALL_SIGN))
            : () -> new WallHanging(copyOf(Blocks.OAK_WALL_HANGING_SIGN));
    }

    static BlockItem item(String slot, Block block, Block wall) {
        Item.Properties properties = new Item.Properties().stacksTo(STACK_SIZE);
        return slot.equals(SIGN)
            ? new SignItem(properties, block, wall)
            : new HangingSignItem(block, wall, properties);
    }

    /**
     * {@code target} hung the way {@code state} is: the same wood's wall sign for a wall sign, and so on.
     * {@code target} unchanged when either is not a sign, or its wood has no such block.
     */
    public static Block mountedLike(BlockState state, Block target) {
        SignVariants.Mount mount = SignVariants.mountOf(state);
        if (mount == null) return target;
        Block sibling = SignVariants.sibling(target.defaultBlockState(), mount);
        return sibling == null ? target : sibling;
    }

    private static BlockBehaviour.Properties copyOf(Block base) {
        return BlockBehaviour.Properties.ofFullCopy(base).noLootTable();
    }

    /** The sign on a post. */
    static final class Standing extends StandingSignBlock {
        Standing(Properties properties) {
            super(WOOD_TYPE, properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new StageSignBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return createTickerHelper(type, ModBlockEntities.STAGE_SIGN.get(), SignBlockEntity::tick);
        }
    }

    /** The sign flat on a wall. */
    static final class Wall extends WallSignBlock {
        Wall(Properties properties) {
            super(WOOD_TYPE, properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new StageSignBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return createTickerHelper(type, ModBlockEntities.STAGE_SIGN.get(), SignBlockEntity::tick);
        }
    }

    /** The hanging sign under a block. */
    static final class Ceiling extends CeilingHangingSignBlock {
        Ceiling(Properties properties) {
            super(WOOD_TYPE, properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new StageHangingSignBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return createTickerHelper(type, ModBlockEntities.STAGE_HANGING_SIGN.get(), SignBlockEntity::tick);
        }
    }

    /** The hanging sign on a wall bracket. */
    static final class WallHanging extends WallHangingSignBlock {
        WallHanging(Properties properties) {
            super(WOOD_TYPE, properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new StageHangingSignBlockEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return createTickerHelper(type, ModBlockEntities.STAGE_HANGING_SIGN.get(), SignBlockEntity::tick);
        }
    }
}
