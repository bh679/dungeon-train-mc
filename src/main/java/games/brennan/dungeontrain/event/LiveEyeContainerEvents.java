package games.brennan.dungeontrain.event;

import dev.ryanhcode.sable.Sable;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.PlayerMobDrops;
import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import games.brennan.dungeontrain.train.SharedCarriageLookup;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.trader.WanderingTraderStock;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The moments a player sees a container's Live Eyes: opening it, and breaking it (a vase shows its
 * item only when it shatters). Each resolves the container's pending Live Eyes for that player
 * before the menu opens or the contents spill ({@link LiveEyeLootResolver}). Jade's look-at tooltip
 * is the third moment ({@code compat/jade/LiveEyeJadePlugin}). One that spills with no player breaking
 * the container (an explosion, a dropper) is decided as it lands, for the nearest player, so nobody ever
 * sees a Live Eye turn into a TV. A stack that slips past all of them resolves when it reaches an
 * inventory ({@link LiveHeadpieceLootGate}).
 *
 * <p>A drifting build's containers sync to the relay, so what they become there is marked and uploaded
 * as undecided ({@code train.LiveEyeUploads}): each world decides for its own players.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveEyeContainerEvents {

    private LiveEyeContainerEvents() {}

    /** HIGH: ahead of the drifting builds' "what did it hold when opened" snapshots, so looking is no edit. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Sneaking with a block in hand places against the container instead of opening it.
        if (player.isShiftKeyDown() && event.getItemStack().getItem() instanceof BlockItem) return;
        BlockPos pos = event.getPos();
        // Menu containers only: right-clicking a vase shows nothing, so it is not "seeing" it.
        if (!(level.getBlockEntity(pos) instanceof BaseContainerBlockEntity)) return;
        see(player, level, pos);
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        see(player, level, event.getPos());
    }

    /** A trader's Live Eye was bought ({@link WanderingTraderStock#settleLiveEye} already made it real). */
    @SubscribeEvent
    public static void onTrade(TradeWithVillagerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) WanderingTraderStock.onSold(player, event.getMerchantOffer());
    }

    /** A chest minecart, hopper minecart or chest boat, opened or climbed into. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractEntity(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getTarget() instanceof Container container) LiveEyeLootResolver.resolveContainer(player, container);
    }

    /**
     * A pending Live Eye landing on the ground is decided before anyone sees it. One a PlayerMob or Echo
     * spills while alive, pending or real (an Echo carries its fallen player's own), lands as a TV for a
     * player who already holds a Live Eye ({@link LiveEyeLootResolver#mobDropBlocked}).
     */
    @SubscribeEvent
    public static void onItemSpawn(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getEntity() instanceof ItemEntity item) land(level, item, PlayerMobDrops.inProgress());
    }

    /**
     * A PlayerMob's or Echo's death loot, settled the same way. Death loot is collected first and only
     * joins the level after this event, so {@link PlayerMobDrops} is no longer set when it lands.
     */
    @SubscribeEvent
    public static void onMobDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof PlayerMobEntity mob) || !(mob.level() instanceof ServerLevel level)) return;
        for (ItemEntity drop : event.getDrops()) land(level, drop, true);
    }

    /** Decide {@code item} for the nearest player. {@code mobDrop}: a PlayerMob or Echo is the one dropping it. */
    private static void land(ServerLevel level, ItemEntity item, boolean mobDrop) {
        ItemStack stack = item.getItem();
        boolean pending = LiveHeadpiecePendingTag.isPending(stack);
        if (!pending && !(mobDrop && LiveEyeHoldings.count(stack) > 0)) return;
        // A spill aboard the train starts out in its carriage's plot, far from every player.
        Vec3 at = Sable.HELPER.projectOutOfSubLevel(level, item.position());
        if (!(level.getNearestPlayer(at.x, at.y, at.z, -1, false) instanceof ServerPlayer player)) return;
        boolean blocked = mobDrop && !player.isCreative() && LiveEyeLootResolver.mobDropBlocked(
            LiveEyeLootResolver.holdsLiveEye(player), level.getServer().getPlayerCount(), ServerLiveStatus.isTwoStreamsOn());
        if (pending) {
            item.setItem(LiveEyeLootResolver.resolve(player, stack, blocked || LiveHeadpieceLootGate.isWornOrLive(player)));
        } else if (blocked) {
            item.setItem(LiveEyeHoldings.withoutEyes(stack, LiveEyeLootResolver::tv));
        }
    }

    /** Resolve the container at {@code pos} for {@code player}. Shared by the Jade plugin. */
    public static void see(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Container container = containerAt(level, pos);
        if (container == null || !LiveEyeLootResolver.holdsAnyLiveEye(container)) return;
        boolean onCarriage = SharedCarriageLookup.byBlockPos(level, pos) != null;
        boolean drifting = onCarriage || SharedRoomRegistry.byWorldPos(level, pos) != null;
        // Aboard a drifting carriage a new eye replaces a stored one, so only a worn one rules it out.
        boolean ownBlocks = onCarriage
            ? LiveHeadpieceLootGate.isWornOrLive(player) : LiveEyeLootResolver.holdsLiveEye(player);
        if (LiveEyeLootResolver.resolveContainer(player, container, ownBlocks, drifting)) container.setChanged();
    }

    /** The container a player sees at {@code pos}: both halves of a double chest, else the block entity. */
    @Nullable
    private static Container containerAt(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock chest) {
            Container both = ChestBlock.getContainer(chest, state, level, pos, true);
            if (both != null) return both;
        }
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof Container c ? c : null;
    }
}
