package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.portal.tribute.TributeRoomStore.Landed;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * BetterEnd pedestals in a tribute room standing on the train. The owner may put an item on an empty one,
 * and take back what they put there this run; an item from an earlier life stays, so a room never carries
 * items from one run into the next.
 *
 * <p><b>No item may ever be copied.</b> The room is a file of its own, so the game being killed between two saves
 * must not leave an item both on the pedestal and with the player. Dungeon Train therefore moves the item itself,
 * one side on disk before the other ({@link #put}, {@link #take}); a kill in between loses it instead.</p>
 */
public final class TributeRoomPedestals {

    private TributeRoomPedestals() {}

    /** The one-item storage of a real pedestal at {@code pos}, or null. The editor's placeholder does nothing on a click. */
    @Nullable
    private static Container at(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!ContainerContentsRoller.isEndPedestal(state) || ContainerContentsRoller.isStagePedestal(state)) return null;
        return level.getBlockEntity(pos) instanceof Container container ? container : null;
    }

    /** Whether {@code pos} is a pedestal with an item on it. */
    public static boolean holdsItem(ServerLevel level, BlockPos pos) {
        Container pedestal = at(level, pos);
        return pedestal != null && !pedestal.isEmpty();
    }

    /** The rule for a click on a pedestal in a live room. Pure. */
    static boolean useAllowed(boolean isOwner, boolean empty, boolean holdingItem, boolean holdingApple, boolean putThereThisRun) {
        if (!isOwner) return false;
        return empty ? holdingItem && !holdingApple : putThereThisRun;
    }

    /** Whether {@code player}, holding {@code held}, may use the pedestal at {@code pos}; false when it is no pedestal. */
    public static boolean mayUse(ServerLevel level, ServerPlayer player, @Nullable TributeRoomRegistry.Standing standing,
                                 BlockPos pos, ItemStack held) {
        Container pedestal = at(level, pos);
        if (pedestal == null || standing == null || !player.isAlive()) return false;
        return useAllowed(TributeRoomLiveEdits.isOwner(level, player, standing), pedestal.isEmpty(), !held.isEmpty(),
            CosmicAppleHoldings.holdsApple(held), TributeRoomLiveEdits.itemPutByOwner(standing, pos));
    }

    /** Whether a click at {@code pos} tries to put a Cosmic Apple on an empty pedestal. */
    public static boolean offersApple(ServerLevel level, BlockPos pos, ItemStack held) {
        Container pedestal = at(level, pos);
        return pedestal != null && pedestal.isEmpty() && CosmicAppleHoldings.holdsApple(held);
    }

    /**
     * The owner's click on a pedestal {@link #mayUse} allowed: put one item of {@code hand} on it, or take theirs back.
     * Everything is on disk when this returns.
     */
    public static void use(ServerLevel level, ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos, InteractionHand hand) {
        Container pedestal = at(level, pos);
        if (pedestal == null) return;
        boolean done = pedestal.isEmpty() ? putFrom(player, standing, pos, hand, pedestal) : takeFrom(player, standing, pos, pedestal);
        if (done) return;
        // The client moved the item already.
        player.inventoryMenu.sendAllDataToRemote();
        resend(level, player, pos);
    }

    private static boolean putFrom(ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos, InteractionHand hand, Container pedestal) {
        ItemStack one = player.getItemInHand(hand).split(1);
        if (one.isEmpty()) return false;
        pedestal.setItem(0, one.copy());
        TributeRoomLiveEdits.markItem(player, standing, pos, true);
        boolean kept = put(() -> MarketSave.now(player), () -> TributeRoomLiveEdits.saveCell(player, standing, pos));
        if (kept) {
            games.brennan.dungeontrain.loot.VaultFindMoves.onRoomPedestal(player, one);
            return true;
        }
        pedestal.clearContent();
        TributeRoomLiveEdits.markItem(player, standing, pos, false);
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) player.setItemInHand(hand, one);
        else held.grow(1);
        MarketSave.now(player);
        return false;
    }

    private static boolean takeFrom(ServerPlayer player, TributeRoomRegistry.Standing standing, BlockPos pos, Container pedestal) {
        ItemStack item = pedestal.getItem(0).copy();
        Inventory inventory = player.getInventory();
        if (inventory.getFreeSlot() < 0 && inventory.getSlotWithRemainingSpace(item) < 0) return false;
        pedestal.clearContent();
        if (!take(() -> TributeRoomLiveEdits.saveCell(player, standing, pos))) {
            pedestal.setItem(0, item);
            return false;
        }
        TributeRoomLiveEdits.markItem(player, standing, pos, false);
        inventory.add(item);
        MarketSave.now(player);
        return true;
    }

    /**
     * An item going on: the player is on disk without it before the room is written with it. Whether it stays on the
     * pedestal; not when the room surely never got it. A write that may still land keeps it there, or it would be in
     * both. Pure ordering seam.
     */
    static boolean put(BooleanSupplier savePlayer, Supplier<Landed> saveRoom) {
        return savePlayer.getAsBoolean() && saveRoom.get() != Landed.NO;
    }

    /**
     * An item coming off: whether the player may have it, only once the room is surely on disk without it. Pure
     * ordering seam.
     */
    static boolean take(Supplier<Landed> saveRoom) {
        return saveRoom.get() == Landed.YES;
    }

    /**
     * Whether a pedestal at {@code pos} must keep its item whatever its neighbours do: one in a room standing on the
     * train. BetterEnd throws the item off when something lands on top, while the stored room still has it.
     */
    public static boolean keepsItem(LevelAccessor level, BlockPos pos) {
        return level instanceof ServerLevel server && !TributeRoomRegistry.isEmpty()
            && TributeRoomRegistry.at(server.dimension(), pos) != null && holdsItem(server, pos);
    }

    /**
     * After a refused click, or a refused block above: show {@code player} the pedestal at {@code pos} as it really is.
     * Their client has already moved the item. BetterEnd leaves its item key out when empty, and then keeps the old item on load, so
     * an empty pedestal is sent with the key present and nothing in it.
     */
    public static void resend(ServerLevel level, ServerPlayer player, BlockPos pos) {
        Container pedestal = at(level, pos);
        if (pedestal == null) return;
        BlockEntity be = level.getBlockEntity(pos);
        Packet<?> packet = pedestal.isEmpty()
            ? ClientboundBlockEntityDataPacket.create(be, (entity, registries) -> emptyTag())
            : be.getUpdatePacket();
        player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
        if (packet != null) player.connection.send(packet);
    }

    /** A pedestal's tag that clears what the client shows on it. */
    static CompoundTag emptyTag() {
        CompoundTag tag = new CompoundTag();
        tag.put(ContainerContentsRoller.NBT_PEDESTAL_ITEM, new CompoundTag());
        return tag;
    }
}
