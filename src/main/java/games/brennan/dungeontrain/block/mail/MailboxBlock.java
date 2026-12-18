package games.brennan.dungeontrain.block.mail;

import com.mojang.serialization.MapCodec;
import games.brennan.dungeontrain.mail.MailboxDispense;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The mailbox: a dispenser-shaped cube the train puts in a carriage for a player who has mail
 * ({@link games.brennan.dungeontrain.mail.MailboxDelivery}). It cannot be opened, has no inventory and gives
 * nothing to hoppers or comparators: right-clicking it presses its button, which dispenses one letter (three
 * quick presses dispense them all), straight into the owner's inventory when they stand in front of it.
 * See {@link MailboxDispense}. No item, no loot. It stands in place of a carriage block, which goes back
 * when the train takes it away. Empty, its slot closes ({@link #LIT} false) and it waits for more mail. Only
 * its owner can mine it (like obsidian); mined, it drops no block, leaves a hole (the carriage block does not
 * come back), and the letters it still holds go to the owner ({@link MailboxDispense#spillOnMined}).
 *
 * <p>{@link #TRIGGERED}: the button is pressed in. {@link #LIT}: it holds mail (slot open, lamp lit).
 * {@link #FINISH}: copper, weathered or oxidized, picked at random for each new mailbox.</p>
 */
public class MailboxBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final MapCodec<MailboxBlock> CODEC = simpleCodec(MailboxBlock::new);
    public static final BooleanProperty TRIGGERED = BlockStateProperties.TRIGGERED;
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** Its copper look, rolled when it is placed ({@link MailboxFinish#random}). */
    public static final EnumProperty<MailboxFinish> FINISH = EnumProperty.create("finish", MailboxFinish.class);

    public MailboxBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
            .setValue(FACING, Direction.NORTH).setValue(TRIGGERED, false).setValue(LIT, true)
            .setValue(FINISH, MailboxFinish.COPPER));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TRIGGERED, LIT, FINISH);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
            MailboxDispense.press(server, pos, state, sp);
        }
        return InteractionResult.CONSUME;
    }

    /**
     * Mined (only ever by its owner): no block comes out and the letters still inside go to the owner. It
     * leaves a hole, like any mined block: the carriage block it took the place of does not come back.
     */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level instanceof ServerLevel server) {
            MailboxDispense.spillOnMined(server, pos, state, player instanceof ServerPlayer sp ? sp : null);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos from,
                                   boolean moving) {
        if (level instanceof ServerLevel server) {
            MailboxDispense.redstone(server, pos, state, server.hasNeighborSignal(pos));
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        MailboxDispense.scheduledTick(level, pos, state);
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
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MailboxBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlockEntities.MAILBOX.get()) return null;
        return (l, pos, st, be) -> MailboxBlockEntity.serverTick(l, pos, st, (MailboxBlockEntity) be);
    }
}
