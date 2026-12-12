package games.brennan.dungeontrain.block.mail;

import com.mojang.serialization.MapCodec;
import games.brennan.dungeontrain.mail.MailboxDispense;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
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
 * when it goes. Empty, its slot closes ({@link #LIT} false) and it waits for more mail. Only its owner can
 * mine it (like obsidian); mined, it drops no block, and the letters it still holds go to the owner
 * ({@link MailboxDispense#spillOnMined}).
 *
 * <p>{@link #TRIGGERED}: the button is pressed in. {@link #LIT}: it holds mail (slot open, lamp lit).
 * {@link #FINISH}: copper, weathered or oxidized, picked at random for each new mailbox.</p>
 */
public class MailboxBlock extends HorizontalDirectionalBlock implements EntityBlock {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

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

    /** Where a mined mailbox stood: its dimension and plot position. */
    private record Spot(ResourceKey<Level> dimension, BlockPos pos) {}

    /**
     * Carriage blocks to put back once a mined mailbox has gone (server thread only). Filled in
     * {@link #playerWillDestroy} and used in {@link #destroy}, both in the same call; anything left (a break
     * that never finished) is dropped at the end of the tick ({@link #clearPutBack}).
     */
    private static final java.util.Map<Spot, BlockState> PUT_BACK = new java.util.HashMap<>();

    /**
     * Mined (only ever by its owner): no block comes out, the letters still inside go to the owner; the
     * carriage block it took the place of goes back ({@link #destroy}, once the mailbox is out of the way).
     */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level instanceof ServerLevel server) {
            MailboxDispense.spillOnMined(server, pos, state, player instanceof ServerPlayer sp ? sp : null);
            if (server.getBlockEntity(pos) instanceof MailboxBlockEntity be && !be.replaced().isAir()) {
                PUT_BACK.put(new Spot(server.dimension(), pos.immutable()), be.replaced());
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public void destroy(net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockState state) {
        super.destroy(level, pos, state);
        if (!(level instanceof Level l)) return;
        BlockState back = PUT_BACK.remove(new Spot(l.dimension(), pos));
        if (back != null && level.getBlockState(pos).isAir()) {
            level.setBlock(pos, back, Block.UPDATE_ALL);
            LOGGER.debug("[DT-Mailbox] mined mailbox at {}: put back {}", pos, back);
        }
    }

    /** End of a server tick: forget put-backs whose {@link #destroy} never came. */
    public static void clearPutBack() {
        if (!PUT_BACK.isEmpty()) PUT_BACK.clear();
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
