package games.brennan.dungeontrain.event;

import net.minecraft.core.registries.BuiltInRegistries;
import games.brennan.dungeontrain.editor.VariantCushions;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.PhotographFrameBlock;
import games.brennan.dungeontrain.block.entity.PhotographFrameBlockEntity;
import games.brennan.dungeontrain.compat.photo.PhotoFrameBlockPlacer;
import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.item.CosmicAppleEnderChestRefusal;
import games.brennan.dungeontrain.narrative.block.NarrativeLecternBlock;
import games.brennan.dungeontrain.net.PortalRoomBorderAlertPacket;
import games.brennan.dungeontrain.portal.tribute.TributeRoomGuestBlocks;
import games.brennan.dungeontrain.portal.tribute.TributeRoomLiveEdits;
import games.brennan.dungeontrain.portal.tribute.TributeRoomPedestals;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.portal.tribute.TributeTvButton;
import io.github.mortuusars.exposure.world.item.PhotographFrameItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What a tribute room lets you do to it, and where.
 *
 * <ul>
 *   <li><b>On the live train</b> (a pair that rolled somebody's room, {@link TributeRoomRegistry}): look
 *       only. Nobody breaks, places, pours, uses a block (doors and reading a lectern aside) or knocks a frame down (nor does an
 *       arrow, blast, fire or mob) — except that its
 *       owner may place blocks into its empty space and take out again the ones they placed, never what
 *       was already there. A photo frame is the same: its photo is the owner's to hang, turn or take out
 *       only in a frame they placed. A pedestal takes the owner's item, and gives back only one they put there
 *       this run ({@link TributeRoomPedestals}). Any TV in it is the owner's to switch on and off ({@link #switchesTv}),
 *       until the room is stood again. What they build is saved to their room ({@link TributeRoomLiveEdits}).
 *       Anyone else may place blocks into its empty space too, but theirs are never saved to the room; a
 *       visitor's block comes out by its placer's hand or the owner's ({@link TributeRoomGuestBlocks}).</li>
 *   <li><b>In a death visit</b> ({@link TributeRoomVisitSessions}): build freely, but the room's own TV stays —
 *       it is the room's anchor, and a room without one cannot be saved. TVs the visitor put up are theirs. Explosions take nothing.</li>
 *   <li><b>Past the room's edge</b>, for its owner in either: build freely, but only the room's box is saved, so its border turns
 *       red for them ({@link #pastEdge}, {@link PortalRoomBorderAlertPacket}).</li>
 *   <li><b>In the editor</b>: nothing here applies; the Portals plot is in neither set.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeRoomGuard {

    private TributeRoomGuard() {}

    /**
     * The rule, with the facts that decide it. Pure. A live room is look-only for everyone. A room on a
     * visit is the visitor's own to change, TV aside; anyone else in it (before the visitor arrives,
     * or wandering in) changes nothing, so only what its owner did after their death is ever saved.
     * {@code ownLiveBuild} is the one way into a live room: its owner placing into empty space or
     * taking out a block they placed there ({@link #ownLiveBuild}), or a visitor doing the same with a
     * block that is never saved ({@link #guestBuild}).
     */
    static boolean denies(boolean inLiveTributeRoom, boolean inVisit, boolean isTv, boolean ownVisit, boolean ownLiveBuild) {
        return (inLiveTributeRoom && !ownLiveBuild) || (inVisit && (isTv || !ownVisit));
    }

    /** Whether the owner of a live room may make this change: placing needs empty space, breaking a block of their own. */
    static boolean ownLiveBuild(boolean isOwner, boolean placing, boolean intoAir, boolean placedByOwner) {
        return isOwner && (placing ? intoAir : placedByOwner);
    }

    /**
     * Whether someone who does not own a live room may make this change: placing needs empty space, breaking
     * a block they placed there themselves.
     */
    static boolean guestBuild(boolean isOwner, boolean placing, boolean intoAir, boolean placedByThisGuest) {
        return !isOwner && (placing ? intoAir : placedByThisGuest);
    }

    /**
     * Blocks a visitor never places: the ones that leave their cell, so nobody could take them out again (TNT,
     * sand, anything that falls), anything that gives a redstone signal, which would empty the room's
     * droppers and set off whatever its owner wired, and anything that holds things (a chest under the room's
     * hopper would fill, then spill when it was broken).
     */
    static boolean guestRefused(BlockState placed) {
        return placed.getBlock() instanceof net.minecraft.world.level.block.TntBlock
            || placed.getBlock() instanceof net.minecraft.world.level.block.Fallable
            || placed.isSignalSource() || placed.hasBlockEntity();
    }

    /**
     * Blocks that change what was already there without breaking it — fire burns it, a hopper drains its
     * chests, a piston shoves it — and so are never the owner's to place in a live room.
     */
    static boolean reachesOriginals(BlockState placed) {
        return placed.getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock
            || placed.getBlock() instanceof net.minecraft.world.level.block.HopperBlock
            || placed.getBlock() instanceof net.minecraft.world.level.block.piston.PistonBaseBlock;
    }

    private static boolean quiet() {
        return TributeRoomRegistry.isEmpty() && TributeRoomVisitSessions.isEmpty();
    }

    private static boolean live(ServerLevel level, BlockPos pos) {
        return TributeRoomRegistry.at(level.dimension(), pos) != null;
    }

    private static boolean visit(BlockPos pos) {
        return TributeRoomVisitSessions.contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** Whether {@code pos} is inside {@code player}'s own visit. */
    private static boolean ownVisit(ServerPlayer player, BlockPos pos) {
        TributeRoomVisitSessions.Session own = TributeRoomVisitSessions.get(player.getUUID());
        return own != null && own.window().isInside(pos);
    }

    /** Someone else's visit room, or a room stood ahead of a visit: not this player's to touch. */
    private static boolean othersVisit(ServerPlayer player, BlockPos pos) {
        return visit(pos) && !ownVisit(player, pos);
    }

    /** A live room or another player's visit: look-only for {@code player}. */
    private static boolean lookOnly(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return live(level, pos) || othersVisit(player, pos);
    }

    /**
     * Whether what is placed there would be lost: outside the box that is saved. Pure. {@code visiting}: the
     * player is on their own death visit, where all there is to build on is the room, its passages and the air
     * around them. {@code overOwnRoom}: over the top of their room on the train ({@link TributeRoomRegistry#below}).
     */
    static boolean pastEdge(boolean visiting, boolean inVisitRoom, boolean overOwnRoom) {
        return visiting ? !inVisitRoom : overOwnRoom;
    }

    private static boolean pastEdge(ServerLevel level, ServerPlayer player, BlockPos pos) {
        TributeRoomVisitSessions.Session own = level.dimension() == Level.OVERWORLD
            ? TributeRoomVisitSessions.get(player.getUUID()) : null;
        if (own != null) return pastEdge(true, own.room().isInside(pos), false);
        return pastEdge(false, false, owns(level, player, TributeRoomRegistry.below(level, pos)));
    }

    private static void refuse(Player player, BlockPos pos, boolean isTv) {
        ServerLevel level = (ServerLevel) player.level();
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        String key = isTv && standing == null ? "chat.dungeontrain.tribute_room.tv_stays"
            : standing != null && player instanceof ServerPlayer sp && TributeRoomLiveEdits.isOwner(level, sp, standing)
                ? "chat.dungeontrain.tribute_room.own_placed_only"
                : "chat.dungeontrain.tribute_room.view_only";
        player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY), true);
    }

    /** Whether {@code player} owns the live room at {@code pos} and may build in it. */
    private static boolean owns(ServerLevel level, ServerPlayer player, TributeRoomRegistry.Standing standing) {
        return standing != null && TributeRoomLiveEdits.isOwner(level, player, standing);
    }

    /** A live room or another player's visit, for {@code placed} going into {@code replaced}: refused? */
    private static boolean placeDenied(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState replaced, BlockState placed) {
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        // A block over a full pedestal knocks its item loose, while the saved room keeps it.
        boolean free = replaced.isAir() && !reachesOriginals(placed) && !TributeRoomPedestals.holdsItem(level, pos.below());
        boolean owner = owns(level, player, standing);
        boolean own = ownLiveBuild(owner, true, free, false)
            || (standing != null && guestBuild(owner, true, free && !guestRefused(placed), false));
        // Placing has no "own visit" case to spare: a visit room is only ever someone else's to refuse here.
        return denies(standing != null, othersVisit(player, pos), false, false, own);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getPlayer() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        boolean tv = TributeRoomVisitSessions.isAnchorTv(pos);
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        // An item on a pedestal comes off by hand first, where taking it is saved step by step.
        boolean owner = owns(level, player, standing);
        boolean own = standing != null && !TributeRoomPedestals.holdsItem(level, pos)
            && (ownLiveBuild(owner, false, false, TributeRoomLiveEdits.placedByOwner(standing, pos))
                // A visitor's block is its placer's to take out, and the owner's: it is in their room.
                || guestBuild(owner, false, false, TributeRoomGuestBlocks.placedBy(standing, pos, player))
                || (owner && TributeRoomGuestBlocks.isGuestBlock(standing, pos)));
        if (!denies(standing != null, visit(pos), tv, ownVisit(player, pos), own)) return;
        event.setCanceled(true);
        refuse(player, pos, tv);
    }

    /** The owner's own block came out of their live room: saved, and no longer theirs to take. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBroken(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || TributeRoomRegistry.isEmpty() || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getPlayer() instanceof ServerPlayer player)) return;
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), event.getPos());
        if (standing == null) return;
        TributeRoomGuestBlocks.forget(standing, event.getPos());
        if (owns(level, player, standing)) TributeRoomLiveEdits.recordBroken(player, standing, event.getPos());
        // A visitor took their own block out: what the owner stood on it may have come out with it.
        else TributeRoomLiveEdits.onNeighbourGone(level, standing);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event instanceof BlockEvent.EntityMultiPlaceEvent) return; // judged whole, below
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!placeDenied(level, player, event.getPos(), event.getBlockSnapshot().getState(), event.getPlacedBlock())) return;
        event.setCanceled(true);
        TributeRoomPedestals.resend(level, player, event.getPos().below());
        refuse(player, event.getPos(), false);
    }

    /** A door or bed: every cell it fills must be one the player may place into. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMultiPlace(BlockEvent.EntityMultiPlaceEvent event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        for (net.neoforged.neoforge.common.util.BlockSnapshot cell : event.getReplacedBlockSnapshots()) {
            if (!placeDenied(level, player, cell.getPos(), cell.getState(), level.getBlockState(cell.getPos()))) continue;
            event.setCanceled(true);
            TributeRoomPedestals.resend(level, player, cell.getPos().below());
            refuse(player, cell.getPos(), false);
            return;
        }
    }

    private static void turnBorderRed(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, PortalRoomBorderAlertPacket.INSTANCE);
    }

    /** A block, door or bed that went down past the edge of the player's own room: the border turns red, as it won't be saved. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlacedPastEdge(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || quiet() || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        java.util.List<net.neoforged.neoforge.common.util.BlockSnapshot> cells = event instanceof BlockEvent.EntityMultiPlaceEvent multi
            ? multi.getReplacedBlockSnapshots() : java.util.List.of(event.getBlockSnapshot());
        for (net.neoforged.neoforge.common.util.BlockSnapshot cell : cells) {
            if (!pastEdge(level, player, cell.getPos())) continue;
            turnBorderRed(player);
            return;
        }
    }

    /**
     * What was placed in a live room, once nothing has refused it. The owner's is theirs to take out, and
     * saved; anyone else's stands on this train only.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || TributeRoomRegistry.isEmpty() || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        java.util.List<net.neoforged.neoforge.common.util.BlockSnapshot> cells = event instanceof BlockEvent.EntityMultiPlaceEvent multi
            ? multi.getReplacedBlockSnapshots() : java.util.List.of(event.getBlockSnapshot());
        boolean guest = false;
        for (net.neoforged.neoforge.common.util.BlockSnapshot cell : cells) {
            TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), cell.getPos());
            if (standing == null) continue;
            if (owns(level, player, standing)) {
                // Where a visitor's block once stood: the cell is the owner's now.
                TributeRoomGuestBlocks.forget(standing, cell.getPos());
                TributeRoomLiveEdits.recordPlaced(player, standing, cell.getPos());
                continue;
            }
            TributeRoomGuestBlocks.add(standing, java.util.List.of(cell.getPos()), player);
            guest = true;
        }
        if (guest) {
            player.displayClientMessage(Component.translatable("chat.dungeontrain.tribute_room.guest_block")
                .withStyle(ChatFormatting.GRAY), true);
        }
    }

    /**
     * Whether {@code player} may not change what the photo frame at {@code pos} holds: the rule for breaking
     * it, asked of the frame's master cell, which holds the photo whichever cell was clicked.
     */
    private static boolean frameDenied(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state) {
        BlockPos master = PhotographFrameBlock.masterPos(pos, state);
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), master);
        boolean own = standing != null && ownLiveBuild(owns(level, player, standing), false, false,
            TributeRoomLiveEdits.placedByOwner(standing, master));
        return denies(standing != null, visit(master), false, ownVisit(player, master), own);
    }

    /** Left-clicking a frame takes its photo out: refused ahead of {@code PhotoFrameBlockPlacer}, which does it. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        PhotographFrameBlockEntity frame = PhotographFrameBlock.masterEntity(level, pos, state);
        if (frame == null || !frame.hasPhoto() || !frameDenied(level, player, pos, state)) return;
        event.setCanceled(true);
        refuse(player, pos, false);
    }

    /** Hanging a photo, turning one, or lighting its frame. A click that changes nothing is let through. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUseFrame(PlayerInteractEvent.RightClickBlock event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        PhotographFrameBlockEntity frame = PhotographFrameBlock.masterEntity(level, pos, state);
        if (frame == null || !PhotographFrameBlock.changesOnUse(frame, event.getItemStack())
                || !frameDenied(level, player, pos, state)) return;
        event.setCanceled(true);
        refuse(player, pos, false);
    }

    /**
     * Whether a right-click may reach the block itself in a look-only room: only to walk through (a door,
     * trapdoor or gate), to read a lectern's book, or for the owner to switch a TV. Pure. Everything else a block does on a click can
     * change the room or hand something out of it: a flower pot's plant, a full composter, a cauldron's
     * lava, berries, honey, a chest.
     */
    static boolean blockUseAllowed(boolean passage, boolean readsLectern, boolean switchesTv) {
        return passage || readsLectern || switchesTv;
    }

    /**
     * Whether a click switches a TV that is the player's to switch: any TV in their own live room, whoever put it
     * up. Pure. Not while sneaking, when Vista's own click can take the cassette out. The room's main TV ignores
     * the click itself ({@code TVBlockMixin}).
     */
    static boolean switchesTv(boolean isOwner, boolean isTv, boolean sneaking) {
        return isOwner && isTv && !sneaking;
    }

    /**
     * Whether the held item may act on a block in a look-only room: only to place blocks, which the place rules
     * judge, a photo frame its owner hangs ({@link #hangsOwnFrame}) among them. Pure.
     */
    static boolean itemUseAllowed(boolean placesBlocks, boolean hangsOwnFrame) {
        return placesBlocks || hangsOwnFrame;
    }

    /**
     * Whether a photo frame in hand is the owner's to hang here. Pure. Only one going up as blocks: on a floor, a
     * ceiling or a wall with no room it would be Exposure's entity, which a live room never saves.
     */
    static boolean hangsOwnFrame(boolean isOwner, boolean isFrame, boolean asBlocks) {
        return isOwner && isFrame && asBlocks;
    }

    private static boolean hangsOwnFrame(ServerLevel level, ServerPlayer player, TributeRoomRegistry.Standing standing,
                                         PlayerInteractEvent.RightClickBlock event) {
        ItemStack held = event.getItemStack();
        boolean frame = held.getItem() instanceof PhotographFrameItem;
        return hangsOwnFrame(owns(level, player, standing), frame, frame && event.getFace() != null
            && PhotoFrameBlockPlacer.hangsAsBlock(level, player, held, event.getPos(), event.getFace()));
    }

    /** A door, trapdoor or gate: the way through the room. */
    static boolean passage(BlockState state) {
        var block = state.getBlock();
        return block instanceof net.minecraft.world.level.block.DoorBlock || block instanceof net.minecraft.world.level.block.TrapDoorBlock
            || block instanceof net.minecraft.world.level.block.FenceGateBlock
            || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.FENCE_GATES);
    }

    /** A lectern with a book to read; a story lectern always shows its story. */
    static boolean readsLectern(BlockState state) {
        return state.getBlock() instanceof NarrativeLecternBlock
            || (state.getBlock() instanceof LecternBlock && state.getValue(LecternBlock.HAS_BOOK));
    }

    /** Whether {@code pos} is a live room, or another player's visit: look-only for {@code player}. */
    public static boolean isLookOnly(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return !quiet() && lookOnly(level, player, pos);
    }

    /**
     * Look-only means a right-click changes nothing: the block does nothing ({@link #blockUseAllowed}) and the
     * item in hand does nothing to it ({@link #itemUseAllowed}). Placing a block is let through to the place
     * rules, which let the owner build into their own room's empty space. Photo frames have their own rule.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        if (!lookOnly(level, player, pos)) {
            // Not a block, so onPlacedPastEdge never sees it: stood or hung past the edge, it is lost all the same.
            if (placesDecor(event.getItemStack()) && event.getFace() != null
                && pastEdge(level, player, pos.relative(event.getFace()))) turnBorderRed(player);
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof PhotographFrameBlock) return; // onUseFrame
        ItemStack held = event.getItemStack();
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        // Sneaking with something in hand never reaches the block.
        boolean reaches = !player.isSecondaryUseActive() || (player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty());
        if (reaches && TributeRoomPedestals.mayUse(level, player, standing, pos, held)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            TributeRoomPedestals.use(level, player, standing, pos, event.getHand());
            return;
        }
        boolean block = blockUseAllowed(passage(state), readsLectern(state),
            switchesTv(owns(level, player, standing), TvBlocks.isTelevision(state), player.isSecondaryUseActive()));
        boolean item = itemUseAllowed(held.getItem() instanceof BlockItem, hangsOwnFrame(level, player, standing, event));
        if (block && item) return;
        if (!block && !item) {
            event.setCanceled(true);
        } else if (!block) {
            event.setUseBlock(TriState.FALSE);
        } else {
            event.setUseItem(TriState.FALSE);
        }
        // The client may already have spent what it used, or picked up what it thought the block gave (a pot's
        // plant): put its inventory back to what the player really holds.
        if (!block || (!item && !held.isEmpty())) player.inventoryMenu.sendAllDataToRemote();
        if (block) return;
        // The buttons under the TV work on the player's own screen: not pressed here, but nothing to refuse either.
        if (TributeTvButton.isUnderTv(level, pos, state)) return;
        TributeRoomPedestals.resend(level, player, pos);
        if (!TributeRoomPedestals.offersApple(level, pos, held)) refuse(player, pos, false);
        else CosmicAppleEnderChestRefusal.say(player);
    }

    /** What a room keeps that is hung or stood rather than placed: item frames, paintings, photo frames, armour stands, cushions. */
    private static boolean placesDecor(ItemStack held) {
        return held.getItem() instanceof HangingEntityItem || held.getItem() instanceof ArmorStandItem
            || held.getItem() instanceof PhotographFrameItem
            || VariantCushions.itemColour(BuiltInRegistries.ITEM.getKey(held.getItem())) != null;
    }

    /** Pouring a bucket into the room: the block it would land in is in the room. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBucket(PlayerInteractEvent.RightClickItem event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getItemStack().getItem() instanceof BucketItem)) return;
        HitResult hit = player.pick(5.0, 0f, true);
        if (!(hit instanceof BlockHitResult block) || hit.getType() == HitResult.Type.MISS) return;
        BlockPos target = block.getBlockPos().relative(block.getDirection());
        if (!lookOnly(level, player, target) && !lookOnly(level, player, block.getBlockPos())) {
            // An empty bucket only takes, and a block that holds water keeps it in its own cell.
            boolean pours = !event.getItemStack().is(Items.BUCKET)
                && !(level.getBlockState(block.getBlockPos()).getBlock() instanceof LiquidBlockContainer);
            if (pours && pastEdge(level, player, target)) turnBorderRed(player);
            return;
        }
        event.setCanceled(true);
        refuse(player, target, false);
    }

    /** Frames, paintings and stands are part of the room too. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!decor(event.getTarget()) || !lookOnly(level, player, event.getTarget().blockPosition())) return;
        event.setCanceled(true);
        refuse(player, event.getTarget().blockPosition(), false);
    }

    /** An armour stand's gear comes off through the aimed interaction, not the plain one. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityInteractAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!decor(event.getTarget()) || !lookOnly(level, player, event.getTarget().blockPosition())) return;
        event.setCanceled(true);
        refuse(player, event.getTarget().blockPosition(), false);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttackEntity(AttackEntityEvent event) {
        if (quiet() || !(event.getEntity() instanceof ServerPlayer player)) return;
        // Sitting on a cushion is fine, so only hitting one is refused: the saved room keeps its own.
        if (!(decor(event.getTarget()) || TemplateDecor.isCushion(event.getTarget())) || !lookOnly(player.serverLevel(), player, event.getTarget().blockPosition())) return;
        event.setCanceled(true);
        refuse(player, event.getTarget().blockPosition(), false);
    }

    /**
     * What an explosion may not take: any block of a tribute room, live or on a visit. A visit is saved as it
     * stands when it ends, so a blast there would be the room's for good. No block taken also means no fire lit.
     */
    static boolean sparedFromBlast(boolean inLiveTributeRoom, boolean inVisit) {
        return inLiveTributeRoom || inVisit;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (quiet() || !(event.getLevel() instanceof ServerLevel level)) return;
        event.getAffectedBlocks().removeIf(pos -> sparedFromBlast(live(level, pos), visit(pos)));
    }

    /** Whether {@code pos} is in any tribute room, live or on a visit: nothing blows up when used there. */
    public static boolean inTributeRoom(ServerLevel level, BlockPos pos) {
        return !quiet() && (live(level, pos) || visit(pos));
    }

    /**
     * Whether a hit on a room's decor is turned away: anything in a live room, whatever threw it — an arrow,
     * a blast, fire, a mob — except what gets past invulnerability anywhere (the void, {@code /kill}). In a room
     * on a visit only blasts are: the visitor takes their decor down by hand.
     */
    static boolean sparedFromHarm(boolean inLiveTributeRoom, boolean inVisit, boolean blast, boolean bypassesInvulnerability) {
        return (inLiveTributeRoom || (inVisit && blast)) && !bypassesInvulnerability;
    }

    /**
     * A frame, painting, stand, cushion, minecart or boat in a live room drops nothing, because nothing breaks it.
     * (Riding a plain cart or boat stays allowed; only storage ones count as {@link #decor}.)
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInvulnerabilityCheck(EntityInvulnerabilityCheckEvent event) {
        if (event.isInvulnerable() || quiet()) return;
        Entity entity = event.getEntity();
        if (!(decor(entity) || entity instanceof VehicleEntity || TemplateDecor.isCushion(entity)) || !(entity.level() instanceof ServerLevel level)) return;
        DamageSource source = event.getSource();
        BlockPos pos = entity.blockPosition();
        if (sparedFromHarm(live(level, pos), visit(pos), source.is(DamageTypeTags.IS_EXPLOSION), source.is(DamageTypeTags.BYPASSES_INVULNERABILITY))) {
            event.setInvulnerable(true);
        }
    }

    /** Whether a frame or painting stays hung whatever its wall check says: it is in a live room. */
    public static boolean keepsHanging(Entity entity) {
        return !TributeRoomRegistry.isEmpty() && entity.level() instanceof ServerLevel level
            && live(level, entity.blockPosition());
    }

    /** A mob in a live room takes nothing from it: no enderman lifting blocks, no zombie breaking doors. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMobGriefing(EntityMobGriefingEvent event) {
        if (TributeRoomRegistry.isEmpty() || !(event.getEntity().level() instanceof ServerLevel level)) return;
        if (live(level, event.getEntity().blockPosition())) event.setCanGrief(false);
    }

    /** What a room holds besides its blocks: frames, paintings, stands, end crystals, and carts or boats with storage. */
    private static boolean decor(Entity entity) {
        return entity instanceof HangingEntity || entity instanceof ArmorStand || entity instanceof EndCrystal
            || entity instanceof ContainerEntity;
    }
}
