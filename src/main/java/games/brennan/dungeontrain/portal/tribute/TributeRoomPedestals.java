package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * BetterEnd pedestals in a tribute room standing on the train. The owner may put an item on an empty one,
 * and take back what they put there this run; an item from an earlier life stays, so a room never carries
 * items from one run into the next. Saved by {@link TributeRoomLiveEdits}.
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
        if (pedestal == null || standing == null) return false;
        return useAllowed(TributeRoomLiveEdits.isOwner(level, player, standing), pedestal.isEmpty(), !held.isEmpty(),
            CosmicAppleHoldings.holdsApple(held), TributeRoomLiveEdits.itemPutByOwner(standing, pos));
    }

    /** Whether a click at {@code pos} tries to put a Cosmic Apple on an empty pedestal. */
    public static boolean offersApple(ServerLevel level, BlockPos pos, ItemStack held) {
        Container pedestal = at(level, pos);
        return pedestal != null && pedestal.isEmpty() && CosmicAppleHoldings.holdsApple(held);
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
