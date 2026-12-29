package games.brennan.dungeontrain.block.tribute;

import com.mojang.serialization.MapCodec;
import games.brennan.dungeontrain.event.AchievementEvents;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlock;
import games.brennan.dungeontrain.tribute.TributeChestAccess;
import games.brennan.dungeontrain.tribute.TributeChestContents;
import games.brennan.dungeontrain.tribute.TributeChestMenu;
import games.brennan.dungeontrain.tribute.TributeChests;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Optional;

/**
 * The Tribute Chest: stands in its owner's tribute room ({@code tribute.TributeRoomChests}) and opens
 * their own chest, stored outside the world ({@code tribute.TributeChestStore}), so what is put in it
 * carries from one life to the next. It holds nothing itself and has no block entity: on someone else's
 * train it is only a chest they can't open. Can't be broken.
 */
public class TributeChestBlock extends HorizontalDirectionalBlock {

    public static final MapCodec<TributeChestBlock> CODEC = simpleCodec(TributeChestBlock::new);
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 14, 15);

    /** The chest screen's title key; the client matches it to add the help button ({@code client.TributeChestHelpEvents}). */
    public static final String TITLE = "container.dungeontrain.tribute_chest";
    static final String NOT_YOURS = "chat.dungeontrain.tribute_chest.not_yours";
    static final String RUN_ONLY = "chat.dungeontrain.tribute_chest.run_only";
    static final String DEPOSIT_ONLY = "chat.dungeontrain.tribute_chest.deposit_only";
    static final String LOOK_ONLY = "chat.dungeontrain.tribute_chest.look_only";

    public TributeChestBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!(level instanceof ServerLevel server) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        Optional<TributeChestMenu.Mode> mode = TributeChestAccess.modeFor(server, sp, pos);
        if (mode.isEmpty()) {
            sp.displayClientMessage(Component.translatable(NOT_YOURS).withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }
        String key = TributeRoomKeys.keyFor(server, sp);
        TributeChestMenu.Mode m = mode.get();
        TributeChestContents contents = TributeChests.tryLoad(sp.getUUID(), key, sp.registryAccess());
        if (contents == null) {
            // Its file can't be read right now. Opened empty, the next change would store the emptiness.
            sp.displayClientMessage(Component.translatable(DungeonChestBlock.UNREADABLE).withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }
        AchievementEvents.markStashOpened(sp);
        sp.openMenu(new SimpleMenuProvider((id, inventory, p) -> TributeChestMenu.open(id, sp, key, m, pos, contents),
            Component.translatable(TITLE)));
        if (m == TributeChestMenu.Mode.RUN) {
            sp.displayClientMessage(Component.translatable(RUN_ONLY).withStyle(ChatFormatting.GRAY), true);
        } else if (m == TributeChestMenu.Mode.DEPOSIT) {
            sp.displayClientMessage(Component.translatable(DEPOSIT_ONLY).withStyle(ChatFormatting.GRAY), true);
        } else if (m == TributeChestMenu.Mode.LOOK) {
            sp.displayClientMessage(Component.translatable(LOOK_ONLY).withStyle(ChatFormatting.GRAY), true);
        }
        return InteractionResult.CONSUME;
    }
}
