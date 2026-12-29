package games.brennan.dungeontrain.block.dungeonchest;

import com.mojang.serialization.MapCodec;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.event.AchievementEvents;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.AbstractChestBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoubleBlockCombiner;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Dungeon Chest: a single chest that opens on the player's own gear, the same in every Dungeon
 * Chest of every life (see {@link DungeonChestStore}). Placed only in templates; it has no recipe, no
 * drop, and survival can't mine it or blow it up.
 *
 * <p>Shaped and drawn like vanilla's Ender Chest (an {@link AbstractChestBlock} that never pairs into
 * a double chest), so vanilla's chest renderer draws it with its own texture.</p>
 */
public class DungeonChestBlock extends AbstractChestBlock<DungeonChestBlockEntity> implements SimpleWaterloggedBlock {

    public static final MapCodec<DungeonChestBlock> CODEC = simpleCodec(DungeonChestBlock::new);
    /** The same property vanilla chests use, which the chest renderer reads. */
    /** Said over the hotbar when a kept chest's file can't be read right now, in place of opening it. */
    public static final String UNREADABLE = "chat.dungeontrain.kept_chest.unreadable";

    public static final DirectionProperty FACING = ChestBlock.FACING;
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape SHAPE = Block.box(1.0, 0.0, 1.0, 15.0, 14.0, 15.0);

    public DungeonChestBlock(Properties properties) {
        super(properties, ModBlockEntities.DUNGEON_CHEST::get);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(WATERLOGGED, false));
    }

    @Override
    protected MapCodec<? extends AbstractChestBlock<DungeonChestBlockEntity>> codec() {
        return CODEC;
    }

    @Override
    public DoubleBlockCombiner.NeighborCombineResult<? extends ChestBlockEntity> combine(
            BlockState state, Level level, BlockPos pos, boolean ignoreBlocked) {
        return DoubleBlockCombiner.Combiner::acceptNone;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        FluidState fluid = context.getLevel().getFluidState(context.getClickedPos());
        return defaultBlockState()
            .setValue(FACING, context.getHorizontalDirection().getOpposite())
            .setValue(WATERLOGGED, fluid.getType() == Fluids.WATER);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof DungeonChestBlockEntity chest)) return InteractionResult.PASS;
        // A perk feature: where perks are off it never opens (carriages stamp an Ender Chest instead,
        // DungeonChestPerks), so nothing reaches the store outside perks.
        if (!PerksGate.isOn(player)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer && !serverPlayer.isSpectator()) {
            open(serverPlayer, chest);
        }
        return InteractionResult.CONSUME;
    }

    private static void open(ServerPlayer player, DungeonChestBlockEntity chest) {
        String profile = DungeonChestStore.profileKey(player);
        DungeonChestStore.Chest kept = DungeonChestStore.DEFAULT.tryLoad(player.getUUID(), profile, player.registryAccess());
        if (kept == null) {
            // Its file can't be read right now. Opened empty, closing it would store the emptiness.
            player.displayClientMessage(Component.translatable(UNREADABLE).withStyle(ChatFormatting.GRAY), true);
            return;
        }
        // Counts as opening a chest, in vanilla's statistics as in DT's own chest counts (AchievementEvents).
        player.awardStat(Stats.OPEN_CHEST);
        AchievementEvents.markStashOpened(player);
        player.openMenu(new SimpleMenuProvider(
            (id, inventory, p) -> DungeonChestMenu.server(id, inventory, chest, profile, kept),
            Component.translatable("container.dungeontrain.dungeon_chest")));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DungeonChestBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide
            ? createTickerHelper(type, ModBlockEntities.DUNGEON_CHEST.get(), DungeonChestBlockEntity::lidAnimateTick)
            : null;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof DungeonChestBlockEntity chest) chest.recheckOpen();
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, WATERLOGGED);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbour,
                                     LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, direction, neighbour, level, pos, neighbourPos);
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
