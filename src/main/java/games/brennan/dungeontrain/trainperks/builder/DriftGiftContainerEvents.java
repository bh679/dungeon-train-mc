package games.brennan.dungeontrain.trainperks.builder;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeontrain.train.SharedCarriageLookup;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.common.util.TriState;

/**
 * Where Drift Gift Repaid meets the world: a perk holder opening storage in a drifting carriage gets
 * {@link DriftGiftMenu} instead of the vanilla menu, and a paid gift its payer picks back up off the
 * floor (chest broken, hopper spill) or takes out through any other menu is settled the way a slot
 * pickup is.
 *
 * <p>Listens at {@link EventPriority#LOWEST} so {@code SharedCarriageAdvancementEvents}' open snapshot
 * has already been taken; its close hook then fires for this menu like any other, so the gift still
 * uploads and still counts for the gift advancement.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DriftGiftContainerEvents {

    private DriftGiftContainerEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isShiftKeyDown() && event.getItemStack().getItem() instanceof BlockItem) return;
        int rank = Perks.rank(player, DriftGiftPayout.ID);
        if (rank <= 0) return;
        BlockPos pos = event.getPos();
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof BaseContainerBlockEntity menuBe)) return;
        if (BonusBlocksChest.isBonusChest(be)) return; // put there for this train's players: a plain chest
        SharedCarriageRegistry.Instance inst = SharedCarriageLookup.byBlockPos(level, pos);
        if (inst == null || inst.isCulled()) return;
        // Your own build is not somewhere you leave gifts (the generosity and gift hooks agree).
        if (inst.isAuthoredBy(player.getUUID())) return;
        if (!menuBe.canOpen(player)) return; // locked: let vanilla say so
        Container container = containerAt(level, pos, menuBe);
        if (container == null || !DriftGiftMenu.supports(container.getContainerSize())) return;
        Component title = container.getContainerSize() > menuBe.getContainerSize()
                ? Component.translatable("container.chestDouble")
                : ((MenuProvider) menuBe).getDisplayName();
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        DriftGiftMenu.open(player, container, title, rank);
    }

    /** Both halves of a double chest, else the block entity itself. */
    private static Container containerAt(ServerLevel level, BlockPos pos, BaseContainerBlockEntity be) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock chest) {
            Container both = ChestBlock.getContainer(chest, state, level, pos, true);
            if (both != null) return both;
        }
        return be;
    }

    /**
     * A paid gift on the floor: its payer may not pick it up without covering the whole stack. Only a
     * refusal here, since Pre fires on every touch, before the pickup delay and the room check; the
     * charge waits for {@link #onPickedUp}, for what was actually picked up.
     */
    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItemEntity().getItem();
        DriftGiftTag tag = DriftGiftTag.of(stack);
        if (tag == null || !tag.paidTo(player.getUUID())) return;
        if (!DriftGiftMenu.canRepay(player, tag.chargeFor(stack.getCount()))) event.setCanPickup(TriState.FALSE);
    }

    /** A paid gift picked up: settle what landed in the inventory. */
    @SubscribeEvent
    public static void onPickedUp(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (DriftGiftTag.of(event.getOriginalStack()) == null) return;
        DriftGiftHoldings.settleHeld(player, null);
    }

    /**
     * Any menu closing (a hopper, a minecart, a chest without the perk menu): settle a paid gift its
     * payer took out where no Drift Gift slot could charge for it.
     */
    @SubscribeEvent
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player) DriftGiftHoldings.settleHeld(player, null);
    }

    /** Fires before the player is saved: settle now, so what is saved is what was settled. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) DriftGiftExit.settleBeforeSave(DriftGiftExit.of(player));
        else DriftGiftLedger.forget(event.getEntity().getUUID());
    }

    /** A stopping server saves every player before disconnecting them: settle everyone first. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            DriftGiftExit.settleBeforeSave(DriftGiftExit.of(player));
        }
    }

    /** Nothing carries into the next world an integrated server opens. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        DriftGiftLedger.clearAll();
    }

    /** A new life starts with an empty ledger: the perk's points are per life too. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!event.isEndConquered()) DriftGiftLedger.forget(event.getEntity().getUUID());
    }
}
