package games.brennan.dungeontrain.trainperks.builder;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.CarriageFloorCells;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Breaks the blocks <b>Veinminer</b> ({@link Veinminer}) brings along when a sneaking player mines one.
 *
 * <p>The extras go through the player's own {@code gameMode.destroyBlock}, one break event each, so drops,
 * tool wear, protected rooms and drifting carriage edits treat them as blocks the player mined. They are
 * broken at the end of the tick, once the mined block is really gone.</p>
 *
 * <p>Never a train carriage's floor ({@link CarriageFloorCells}) and never a block that holds something (a
 * block entity): those come out one at a time, and are never part of another block's vein.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VeinminerEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Extras one player breaks in a tick; the rest of a bigger vein follows on the next ticks. */
    private static final int PER_TICK = 32;
    /** Extras per tick the miner hears and sees break: vanilla tells everyone but them. */
    private static final int EFFECTS_PER_TICK = 6;

    /** One mining's extras. {@code tool} is the item it was started with. */
    private record Vein(ServerLevel level, BlockPos mined, Block block, ItemStack tool, Deque<BlockPos> left) {}

    /** Server thread only. */
    private static final Map<UUID, Deque<Vein>> PENDING = new HashMap<>();
    /** True while the extras are breaking, so they start no veins of their own. */
    private static boolean breaking;

    private VeinminerEvents() {}

    /** Last in line, so a protected block has already been refused. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (breaking || event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getPlayer() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        if (!player.isShiftKeyDown() || player.isCreative() || player.isSpectator()) return;
        int extras = Veinminer.extraBlocks(Perks.rank(player, Veinminer.ID));
        if (extras <= 0) return;
        BlockPos mined = event.getPos().immutable();
        BlockState state = event.getState();
        if (state.isAir() || !canJoin(level, mined, state, state.getBlock())) return;
        List<BlockPos> vein = Veinminer.joined(mined, extras,
            cell -> level.isLoaded(cell) && canJoin(level, cell, level.getBlockState(cell), state.getBlock()));
        if (vein.isEmpty()) return;
        PENDING.computeIfAbsent(player.getUUID(), id -> new ArrayDeque<>())
            .add(new Vein(level, mined, state.getBlock(), player.getMainHandItem().copy(), new ArrayDeque<>(vein)));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        Iterator<Map.Entry<UUID, Deque<Vein>>> players = PENDING.entrySet().iterator();
        while (players.hasNext()) {
            Map.Entry<UUID, Deque<Vein>> entry = players.next();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null || breakSome(player, entry.getValue())) players.remove();
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PENDING.clear();
    }

    /** This tick's share of {@code player}'s veins; true when none are left. */
    private static boolean breakSome(ServerPlayer player, Deque<Vein> veins) {
        breaking = true;
        try {
            int broken = 0;
            while (!veins.isEmpty()) {
                Vein vein = veins.peek();
                while (!vein.left().isEmpty() && stillMining(player, vein)) {
                    if (broken >= PER_TICK) return false;
                    if (breakOne(player, vein, vein.left().poll(), broken < EFFECTS_PER_TICK)) broken++;
                }
                veins.poll();
            }
            return true;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Veinminer stopped a vein for {}", player.getGameProfile().getName(), e);
            return true;
        } finally {
            breaking = false;
        }
    }

    private static boolean breakOne(ServerPlayer player, Vein vein, BlockPos pos, boolean showIt) {
        ServerLevel level = vein.level();
        if (!level.isLoaded(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (!canJoin(level, pos, state, vein.block()) || !player.gameMode.destroyBlock(pos)) return false;
        if (showIt) {
            player.connection.send(new ClientboundLevelEventPacket(
                LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state), false));
        }
        return true;
    }

    /** The mined block went, and the player is still there with a tool that survives another block. */
    private static boolean stillMining(ServerPlayer player, Vein vein) {
        if (!player.isAlive() || player.serverLevel() != vein.level()) return false;
        if (vein.level().getBlockState(vein.mined()).is(vein.block())) return false;
        ItemStack held = player.getMainHandItem();
        return ItemStack.isSameItem(held, vein.tool()) && survivesAnother(held);
    }

    private static boolean survivesAnother(ItemStack held) {
        Tool tool = held.get(DataComponents.TOOL);
        if (tool == null || !held.isDamageableItem()) return true;
        return held.getMaxDamage() - held.getDamageValue() > tool.damagePerBlock();
    }

    private static boolean canJoin(ServerLevel level, BlockPos pos, BlockState state, Block block) {
        return state.is(block) && !state.hasBlockEntity() && !CarriageFloorCells.isFloor(level, pos);
    }
}
