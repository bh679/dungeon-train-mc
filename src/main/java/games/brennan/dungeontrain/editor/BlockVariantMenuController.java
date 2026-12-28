package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.PrefabUseHandler;
import games.brennan.dungeontrain.item.VariantClipboardItem;
import games.brennan.dungeontrain.net.BlockVariantEditPacket;
import games.brennan.dungeontrain.net.BlockVariantSyncPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import static games.brennan.dungeontrain.editor.EditorFeedback.actionBar;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Server-side driver for the block-variant world-space menu. Tap-Z opens
 * the menu on whatever cell the player is looking at — works in any
 * editor plot via {@link BlockVariantPlot#resolveAt}, and opens even when
 * the cell has no variants yet.
 *
 * <p>Lock semantics live at the cell level: each cell has a {@code lockId}
 * (0 = unlocked). Cells with the same non-zero lockId form a "lock group"
 * — they share a single state list (auto-propagated on edit) and roll
 * the same random index at spawn time. The menu's Lock toolbar button
 * cycles {@code 0 ↔ nextFreeLockId} on the targeted cell; the only way
 * cells join an existing group is via Copy / Paste.</p>
 *
 * <p>Anchor orientation: vertical faces use world up; horizontal faces
 * use the player's horizontal forward look so the bottom of the menu
 * always faces the player.</p>
 */
public final class BlockVariantMenuController extends PlayerMenuController<BlockVariantMenuController.OpenMenu> {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final double TOGGLE_REACH = 8.0;

    /**
     * How far in front of the player a panel with no cell of its own is hung.
     *
     * <p>{@code CommandMenuState.ANCHOR_DISTANCE}'s value, so the Copies variant menu appears where
     * every other floating menu in the game appears.</p>
     */
    private static final double FLOATING_ANCHOR_DISTANCE = 2.5;

    /** Cap on entries per cell — matches the JSON sidecar's practical limit. */
    public static final int MAX_ENTRIES = 32;

    /**
     * Per-player record of the currently-open menu's anchor face + up-axis.
     * Lets subsequent re-syncs (after a button click) reuse both the
     * originally picked face and the originally computed up direction,
     * so the panel neither jumps to a wrapping side face nor rotates to
     * track the player's current look angle.
     */
    record OpenMenu(String variantId, BlockPos localPos, Direction face, Vec3 up,
                           @Nullable Vec3 anchor, @Nullable Vec3 right, @Nullable BlockPos anchorWorld) {
        /** A panel hung off a cell's face — the anchor is re-derived from that face on every re-sync. */
        OpenMenu(String variantId, BlockPos localPos, Direction face, Vec3 up) {
            this(variantId, localPos, face, up, null, null, null);
        }

        /**
         * A panel hung off {@code anchorWorld}'s face while editing {@code localPos} — the half of
         * a door / bed / tall-plant cell the player aimed at, which may not be the owning cell.
         */
        OpenMenu(String variantId, BlockPos localPos, Direction face, Vec3 up, BlockPos anchorWorld) {
            this(variantId, localPos, face, up, null, null, anchorWorld);
        }

        /** A floating panel with a remembered basis. */
        OpenMenu(String variantId, BlockPos localPos, Direction face, Vec3 up, Vec3 anchor, Vec3 right) {
            this(variantId, localPos, face, up, anchor, right, null);
        }

        /** True for a panel with no cell in the world, whose basis has to be remembered rather than recomputed. */
        boolean isFloating() {
            return anchor != null && right != null;
        }
    }

    public static final BlockVariantMenuController INSTANCE = new BlockVariantMenuController();

    private BlockVariantMenuController() {
        super("BlockVariantMenu", "variant edit");
    }

    @Override
    protected String requiresOpKey() {
        return "chat.dungeontrain.editor_bar.variant_menu.requires_op";
    }

    @Override
    protected String keyOf(OpenMenu state) {
        return state.variantId();
    }

    /**
     * The sidecar changed behind the controller's back — an editor undo or redo. No-op when the
     * player has since moved to a different plot.
     */
    @Override
    protected void resync(ServerPlayer player, OpenMenu open) {
        ServerLevel level = player.serverLevel();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        BlockVariantPlot plot = resolvePlotFor(player, dims, open.variantId());
        if (plot == null) return;
        sendSync(player, plot, open.localPos(), plot.origin().offset(open.localPos()),
            open.face(), open.up());
        BlockPos child = childCell(player, plot);
        if (child != null) sendChild(player, plot, child);
    }

    /**
     * One snapshot ahead of the op switch covers every menu mutation — candidate add / remove /
     * reorder, weight, rotation, lock-id cycle — without each arm having to describe its own
     * inverse. The sidecar, not the config tree: that is where this menu's state lives.
     */
    @Override
    protected void armUndo(ServerPlayer player) {
        EditorEditRecorder.notePendingSidecar(player, "Variant edit");
    }

    public static void toggle(ServerPlayer player, boolean open) {
        if (!open) {
            INSTANCE.remove(player);
            CHILD_CELL.remove(player.getUUID());
            DungeonTrainNet.sendTo(player, BlockVariantSyncPacket.empty());
            return;
        }
        if (!INSTANCE.requireOp(player)) return;

        ServerLevel level = player.serverLevel();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();

        HitResult hit = player.pick(TOGGLE_REACH, 1.0f, false);
        if (!(hit instanceof BlockHitResult bhit) || bhit.getType() == HitResult.Type.MISS) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.look_at_block_to_open"), ChatFormatting.YELLOW);
            return;
        }
        BlockPos worldPos = bhit.getBlockPos();
        // The plot the targeted block is in, not the one the player's feet are in. Authoring into a
        // plot from outside it is ordinary — you back off a carriage to see the wall you are
        // filling, and in a Train Builder world you stand on the platform beside the build.
        BlockVariantPlot plot = BlockVariantPlot.resolveAtPos(level, worldPos, dims);
        if (plot == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.not_in_variant_plot"), ChatFormatting.YELLOW);
            return;
        }
        BlockPos localPos = worldPos.subtract(plot.origin());
        // Tolerant check (1-block cage margin) so clicking a cage wall
        // adjacent to the part still opens the menu — clamp to in-bounds
        // so we look up an actual cell, not the cage itself.
        if (!plot.inBoundsTolerant(localPos)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.block_outside_plot"), ChatFormatting.YELLOW);
            return;
        }
        // Either space of a door / bed / tall-plant cell opens that cell's menu, but the panel
        // hangs off the half the player actually aimed at. Any square of a hung painting opens
        // the cell it hangs from, so its variants cover the whole painting.
        BlockPos lookedLocal = MenuPanelGeometry.clampToFootprint(localPos, plot);
        BlockPos clampedLocal = MultiBlockFootprint.ownerCell(plot, paintingCell(level, plot, lookedLocal));
        BlockPos anchorWorld = plot.origin().offset(lookedLocal);

        Direction face = bhit.getDirection();
        Vec3 up = MenuPanelGeometry.computeUp(face, player);
        INSTANCE.put(player, new OpenMenu(plot.key(), clampedLocal, face, up, anchorWorld));
        CHILD_CELL.remove(player.getUUID());
        sendSync(player, plot, clampedLocal, anchorWorld, face, up);
    }

    /** Compose + send the sync packet for the cell at {@code localPos}. */
    /**
     * Open the menu on one plane of a portal room's Copies palette — that row's Edit button.
     *
     * <p>Unlike {@link #toggle} there is no cell in the world to target: the value is a setting on
     * the room, presented as a one-cell plot ({@code PortalRoomCopiesPlot}). The block the player
     * happens to be looking at is used for the panel's anchor and nothing else, so the menu appears
     * where they are looking exactly as it does everywhere else.</p>
     *
     * <p>{@code plane} rather than a cell within one plot: this panel targets a single cell and
     * cannot walk to a second, so the floor and the roof are two plots — see
     * {@code PortalRoomCopiesPlot}.</p>
     */
    public static void openForCopies(ServerPlayer player, String roomName,
                                     games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.Plane plane) {
        if (!INSTANCE.requireOp(player)) return;
        ServerLevel level = player.serverLevel();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();

        BlockVariantPlot room = BlockVariantPlot.resolveAt(player, dims);
        if (room == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.stand_in_dimensional_plot"), ChatFormatting.YELLOW);
            return;
        }
        games.brennan.dungeontrain.portal.PortalRoomCopiesPlot plot =
            copiesPlotFor(roomName, plane, room.origin());
        openOneCell(player, plot, games.brennan.dungeontrain.portal.PortalRoomCopiesPlot.CELL);
    }

    /**
     * Open the menu on an Endless open frame's ground — the frame panel's Ground Edit button. The
     * frame twin of {@link #openForCopies}: a setting on the frame, presented as a one-cell plot
     * ({@link ChunkFrameGroundPlot}), the panel hung in front of the player.
     */
    public static void openForFrameGround(ServerPlayer player, String frame) {
        if (!INSTANCE.requireOp(player)) return;
        BlockPos origin = ChunkFrameEditor.registeredPlotOrigin(frame);
        if (origin == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.stand_in_dimensional_plot"), ChatFormatting.YELLOW);
            return;
        }
        ChunkFrameGroundPlot plot = new ChunkFrameGroundPlot(frame, origin);
        openOneCell(player, plot, ChunkFrameGroundPlot.CELL);
    }

    /** Hang the menu for {@code plot}'s one {@code cell} in front of the player, at eye level. */
    private static void openOneCell(ServerPlayer player, BlockVariantPlot plot, BlockPos cell) {
        // In front of the player at eye level, not on a block. Every other opening of this menu
        // targets a cell in the world and hangs the panel off that cell's face, but a Copies variant
        // is not anywhere — anchoring it to whatever block the crosshair happened to be over put it
        // on the floor at the author's feet, since that is what you are looking at while standing in
        // a plot reading a row. Same basis the command menu builds for the same reason.
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 anchor = eye.add(look.scale(FLOATING_ANCHOR_DISTANCE));
        Vec3 normal = look.scale(-1.0).normalize();
        Vec3 worldUp = new Vec3(0, 1, 0);
        Vec3 up = worldUp.subtract(normal.scale(worldUp.dot(normal)));
        // Looking straight up or straight down leaves no horizontal component to keep the panel
        // level against; any fixed axis will do, and this is the one the command menu picks.
        if (up.lengthSqr() < 1.0e-4) up = new Vec3(0, 0, 1);
        up = up.normalize();
        Vec3 right = MenuPanelGeometry.right(up, normal);

        // The stored face is only used to re-anchor a later re-sync; UP keeps that stable rather
        // than tying it to a block face this panel never had.
        INSTANCE.put(player, new OpenMenu(plot.key(), cell, Direction.UP, up, anchor, right));
        CHILD_CELL.remove(player.getUUID());
        List<VariantState> states = plot.statesAt(cell);
        DungeonTrainNet.sendTo(player, buildSyncPacket(plot, cell, states == null ? List.of() : states,
            plot.lockIdAt(cell), anchor, right, up));
    }

    /**
     * The one-cell plot over one plane of {@code roomName}'s Copies palette, seeded from what that
     * plane repeats today.
     */
    private static games.brennan.dungeontrain.portal.PortalRoomCopiesPlot copiesPlotFor(
        String roomName, games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.Plane plane,
        BlockPos origin
    ) {
        games.brennan.dungeontrain.portal.PortalRoomSettings settings =
            games.brennan.dungeontrain.portal.PortalRoomSettings.of(roomName);
        return new games.brennan.dungeontrain.portal.PortalRoomCopiesPlot(roomName, plane, origin,
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.forRoom(
                roomName, settings.copies()));
    }

    /**
     * The plot an edit packet addresses.
     *
     * <p>{@link BlockVariantPlot#resolveAt} is positional, and a Copies variant is not anywhere —
     * standing in the room resolves to the <i>room</i>. So a {@code copies:} key is answered with
     * the one-cell plot instead, once the player has been checked to be standing in that room's own
     * plot. That check is the authorisation: it is the same "you must be in the plot you are
     * editing" rule every other key gets, applied to the plot this value belongs to.</p>
     */
    @Nullable
    private static BlockVariantPlot resolvePlotFor(ServerPlayer player, CarriageDims dims,
                                                   String variantId) {
        ServerLevel level = player.serverLevel();
        String groundFrame = ChunkFrameGroundPlot.frameOf(variantId);
        if (groundFrame != null) {
            BlockPos origin = ChunkFrameEditor.registeredPlotOrigin(groundFrame);
            return origin == null ? null : new ChunkFrameGroundPlot(groundFrame, origin);
        }
        String room = games.brennan.dungeontrain.portal.PortalRoomCopiesPlot.roomOf(variantId);
        if (room == null) {
            return BlockVariantPlot.resolveByKey(level, variantId, dims);
        }
        // A staged room's own plot is its Workbench plot, not a Dimensions one.
        String stagedId = games.brennan.dungeontrain.editor.workbench.WorkbenchRooms.stagedIdOf(room);
        String roomKey = stagedId != null
            ? games.brennan.dungeontrain.editor.workbench.WorkbenchVariantPlot.keyFor(stagedId)
            : ContainerContentsStore.trackPlotKey(
                games.brennan.dungeontrain.track.variant.TrackKind.PORTAL_ROOM, room);
        BlockVariantPlot roomPlot = BlockVariantPlot.resolveByKey(level, roomKey, dims);
        if (roomPlot == null) return null;
        return copiesPlotFor(room,
            games.brennan.dungeontrain.portal.PortalRoomCopiesPlot.planeOf(variantId),
            roomPlot.origin());
    }

    private static void sendSync(ServerPlayer player, BlockVariantPlot plot,
                                 BlockPos localPos, BlockPos worldPos,
                                 Direction face, Vec3 up) {
        List<VariantState> states = plot.statesAt(localPos);
        if (states == null) states = List.of();
        int lockId = plot.lockIdAt(localPos);
        DungeonTrainNet.sendTo(player,
            buildSyncPacket(plot, localPos, worldPos, face, up, states, lockId));
    }

    /** Compose the sync packet payload — anchor on the targeted face with the supplied (frozen) up axis. */
    private static BlockVariantSyncPacket buildSyncPacket(
        BlockVariantPlot plot, BlockPos localPos, BlockPos worldPos,
        Direction face, Vec3 up, List<VariantState> states, int lockId
    ) {
        Vec3 normal = MenuPanelGeometry.normalOf(face);
        Vec3 anchor = MenuPanelGeometry.faceAnchor(worldPos, face);

        Vec3 right = MenuPanelGeometry.right(up, normal);
        return buildSyncPacket(plot, localPos, states, lockId, anchor, right, up);
    }

    /**
     * {@link #buildSyncPacket} with the panel's basis supplied outright, for a plot with no cell in
     * the world to hang off — see {@link #openForCopies}.
     */
    private static BlockVariantSyncPacket buildSyncPacket(
        BlockVariantPlot plot, BlockPos localPos, List<VariantState> states, int lockId,
        Vec3 anchor, Vec3 right, Vec3 up
    ) {
        // Liveness of every v9 reference in this cell, decided once against the
        // plot's whole reference graph — the client can't work it out on its
        // own, it only ever sees one cell.
        VariantGroupRefs.Graph refGraph = plot.groupRefs().graph();
        int cellLockId = plot.lockIdAt(localPos);
        java.util.Set<Integer> lockIdsInUse = plot.groupRefs().lockIdsInUse();

        List<BlockVariantSyncPacket.Entry> entries = new ArrayList<>(states.size());
        for (VariantState s : states) {
            String stateStr = BlockStateParser.serialize(s.state());
            String beNbt = s.hasBlockEntityData() ? s.blockEntityNbt().toString() : null;
            VariantRotation rot = s.rotation();
            String entityId = s.entityId() == null ? null : s.entityId().toString();
            boolean refLive = s.isGroupRef() && refGraph.isLiveRef(cellLockId, s.groupRef());
            entries.add(new BlockVariantSyncPacket.Entry(
                stateStr, beNbt, s.weight(),
                (byte) rot.mode().ordinal(), (byte) rot.dirMask(),
                s.linkedLootPrefabId(), entityId,
                (byte) s.half().mode().ordinal(),
                s.difficulty().min(), s.difficulty().max(),
                s.groupRef(), refLive,
                (byte) s.active().mode().ordinal(),
                (byte) s.connect().ordinal(),
                s.growth().toInt(),
                s.painting().isDefault() ? "" : s.painting().id(),
                // Sent even with no values so the popup keeps the target the author picked.
                s.condition().id(),
                VariantConditionEdits.isLive(s.condition(), lockIdsInUse, cellLockId),
                conditionValuesToken(plot, localPos, s.condition()),
                s.candles().id(), s.pot().id(), s.trapped(),
                s.charges().toInt(), s.bedColours().mask(), s.slime().mask(),
                BlockVariantSyncPacket.Entry.signBits(s.sign()),
                (byte) s.villager().ordinal()));
        }
        return new BlockVariantSyncPacket(plot.key(), localPos, entries, lockId, anchor, right, up,
            (byte) plot.copyRollAt(localPos).ordinal(), plot.supportsCopySettings(),
            (byte) plot.copyScopeAt(localPos).ordinal(),
            (byte) plot.spanAt(localPos).toByte(),
            plot.supportsConnectMode(), plot.supportsGrowth(),
            plot.lockIdAt(localPos) > 0 && plot.rotationFreeAt(localPos));
    }

    /**
     * The If popup's togglable values, comma-joined: in Group mode the target group's distinct
     * blocks, in Touching mode every block a neighbouring variant cell can roll.
     */
    private static String conditionValuesToken(BlockVariantPlot plot, BlockPos localPos, VariantCondition c) {
        java.util.List<net.minecraft.resources.ResourceLocation> ids = c.isGroupTarget()
            ? VariantConditionEdits.groupValues(plot.groupRefs().statesForLockId(c.groupId()))
            : VariantConditionEdits.neighbourValues(plot, localPos);
        StringBuilder sb = new StringBuilder();
        for (var id : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    /** Apply a {@link BlockVariantEditPacket} mutation, with OP + plot validation. */
    public static void applyEdit(ServerPlayer player, BlockVariantEditPacket packet) {
        // Authorised against the menu the server itself opened for this player, rather than against
        // where they are standing now. That key came from the server at open time, so it is a
        // stronger check than the positional one it replaces — and it is what lets the author step
        // off the plot, or stand outside the carriage they are building, with the menu still up.
        if (INSTANCE.authorise(player, packet.variantId()) == null) return;
        ServerLevel level = player.serverLevel();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        BlockVariantPlot plot = resolvePlotFor(player, dims, packet.variantId());
        if (plot == null || !plot.key().equals(packet.variantId())) {
            LOGGER.warn("[DungeonTrain] BlockVariantMenu edit rejected: no plot for '{}'",
                packet.variantId());
            return;
        }
        BlockPos localPos = packet.localPos();
        if (!plot.inBounds(localPos)) {
            LOGGER.warn("[DungeonTrain] BlockVariantMenu edit rejected: localPos {} out of bounds for plot {}",
                localPos, plot.key());
            return;
        }

        // Opening / closing the stacked group panel is not an edit: nothing to undo.
        if (packet.op() == BlockVariantEditPacket.Op.OPEN_GROUP_MENU) {
            openGroupMenu(player, plot, localPos, packet.entryIndex());
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.CLOSE_GROUP_MENU) {
            closeGroupMenu(player);
            return;
        }

        INSTANCE.armUndo(player);

        // CYCLE_LOCK_ID has its own short flow — handle before the
        // states-list mutation pipeline since it doesn't touch states.
        if (packet.op() == BlockVariantEditPacket.Op.CYCLE_LOCK_ID) {
            cycleLockId(player, plot, localPos);
            games.brennan.dungeontrain.advancement.ModAdvancementTriggers.EDITOR_ACTION.get()
                .trigger(player, "used_block_variant_lock");
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.CYCLE_COPY_ROLL) {
            cycleCopyRoll(player, plot, localPos);
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.TOGGLE_ROTATION_FREE) {
            toggleRotationFree(player, plot, localPos);
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.CYCLE_COPY_SCOPE) {
            cycleCopyScope(player, plot, localPos);
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.SET_SPAN_MODE) {
            setSpan(player, plot, localPos, packet.delta());
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.COPY) {
            handleCopy(player, plot, localPos);
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.COPY_GROUP_ENTRY) {
            copyGroupEntry(player, plot, localPos, packet.entryIndex());
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.PREVIEW_ENTRY) {
            previewEntry(level, plot, localPos, packet.entryIndex());
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.OPEN_LINKED_CONTAINER) {
            openLinkedContainer(player, level, plot, localPos, packet.entryIndex());
            return;
        }
        if (packet.op() == BlockVariantEditPacket.Op.OPEN_PLAYER_MOB) {
            openPlayerMob(player, level, plot, localPos, packet.entryIndex());
            return;
        }

        List<VariantState> current = plot.statesAt(localPos);
        boolean wasEmpty = (current == null);
        List<VariantState> mutated = new ArrayList<>(wasEmpty ? List.of() : current);
        boolean dirty = false;
        boolean dropCell = false;

        switch (packet.op()) {
            case ADD -> {
                ItemStack held = player.getMainHandItem();
                // Shift-click on Add: a second row for something the cell already lists.
                boolean allowRepeat = packet.delta() == BlockVariantEditPacket.ADD_ALLOW_REPEAT;
                // v9 lock-group reference branch. A variant clipboard copied
                // from a locked cell already carries that cell's lock-id, so
                // "copy a cell in group 1, hold it, press Add here" is the
                // whole authoring gesture — no new item and no new button.
                // Right-click paste keeps its existing meaning (overwrite this
                // cell and join the group); only Add reads the clipboard as a
                // reference.
                if (held.getItem() instanceof VariantClipboardItem) {
                    CompoundTag clipTag = VariantClipboardItem.readClipboardTag(held);
                    int refGroup = VariantClipboardItem.decodeLockId(clipTag);
                    VariantRotation refRotation = VariantClipboardItem.decodeRefRotation(clipTag);
                    if (refGroup <= 0) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.clipboard_unlocked_source"),
                            ChatFormatting.YELLOW);
                        return;
                    }
                    int cellLock = plot.lockIdAt(localPos);
                    if (refGroup == cellLock) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.cannot_reference_own_group", refGroup),
                            ChatFormatting.YELLOW);
                        return;
                    }
                    List<VariantState> targetStates = groupOptionsFor(plot, refGroup, held);
                    if (targetStates == null) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.no_cell_uses_lock_id", refGroup),
                            ChatFormatting.YELLOW);
                        return;
                    }
                    if (wouldLoop(plot, targetStates, cellLock)) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.group_would_loop", refGroup, cellLock), ChatFormatting.YELLOW);
                        return;
                    }
                    VariantState newRef = VariantState.ofGroupRef(refGroup, targetStates, refRotation);
                    for (VariantState existing : mutated) {
                        if (!allowRepeat && GroupRefFacing.sameRef(existing, newRef)) {
                            actionBar(player, alreadyReferences(newRef), ChatFormatting.YELLOW);
                            return;
                        }
                    }
                    if (mutated.size() >= MAX_ENTRIES) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_cell_full", MAX_ENTRIES), ChatFormatting.YELLOW);
                        return;
                    }
                    // A reference is a second opinion, not a first one: the
                    // cell needs its own candidate before it can sometimes
                    // defer. On a plain block that candidate is the block
                    // already standing there — same seed the block-item Add
                    // uses — so "block + group" is one gesture, not two.
                    if (wasEmpty && !seedEmptyCellFromWorld(player, level, plot, localPos, mutated)) {
                        return;
                    }
                    // The placeholder is only ever the editor's icon and the
                    // fallback if the reference is later cleared — the pick
                    // path always follows the reference instead.
                    // The reference also carries a copy of the group's options, so
                    // the group outlives its last cell in this template.
                    mutated.add(newRef);
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.added_group_reference", refGroup), ChatFormatting.GREEN);
                    dirty = true;
                    break;
                }
                // Spawn-egg branch: add a v7 mob variant entry. The cell rolls
                // AIR at spawn (mob entries are auto-stamped with the
                // empty-placeholder sentinel) and a deferred entity pass
                // creates the mob, gated by the existing 48-block player-
                // distance check. A bucket of fish is its mob here too, not
                // water (BucketMob), carrying the bucket's pattern.
                VariantState bucketMob = BucketMob.from(held);
                if (bucketMob != null || held.getItem() instanceof net.minecraft.world.item.SpawnEggItem) {
                    net.minecraft.resources.ResourceLocation eid;
                    CompoundTag mobNbt;
                    if (bucketMob != null) {
                        eid = bucketMob.entityId();
                        mobNbt = bucketMob.blockEntityNbt();
                    } else {
                        net.minecraft.world.entity.EntityType<?> type =
                            ((net.minecraft.world.item.SpawnEggItem) held.getItem()).getType(held);
                        if (type == null) {
                            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.spawn_egg_no_type"), ChatFormatting.YELLOW);
                            return;
                        }
                        eid = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type);
                        if (eid == null) {
                            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.spawn_egg_no_id"), ChatFormatting.YELLOW);
                            return;
                        }
                        mobNbt = SpawnEggMobNbt.read(held);
                    }
                    if (wasEmpty) {
                        // Mob added to an empty cell — seed with the empty-
                        // placeholder sentinel so the picker can still roll
                        // between "stay air" and "spawn mob".
                        mutated.add(VariantState.of(CarriageVariantBlocks.emptyPlaceholder()));
                    }
                    VariantState mobVariant = VariantState.ofMob(
                        eid, mobNbt, 1, games.brennan.dungeontrain.editor.VariantRotation.NONE);
                    if (mutated.size() >= MAX_ENTRIES) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_cell_full", MAX_ENTRIES), ChatFormatting.YELLOW);
                        return;
                    }
                    // Player mobs may repeat: each row is edited into its own mob afterwards.
                    boolean mayRepeat = allowRepeat || VariantPlayerMob.isPlayerMob(eid);
                    for (VariantState existing : mutated) {
                        if (!mayRepeat && existing.isMob() && existing.entityId().equals(eid)
                            && Objects.equals(existing.blockEntityNbt(), mobNbt)) {
                            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.mob_variant_already_in_cell"), ChatFormatting.YELLOW);
                            return;
                        }
                    }
                    mutated.add(mobVariant);
                    dirty = true;
                    break;
                }
                // Armor-stand branch: add an entity variant entry for an armor
                // stand carrying an equipment loadout. A held armor-stand loot-
                // prefab item (from the PREFAB_LOOT_ENTITY creative tab) links
                // the loadout via NBT_LOOT_PREFAB_ID; a plain vanilla armor
                // stand adds a bare stand. Like the spawn-egg branch the cell
                // rolls AIR vs the stand, and a deferred entity pass spawns +
                // equips it (CarriageContentsPlacer.spawnVariantMob applies the
                // linked pool via EntityVariantApplicator).
                if (held.getItem() == net.minecraft.world.item.Items.ARMOR_STAND) {
                    net.minecraft.resources.ResourceLocation standId =
                        net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(
                            net.minecraft.world.entity.EntityType.ARMOR_STAND);
                    String standPrefabId = null;
                    net.minecraft.world.item.component.CustomData standCustom =
                        held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                    if (standCustom != null) {
                        CompoundTag customTag = standCustom.copyTag();
                        if (customTag.contains(PrefabUseHandler.NBT_LOOT_PREFAB_ID, net.minecraft.nbt.Tag.TAG_STRING)) {
                            String id = customTag.getString(PrefabUseHandler.NBT_LOOT_PREFAB_ID);
                            if (!id.isEmpty()) standPrefabId = id;
                        }
                    }
                    if (wasEmpty) {
                        // Seed the empty-placeholder sentinel so the picker can
                        // still roll "stay air" vs "spawn stand".
                        mutated.add(VariantState.of(CarriageVariantBlocks.emptyPlaceholder()));
                    }
                    VariantState standVariant = VariantState.ofMob(
                            standId, null, 1, games.brennan.dungeontrain.editor.VariantRotation.NONE)
                        .withLinkedLootPrefabId(standPrefabId);
                    if (mutated.size() >= MAX_ENTRIES) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_cell_full", MAX_ENTRIES), ChatFormatting.YELLOW);
                        return;
                    }
                    for (VariantState existing : mutated) {
                        if (!allowRepeat && existing.isMob() && standId.equals(existing.entityId())
                            && Objects.equals(existing.linkedLootPrefabId(), standPrefabId)) {
                            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.armor_stand_variant_already_in_cell"), ChatFormatting.YELLOW);
                            return;
                        }
                    }
                    mutated.add(standVariant);
                    dirty = true;
                    break;
                }
                BlockState capturedState;
                CompoundTag itemBeNbt;
                String linkedPrefabId = null;
                VariantPainting addedPainting = VariantPainting.NONE;
                BlockState bucketSource = VariantLiquids.sourceStateFrom(held);
                if (held.isEmpty()) {
                    // Empty hand → add the empty-placeholder sentinel.
                    // CarriageVariantBlocks.isEmptyPlaceholder translates this
                    // back to Blocks.AIR at spawn time, so the variant means
                    // "leave this position empty in the rolled carriage".
                    capturedState = CarriageVariantBlocks.emptyPlaceholder();
                    itemBeNbt = null;
                } else if (bucketSource != null) {
                    // Filled bucket → add the fluid's SOURCE state. A bucket is
                    // not a BlockItem so it would otherwise fall into the reject
                    // below, and only level=0 survives placement: a flowing state
                    // has nothing feeding it in a carriage and drains to air.
                    // Buckets carry no block-entity or loot-prefab payload.
                    capturedState = bucketSource;
                    itemBeNbt = null;
                } else if (held.is(net.minecraft.world.item.Items.PAINTING) && PaintingPass.paintingState(Direction.NORTH) != null) {
                    // A painting item → a Fast Paintings painting row hung whole at spawn
                    // (PaintingPass). Its picture, if the stack names one, becomes the row's.
                    capturedState = PaintingPass.paintingState(Direction.NORTH);
                    itemBeNbt = null;
                    addedPainting = PaintingPass.fromItem(held, level.registryAccess());
                } else if (!(held.getItem() instanceof BlockItem blockItem)) {
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.hold_to_add_variant"),
                        ChatFormatting.YELLOW);
                    return;
                } else {
                    capturedState = blockItem.getBlock().defaultBlockState();
                    net.minecraft.world.item.component.CustomData heldData = held.get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
                    itemBeNbt = heldData == null ? null : heldData.copyTag();
                    // Loot-prefab discriminator lives in CUSTOM_DATA (set by
                    // ModCreativeTabs.buildPrefabStack); capture it so the
                    // variant remembers which template it came from.
                    net.minecraft.world.item.component.CustomData custom =
                        held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                    if (custom != null) {
                        CompoundTag customTag = custom.copyTag();
                        if (customTag.contains(PrefabUseHandler.NBT_LOOT_PREFAB_ID, net.minecraft.nbt.Tag.TAG_STRING)) {
                            String id = customTag.getString(PrefabUseHandler.NBT_LOOT_PREFAB_ID);
                            if (!id.isEmpty()) linkedPrefabId = id;
                        }
                    }
                }
                if (wasEmpty && !seedEmptyCellFromWorld(player, level, plot, localPos, mutated)) {
                    return;
                }
                // Orient newVariant against the (now-final) predecessor list:
                // lock to the most recent existing entry whose state has a
                // direction so adding more blocks to a cell defaults to
                // matching what's already there.
                RotationApplier.OrientedState oriented =
                    RotationApplier.orientToPredecessors(capturedState, mutated);
                VariantState newVariant = withNewRowDefaults(HeadAim.aim(new VariantState(
                    oriented.state(), itemBeNbt, 1, oriented.rotation(), linkedPrefabId)
                    .withPainting(addedPainting), localPos, plot.footprint()));
                // Rot Free: the cell owns its rows' orientation, so the new row takes it from the
                // same block, then the most similar block type, then the most recent facing — the
                // rule every sibling applies to it too (VariantRowOrientation.keepOwnOrientation).
                if (plot.lockIdAt(localPos) > 0 && plot.rotationFreeAt(localPos)) {
                    newVariant = orientedToCell(newVariant, mutated);
                }
                if (mutated.size() >= MAX_ENTRIES) {
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_cell_full", MAX_ENTRIES), ChatFormatting.YELLOW);
                    return;
                }
                // A sign added to a "same in cell" cell takes the cell's text.
                newVariant = SignRowEdits.joinShared(mutated, newVariant);
                for (VariantState existing : mutated) {
                    // Two rows linked to different loot prefabs are distinct
                    // even if their state + beNbt match — the link makes them
                    // semantically different variants. Mob entries also share
                    // the empty-placeholder sentinel state but are distinguished
                    // by entityId, so include it in the dedup key (otherwise
                    // adding the empty-placeholder to a cell already
                    // containing a mob entry false-positives). A group
                    // reference only *displays* as its placeholder state — it
                    // is not that block — so it never blocks a concrete add.
                    if (!allowRepeat && !existing.isGroupRef()
                        && existing.state().equals(newVariant.state())
                        && Objects.equals(existing.blockEntityNbt(), newVariant.blockEntityNbt())
                        && Objects.equals(existing.linkedLootPrefabId(), newVariant.linkedLootPrefabId())
                        && Objects.equals(existing.entityId(), newVariant.entityId())
                        && existing.painting().equals(newVariant.painting())) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_already_in_cell"), ChatFormatting.YELLOW);
                        return;
                    }
                }
                mutated.add(newVariant);
                dirty = true;
            }
            case REMOVE -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                mutated.remove(idx);
                if (mutated.size() < CarriageVariantBlocks.MIN_STATES_PER_ENTRY) {
                    dropCell = true;
                }
                dirty = true;
            }
            case CLEAR -> {
                if (wasEmpty) return;
                dropCell = true;
                dirty = true;
            }
            case REPLACE_WITH_HELD -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState replacement = replaceWithHeld(player, plot, localPos, mutated, idx);
                if (replacement == null) return;
                mutated.set(idx, replacement);
                dirty = true;
            }
            case TOGGLE_WATERLOGGED -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState old = mutated.get(idx);
                net.minecraft.world.level.block.state.BlockState wet = old.isMob() || old.isGroupRef()
                    || CarriageVariantBlocks.isEmptyPlaceholder(old.state()) ? null : VariantWaterlog.toggle(old.state());
                if (wet == null) {
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.cannot_hold_water"),
                        ChatFormatting.YELLOW);
                    return;
                }
                VariantState replacement = old.withState(wet, old.blockEntityNbt());
                for (int i = 0; i < mutated.size(); i++) {
                    VariantState other = mutated.get(i);
                    if (i != idx && !other.isGroupRef() && sameCandidate(other, replacement)) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_already_in_cell"),
                            ChatFormatting.YELLOW);
                        return;
                    }
                }
                mutated.set(idx, replacement);
                actionBar(player, Component.translatable(VariantWaterlog.isWaterlogged(wet)
                    ? "chat.dungeontrain.editor_bar.variant_menu.waterlogged"
                    : "chat.dungeontrain.editor_bar.variant_menu.dried", blockName(wet)), ChatFormatting.GREEN);
                dirty = true;
            }
            case BUMP_WEIGHT -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                int newWeight = Math.max(1, mutated.get(idx).weight() + packet.delta());
                mutated.set(idx, mutated.get(idx).withWeight(newWeight));
                dirty = true;
            }
            // Typed weight from the cmd-click number pad. Same clamp as the stepper,
            // so typing can't reach a value the arrows couldn't.
            case SET_WEIGHT -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                int newWeight = Math.max(1, packet.delta());
                if (newWeight == mutated.get(idx).weight()) return;
                mutated.set(idx, mutated.get(idx).withWeight(newWeight));
                dirty = true;
            }
            case SET_ROTATION_MODE -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                int ord = packet.delta();
                VariantRotation.Mode[] modes = VariantRotation.Mode.values();
                if (ord < 0 || ord >= modes.length) return;
                VariantRotation prev = mutated.get(idx).rotation();
                int seedMask = prev.dirMask();
                int validMask = RotationApplier.validDirMask(mutated.get(idx).state());
                // Seed mask when transitioning from a no-mask state (RANDOM)
                // so the canonical constructor doesn't collapse the new mode
                // back to RANDOM and the cycle visibly advances.
                if (modes[ord] == VariantRotation.Mode.LOCK && seedMask == 0) {
                    // A button or lever starts on the surface it was placed on, not the roof (slot 0).
                    BlockState rowState = mutated.get(idx).state();
                    seedMask = AttachFacing.isAttach(rowState)
                        ? RotationApplier.lockToCurrent(rowState).dirMask()
                        : Integer.lowestOneBit(validMask);
                } else if (modes[ord] == VariantRotation.Mode.OPTIONS && seedMask == 0) {
                    seedMask = validMask;
                }
                VariantRotation next = new VariantRotation(modes[ord], seedMask);
                mutated.set(idx, mutated.get(idx).withRotation(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_ROTATION_DIRS -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                int newMask = packet.delta() & VariantRotation.ALL_SLOTS_MASK;
                VariantRotation prev = mutated.get(idx).rotation();
                VariantRotation next = new VariantRotation(prev.mode(), newMask);
                mutated.set(idx, mutated.get(idx).withRotation(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_HALF_MODE -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                int ord = packet.delta();
                VariantHalf.Mode[] modes = VariantHalf.Mode.values();
                if (ord < 0 || ord >= modes.length) return;
                VariantHalf next = new VariantHalf(modes[ord]);
                mutated.set(idx, mutated.get(idx).withHalf(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_ACTIVE_MODE -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                int ord = packet.delta();
                VariantActive.Mode[] modes = VariantActive.Mode.values();
                if (ord < 0 || ord >= modes.length) return;
                VariantActive next = new VariantActive(modes[ord]);
                mutated.set(idx, mutated.get(idx).withActive(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_CONNECT_MODE -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                if (!VariantConnect.canConnect(mutated.get(idx).state())) return;
                if (packet.delta() < 0 || packet.delta() >= VariantConnect.Mode.values().length) return;
                mutated.set(idx, mutated.get(idx).withConnect(VariantConnect.Mode.fromOrdinal(packet.delta())));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_CONNECT_ARMS -> {
                // Lock's arms are the entry's own stored state properties — rewrite them.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!VariantConnect.canConnect(entry.state())) return;
                int arms = packet.delta() & VariantConnect.ALL;
                mutated.set(idx, entry.withState(VariantConnect.force(entry.state(), arms), entry.blockEntityNbt()));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_GROWTH -> {
                // delta = VariantGrowth.toInt(); the canonical constructor clamps the range.
                if (wasEmpty) return;
                if (!plot.supportsGrowth()) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (entry.isMob() || entry.isGroupRef() || !GrowthShapes.canGrow(entry.state())) return;
                VariantGrowth next = VariantGrowth.fromInt(packet.delta());
                if (!GrowthShapes.growsBothWays(entry.state())) {
                    next = next.withDir(GrowthShapes.effectiveDir(entry.state(), next.dir()));
                }
                mutated.set(idx, entry.withGrowth(next.isDefault() ? VariantGrowth.NONE : next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_PAINTING -> {
                // stateString = VariantPainting token; blank turns the option off.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (entry.isMob() || entry.isGroupRef() || !PaintingPass.isPainting(entry.state())) return;
                VariantPainting next = VariantPainting.parse(packet.stateString());
                if (next == null) return;
                mutated.set(idx, entry.withPainting(PaintingPass.normalise(next, level.registryAccess())));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_CANDLES -> {
                // stateString = VariantCandles token; blank = as placed.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (entry.isMob() || entry.isGroupRef() || !VariantCandles.isCandle(entry.state())) return;
                VariantCandles next = VariantCandles.parse(packet.stateString());
                if (next == null) return;
                // A fixed count is stored in the state too, so the row's icon shows it.
                BlockState shown = next.isDefault() || next.isRandom() ? entry.state()
                    : entry.state().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.CANDLES, next.count());
                mutated.set(idx, entry.withState(shown, entry.blockEntityNbt()).withCandles(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_SIGN_MOUNT, SET_SIGN_SHARED, SET_SIGN_WAXED, SET_SIGN_TEXT, SET_SIGN_LOCKED -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                List<VariantState> next = signEdit(mutated, idx, packet, plot.supportsConnectMode());
                if (next == null) return;
                mutated.clear();
                mutated.addAll(next);
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_CHARGES -> {
                // delta = VariantCharges.toInt(); the canonical constructor clamps the range.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (entry.isMob() || entry.isGroupRef() || !VariantCharges.isChargeable(entry.state())) return;
                mutated.set(idx, entry.withCharges(
                    VariantCharges.fromInt(packet.delta()).clampedTo(VariantCharges.maxFor(entry.state()))));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_BED_COLOURS -> {
                // delta = VariantBedColours mask; an empty mask falls back to white only.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                // A white cushion row takes the stage colours too; a bed keeps dyes only.
                VariantBedColours next = new VariantBedColours(packet.delta());
                if (VariantCushions.isWhiteCushion(entry)) {
                    mutated.set(idx, entry.withBedColours(next));
                } else {
                    if (entry.isMob() || entry.isGroupRef() || !VariantBedColours.isWhiteBed(entry.state())) return;
                    mutated.set(idx, entry.withBedColours(next.dyesOnly()));
                }
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_POT, ADD_POT_PLANT, REMOVE_POT_PLANT -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (entry.isMob() || entry.isGroupRef() || !FlowerPots.isPot(entry.state())) return;
                VariantPot next = potEdit(entry.pot(), packet, player);
                if (next == null) return;
                mutated.set(idx, entry.withPot(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_SLIME -> {
                // delta = VariantSlime mask; the canonical VariantState constructor drops the type
                // bits on a slime / magma cube row.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob() || !VariantSlime.isSlime(entry.entityId())) return;
                VariantSlime next = new VariantSlime(packet.delta());
                if (next.equals(entry.slime())) return;
                mutated.set(idx, entry.withSlime(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_VILLAGER_MODE -> {
                // delta = VariantVillager.Mode ordinal; only a villager mob row carries one.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob() || !VariantVillager.isVillager(entry.entityId())) return;
                VariantVillager.Mode next = VariantVillager.Mode.fromOrdinal(packet.delta());
                if (next == entry.villager()) return;
                mutated.set(idx, entry.withVillager(next));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SAVE_PLAYER_MOB -> {
                // The data comes from the server's own edit session, never from the packet.
                CompoundTag data = PlayerMobRowEditSession.takePending(player);
                if (data == null || wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob() || entry.isGroupRef() || !VariantPlayerMob.isPlayerMob(entry.entityId())) return;
                if (Objects.equals(entry.blockEntityNbt(), data)) return;
                mutated.set(idx, entry.withState(entry.state(), data));
                dirty = true;
            }
            case BUMP_TRAPPED, SET_TRAPPED -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (entry.isMob() || entry.isGroupRef() || !TrappedChestRoll.isTrappable(entry.state())) return;
                int next = packet.op() == BlockVariantEditPacket.Op.SET_TRAPPED
                    ? Math.max(0, Math.min(VariantState.MAX_TRAPPED, packet.delta()))
                    : TrappedChestRoll.wrapChance(entry.trapped(), packet.delta());
                if (next == entry.trapped()) return;
                mutated.set(idx, entry.withTrapped(next));
                dirty = true;
            }
            case BUMP_DIFF_MIN -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob()) return;
                VariantDifficulty band = entry.difficulty();
                // Wrap min in [0, upperBound] — upperBound is max (or MAX_TIER
                // when the band is unbounded). Mirrors BUMP_FILL_MIN.
                int cur = band.min();
                int upperBound = band.max() == VariantDifficulty.ALL
                    ? VariantDifficulty.MAX_TIER : band.max();
                int next0;
                if (packet.delta() < 0 && cur <= 0) {
                    next0 = upperBound;
                } else if (packet.delta() > 0 && cur >= upperBound) {
                    next0 = 0;
                } else {
                    next0 = Math.max(0, Math.min(upperBound, cur + packet.delta()));
                }
                mutated.set(idx, entry.withDifficulty(band.withMin(next0)));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            // Typed min level from the cmd-click number pad — clamped under the max, as the
            // stepper wraps under it.
            case SET_DIFF_MIN -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob()) return;
                VariantDifficulty band = entry.difficulty();
                int upperBound = band.max() == VariantDifficulty.ALL
                    ? VariantDifficulty.MAX_TIER : band.max();
                int next0 = Math.max(0, Math.min(upperBound, packet.delta()));
                if (next0 == band.min()) return;
                mutated.set(idx, entry.withDifficulty(band.withMin(next0)));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            // Typed max level; -1 is "all". A finite max below the min pulls the min down.
            case SET_DIFF_MAX -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob()) return;
                VariantDifficulty band = entry.difficulty();
                int next0 = packet.delta() < 0
                    ? VariantDifficulty.ALL
                    : Math.min(VariantDifficulty.MAX_TIER, packet.delta());
                if (next0 == band.max()) return;
                int newMin = band.min();
                if (next0 != VariantDifficulty.ALL && newMin > next0) newMin = next0;
                mutated.set(idx, entry.withDifficulty(new VariantDifficulty(newMin, next0)));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case BUMP_DIFF_MAX -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.isMob()) return;
                VariantDifficulty band = entry.difficulty();
                // Cycle ALL → 0 → 1 … → MAX_TIER → ALL. Mirrors BUMP_FILL_MAX.
                int cur = band.max();
                int next0;
                if (packet.delta() > 0) {
                    next0 = cur == VariantDifficulty.ALL ? 0 : cur + 1;
                    if (next0 > VariantDifficulty.MAX_TIER) next0 = VariantDifficulty.ALL;
                } else {
                    next0 = cur == VariantDifficulty.ALL
                        ? VariantDifficulty.MAX_TIER
                        : (cur == 0 ? VariantDifficulty.ALL : cur - 1);
                }
                // Bring min down if it would exceed the new finite ceiling.
                int newMin = band.min();
                if (next0 != VariantDifficulty.ALL && newMin > next0) newMin = next0;
                mutated.set(idx, entry.withDifficulty(new VariantDifficulty(newMin, next0)));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case SET_COND_TARGET, ADD_COND_VALUE, REMOVE_COND_VALUE, CLEAR_COND, TOGGLE_COND_VALUE -> {
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                VariantConditionEdits.Result result = switch (packet.op()) {
                    case SET_COND_TARGET -> VariantConditionEdits.setTarget(entry.condition(),
                        packet.stateString(), plot.groupRefs().lockIdsInUse(), plot.lockIdAt(localPos),
                        VariantConditionEdits.variantSides(plot, localPos));
                    case ADD_COND_VALUE -> VariantConditionEdits.addHeld(
                        VariantConditionEdits.withDefaultSides(entry.condition(), VariantConditionEdits.variantSides(plot, localPos)),
                        player.getMainHandItem());
                    case TOGGLE_COND_VALUE -> VariantConditionEdits.toggleValue(
                        VariantConditionEdits.withDefaultSides(entry.condition(), VariantConditionEdits.variantSides(plot, localPos)),
                        packet.stateString());
                    case REMOVE_COND_VALUE -> new VariantConditionEdits.Result(
                        entry.condition().withValueRemoved(packet.delta()), null);
                    default -> new VariantConditionEdits.Result(VariantCondition.NONE, null);
                };
                if (result.condition() == null) {
                    if (result.refusalKey() != null) {
                        actionBar(player, Component.translatable(result.refusalKey()), ChatFormatting.YELLOW);
                    }
                    return;
                }
                mutated.set(idx, entry.withCondition(result.condition()));
                VariantConditionMemory.record(
                    VariantConditionMemory.key(plot.key(), localPos, plot.lockIdAt(localPos)), result.condition());
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            case PREFILL_COND -> {
                // If opened on a row with no condition: take the one last changed here, else the
                // nearest row's. A row that already has one keeps it.
                if (wasEmpty) return;
                int idx = packet.entryIndex();
                if (idx < 0 || idx >= mutated.size()) return;
                VariantState entry = mutated.get(idx);
                if (!entry.condition().isDefault()) return;
                List<VariantCondition> rows = new ArrayList<>(mutated.size());
                for (VariantState s : mutated) rows.add(s.condition());
                VariantCondition fill = VariantConditionMemory.prefillFor(
                    VariantConditionMemory.recall(
                        VariantConditionMemory.key(plot.key(), localPos, plot.lockIdAt(localPos))),
                    rows, idx);
                if (fill == null) return;
                mutated.set(idx, entry.withCondition(fill));
                VariantEditorPreviewState.setPinned(plot.key(), localPos, idx);
                dirty = true;
            }
            default -> {
                // CYCLE_LOCK_ID and COPY handled above; nothing else expected.
                return;
            }
        }

        if (!dirty) return;

        // Lock-group propagation: if the targeted cell is part of a lock
        // group, apply the same mutation to every sibling cell so the
        // group stays in sync.
        int lockId = plot.lockIdAt(localPos);
        Set<BlockPos> targets = lockId > 0 ? plot.positionsWithLockId(lockId) : Set.of(localPos);
        if (targets.isEmpty()) targets = Set.of(localPos);

        // Rot Free: each cell owns its rows' rotation and flip. An orientation edit stays on this
        // cell; any other edit still reaches the whole group, but every sibling keeps its own
        // orientation on the rows it already had (VariantRowOrientation).
        boolean ownOrientation = lockId > 0 && plot.rotationFreeAt(localPos);
        boolean orientationEdit = packet.op() == BlockVariantEditPacket.Op.SET_ROTATION_MODE
            || packet.op() == BlockVariantEditPacket.Op.SET_ROTATION_DIRS
            || packet.op() == BlockVariantEditPacket.Op.SET_HALF_MODE;
        if (ownOrientation && orientationEdit) targets = Set.of(localPos);

        for (BlockPos target : targets) {
            if (dropCell) {
                plot.remove(target);
                VariantEditorPreviewState.clearPinned(plot.key(), target);
            } else if (mutated.size() >= CarriageVariantBlocks.MIN_STATES_PER_ENTRY) {
                List<VariantState> rows = ownOrientation && !target.equals(localPos)
                    ? VariantRowOrientation.keepOwnOrientation(plot.statesAt(target), mutated)
                    : mutated;
                plot.put(target, rows);
            }
        }
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] BlockVariantMenu save failed for {}: {}",
                plot.key(), e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
            // Fall through — still re-sync so the client reflects committed state.
        }
        games.brennan.dungeontrain.advancement.ModAdvancementTriggers.EDITOR_ACTION.get()
            .trigger(player, "used_block_variant");

        // CLEAR / REMOVE-to-empty drop the cell, which also drops its
        // lockId (CarriageVariantBlocks.remove). Refresh the all-faces
        // lock-id overlay so the badges disappear immediately.
        if (dropCell) {
            VariantOverlayRenderer.pushLockIdSnapshot(player);
        }

        if (dropCell) {
            BlockPos child = childCell(player, plot);
            if (child != null && child.equals(localPos)) {
                // The stacked group panel's cell went empty: close that panel, keep the main one.
                CHILD_CELL.remove(player.getUUID());
                DungeonTrainNet.sendTo(player, BlockVariantSyncPacket.emptyChild());
                OpenMenu open = INSTANCE.open(player);
                if (open != null && open.variantId().equals(plot.key())) resyncMain(player, plot, open.localPos());
                return;
            }
            INSTANCE.remove(player);
            CHILD_CELL.remove(player.getUUID());
            DungeonTrainNet.sendTo(player, BlockVariantSyncPacket.empty());
            return;
        }

        resyncSameFace(player, plot, localPos);
    }

    /**
     * Per player: the cell whose menu is stacked above the main one — any cell of the lock group a
     * "+ Group N" row was right-clicked for. Edits there already reach the whole group. Cleared
     * whenever the main menu opens, closes or moves to another cell.
     */
    private static final java.util.Map<java.util.UUID, BlockPos> CHILD_CELL =
        new java.util.concurrent.ConcurrentHashMap<>();

    /** The stacked panel's cell, when the player has one open on {@code plot}. */
    @Nullable
    private static BlockPos childCell(ServerPlayer player, BlockVariantPlot plot) {
        OpenMenu open = INSTANCE.open(player);
        if (open == null || !open.variantId().equals(plot.key())) return null;
        return CHILD_CELL.get(player.getUUID());
    }

    /** Sync the stacked panel; the client lays it out above the main panel, so no anchor is sent. */
    private static void sendChild(ServerPlayer player, BlockVariantPlot plot, BlockPos cell) {
        List<VariantState> states = plot.statesAt(cell);
        if (states == null) {
            CHILD_CELL.remove(player.getUUID());
            DungeonTrainNet.sendTo(player, BlockVariantSyncPacket.emptyChild());
            return;
        }
        DungeonTrainNet.sendTo(player, buildSyncPacket(plot, cell, states, plot.lockIdAt(cell),
            Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 1, 0)).withSlot(BlockVariantSyncPacket.SLOT_CHILD));
    }

    /**
     * Right-click on a "+ Group N" row ({@code row} of the cell at {@code localPos}): stack group
     * N's menu above. It shows the lowest cell of the group, so the same group always opens the
     * same cell. Swaps an already-open stacked panel.
     */
    private static void openGroupMenu(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos, int row) {
        List<VariantState> states = plot.statesAt(localPos);
        if (states == null || row < 0 || row >= states.size()) return;
        VariantState entry = states.get(row);
        if (!entry.isGroupRef()) return;
        java.util.Set<BlockPos> cells = plot.positionsWithLockId(entry.groupRef());
        if (cells.isEmpty()) {
            actionBar(player, Component.translatable(
                "chat.dungeontrain.editor_bar.variant_menu.group_menu_no_cells", entry.groupRef()),
                ChatFormatting.YELLOW);
            return;
        }
        BlockPos cell = java.util.Collections.min(cells);
        CHILD_CELL.put(player.getUUID(), cell);
        sendChild(player, plot, cell);
    }

    /** Close the stacked group panel, leaving the main menu open. */
    private static void closeGroupMenu(ServerPlayer player) {
        CHILD_CELL.remove(player.getUUID());
        DungeonTrainNet.sendTo(player, BlockVariantSyncPacket.emptyChild());
    }

    /**
     * Re-sync the targeted cell using the face the menu was originally
     * anchored to (the open record). Avoids re-running
     * {@code player.pick(...)} — which would let the panel pop onto a
     * wrapping side face when the billboarded panel extends past the
     * block edge.
     */
    private static void resyncSameFace(ServerPlayer player, BlockVariantPlot plot,
                                       BlockPos localPos) {
        BlockPos child = childCell(player, plot);
        if (child != null && child.equals(localPos)) {
            // An edit in the stacked group panel: refresh it, and the main panel under it, whose
            // group row may have changed (it reads the group's liveness).
            sendChild(player, plot, child);
            OpenMenu open = INSTANCE.open(player);
            if (open != null && open.variantId().equals(plot.key())) resyncMain(player, plot, open.localPos());
            return;
        }
        resyncMain(player, plot, localPos);
        if (child != null) sendChild(player, plot, child);
    }

    /** {@link #resyncSameFace} for the main panel alone. */
    private static void resyncMain(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos) {
        OpenMenu open = INSTANCE.open(player);
        boolean sameMenu = open != null
            && open.variantId().equals(plot.key())
            && open.localPos().equals(localPos);

        // A floating panel has no cell to re-derive an anchor from — plot.origin() for a Copies
        // variant is the room plot's corner, so recomputing would drop the panel on the floor over
        // there after every button press. Reuse the basis it was opened with instead.
        if (sameMenu && open.isFloating()) {
            List<VariantState> states = plot.statesAt(localPos);
            DungeonTrainNet.sendTo(player, buildSyncPacket(plot, localPos,
                states == null ? List.of() : states, plot.lockIdAt(localPos),
                open.anchor(), open.right(), open.up()));
            return;
        }

        Direction face;
        Vec3 up;
        if (sameMenu) {
            face = open.face();
            up = open.up();
        } else {
            face = Direction.UP;
            up = MenuPanelGeometry.computeUp(face, player);
        }
        // Stay on the half the menu was opened from — for a two-space cell that may not be the
        // owning cell itself.
        BlockPos worldPos = sameMenu && open.anchorWorld() != null
            ? open.anchorWorld()
            : plot.origin().offset(localPos);
        sendSync(player, plot, localPos, worldPos, face, up);
    }

    /**
     * Cycle the cell's lock-id: 0 → next free positive integer; non-zero
     * → 0. Operates only on the targeted cell — to join an existing
     * group, the player must use Copy / Paste of a clipboard item.
     *
     * <p>If the cell has no entries yet (no states), refuse with a hint —
     * locking only makes sense on populated cells.</p>
     */
    private static void cycleLockId(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos) {
        if (plot.statesAt(localPos) == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.add_variant_before_locking"), ChatFormatting.YELLOW);
            return;
        }
        int current = plot.lockIdAt(localPos);
        int next = current > 0 ? 0 : plot.nextFreeLockId();
        plot.setLockId(localPos, next);
        // Conditional cells beside it follow the group they now touch (a re-locked column keeps them).
        VariantConditionRetarget.around(plot, localPos);
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] BlockVariantMenu lock save failed for {}: {}",
                plot.key(), e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
        }
        // Refresh the all-faces lock-id overlay immediately so the player
        // sees the badge appear/disappear without waiting for the next
        // VariantOverlayRenderer tick.
        VariantOverlayRenderer.pushLockIdSnapshot(player);
        resyncSameFace(player, plot, localPos);
    }

    /**
     * Cycle how the cell rolls across a repeating room's copies: follow the room
     * → one roll for every copy → a fresh roll in each.
     *
     * <p>{@link VariantCopyRoll#DEFAULT} is the room's own Copies setting, which
     * is why it is a state and not the absence of one: it repeats the cell in an
     * Exact room and varies it in a Dynamic one, and the other two override that
     * in either direction.</p>
     *
     * <p><b>A lock group moves as one.</b> Every cell in a group draws a single
     * index, so a member rolling differently from its siblings would show a
     * different block from them — the exact thing the lock exists to prevent.
     * Setting any member sets the group.</p>
     *
     * <p>Refused where the template does not repeat, and where the cell has no
     * candidates yet, for the same reasons {@link #cycleLockId} refuses: a
     * setting with nothing to apply to is one the author cannot see the effect
     * of.</p>
     */
    private static void cycleCopyRoll(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos) {
        if (!plot.supportsCopySettings()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_roll_needs_dimensional_room"),
                ChatFormatting.YELLOW);
            return;
        }
        if (plot.statesAt(localPos) == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.add_variant_first"), ChatFormatting.YELLOW);
            return;
        }
        VariantCopyRoll next = plot.copyRollAt(localPos).next();
        plot.setCopyRoll(localPos, next);
        int lockId = plot.lockIdAt(localPos);
        if (lockId > 0) {
            for (BlockPos sibling : plot.positionsWithLockId(lockId)) {
                if (!sibling.equals(localPos)) plot.setCopyRoll(sibling, next);
            }
        }
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] BlockVariantMenu copy-roll save failed for {}: {}",
                plot.key(), e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
        }
        actionBar(player, switch (next) {
            case DEFAULT -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_roll_default");
            case EXACT -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_roll_exact");
            case VARY -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_roll_vary");
        }, ChatFormatting.AQUA);
        resyncSameFace(player, plot, localPos);
    }

    /**
     * Toggle the cell's lock group between one shared rotation (Rot Lock, the default) and a
     * rotation rolled per cell (Rot Free). Written to every cell of the group, so the group always
     * agrees — the setting belongs to the group, the cell is only where it is stored. Ignored on an
     * ungrouped cell, which already rolls by its own position; the menu draws no Rot pill there.
     */
    private static void toggleRotationFree(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos) {
        int lockId = plot.lockIdAt(localPos);
        if (lockId <= 0 || plot.statesAt(localPos) == null) return;
        boolean next = !plot.rotationFreeAt(localPos);
        // Back to Rot Lock: while free, the cells may each have taken their own rotation settings.
        // Rot Lock means one rotation for the group, so every cell takes this cell's rows.
        List<VariantState> rows = plot.statesAt(localPos);
        for (BlockPos member : plot.positionsWithLockId(lockId)) {
            if (!next && !member.equals(localPos) && rows != null
                    && rows.size() >= CarriageVariantBlocks.MIN_STATES_PER_ENTRY) {
                plot.put(member, rows);
            }
            plot.setRotationFree(member, next);
        }
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] BlockVariantMenu rotation-free save failed for {}: {}",
                plot.key(), e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
        }
        actionBar(player, Component.translatable(next
            ? "chat.dungeontrain.editor_bar.variant_menu.rotation_free"
            : "chat.dungeontrain.editor_bar.variant_menu.rotation_locked", lockId), ChatFormatting.AQUA);
        resyncSameFace(player, plot, localPos);
    }

    /**
     * Cycle which tiles of a repeating room the cell applies in: both → copies only → not copies.
     *
     * <p>Where the cell does not apply it is skipped at stamp time, so the block the room's own
     * template laid stands there instead — see {@link VariantCopyScope}.</p>
     *
     * <p><b>A lock group moves as one</b>, as it does for {@link #cycleCopyRoll}: the setting
     * belongs to the group, the cell is only where it is stored. Setting any member sets the
     * group, so a grouped block never stands in the copies at one cell and not at its sibling.</p>
     */
    private static void cycleCopyScope(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos) {
        if (!plot.supportsCopySettings()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_scope_needs_dimensional_room"),
                ChatFormatting.YELLOW);
            return;
        }
        if (plot.statesAt(localPos) == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.add_variant_first"), ChatFormatting.YELLOW);
            return;
        }
        VariantCopyScope next = plot.copyScopeAt(localPos).next();
        plot.setCopyScope(localPos, next);
        int lockId = plot.lockIdAt(localPos);
        if (lockId > 0) {
            for (BlockPos sibling : plot.positionsWithLockId(lockId)) {
                if (!sibling.equals(localPos)) plot.setCopyScope(sibling, next);
            }
        }
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] BlockVariantMenu copy-scope save failed for {}: {}",
                plot.key(), e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
        }
        actionBar(player, switch (next) {
            case BOTH -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_scope_both");
            case COPIES -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_scope_copies");
            case NOT_COPIES -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_scope_not_copies");
        }, ChatFormatting.AQUA);
        resyncSameFace(player, plot, localPos);
    }

    /**
     * SET_SPAN_MODE: the cell-wide multi-space setting — how a single block fills the two spaces
     * of a cell that also holds a door / bed. A tall-plant cell has no span to set: its single blocks
     * always take the bottom space. {@code packed} is
     * {@link VariantSpan#toByte}; the menu only sends explicit spans. Not copied to lock-group
     * siblings: each cell's footprint is its own.
     */
    private static void setSpan(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos, int packed) {
        List<VariantState> states = plot.statesAt(localPos);
        if (states == null || MultiBlockFootprint.cellFootprint(states) == null
                || MultiBlockFootprint.cellIsTallPlant(states)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_needs_multiblock"),
                ChatFormatting.YELLOW);
            return;
        }
        VariantSpan next = VariantSpan.fromByte(packed);
        if (next.isDefault()) return;
        plot.setSpan(localPos, next);
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] BlockVariantMenu span save failed for {}: {}",
                plot.key(), e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
        }
        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span", describe(next)), ChatFormatting.AQUA);
        resyncSameFace(player, plot, localPos);
    }

    /** Action-bar wording for a span — only the sections that apply. */
    private static Component describe(VariantSpan s) {
        Component count = switch (s.count()) {
            case ONE -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_count_one");
            case TWO -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_count_two");
            case RANDOM -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_count_random");
        };
        Component position = !s.usesPosition() ? Component.empty() : switch (s.position()) {
            case FIRST -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_position_first");
            case SECOND -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_position_second");
            case RANDOM -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_position_random");
        };
        Component fill = !s.usesFill() ? Component.empty()
            : s.fill() == VariantSpan.Fill.SAME
                ? Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_fill_same")
                : Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_fill_random");
        return Component.translatable("chat.dungeontrain.editor_bar.variant_menu.span_description", count, position, fill);
    }

    /**
     * PREVIEW_ENTRY: replace the world block at {@code localPos} (and any
     * lock-group siblings) with the entry at {@code entryIndex}. The
     * sidecar — state list, weights, lockId — is untouched. Lock-group
     * propagation matches spawn-time semantics: a locked group rolls one
     * index and renders the same state across all sibling cells, so the
     * editor preview must match.
     *
     * <p>Out-of-range indices and missing cells return silently; the
     * client can be slightly stale relative to the sidecar.</p>
     *
     * <p>A v9 reference row previews what it points at rather than its own
     * placeholder. Any single preview is necessarily arbitrary — the
     * referenced group rolls afresh per carriage — so it is drawn at
     * {@code (world seed, index 0)}, which at least shows a genuinely
     * possible outcome and shows the same one on every click.</p>
     */
    private static void previewEntry(ServerLevel level, BlockVariantPlot plot,
                                     BlockPos localPos, int entryIndex) {
        List<VariantState> current = plot.statesAt(localPos);
        if (current == null) return;
        if (entryIndex < 0 || entryIndex >= current.size()) return;
        VariantState picked = current.get(entryIndex);
        if (picked.isGroupRef()) {
            VariantState followed = VariantGroupRefs.follow(picked, plot.groupRefs(),
                plot.groupRefs().graph(), level.getSeed(), 0);
            if (followed == null) return;  // dead reference — nothing to show
            picked = followed;
        }

        int lockId = plot.lockIdAt(localPos);
        Set<BlockPos> targets = lockId > 0 ? plot.positionsWithLockId(lockId) : Set.of(localPos);
        if (targets.isEmpty()) targets = Set.of(localPos);

        // Guarded so an observer facing a previewed cell does not pulse on the row click —
        // a display rewrite, not a gameplay event (ObserverBlockStampMixin).
        VariantState shown = picked;
        Set<BlockPos> cells = targets;
        CarriageStampGuard.run(() -> {
            for (BlockPos target : cells) {
                BlockPos worldPos = plot.origin().offset(target);
                SilentBlockOps.setBlockSilentNoCascade(level, worldPos, shown.state(), shown.blockEntityNbt());
            }
        });
    }

    /**
     * OPEN_LINKED_CONTAINER: previewing the linked variant's barrel/chest
     * at the cell, then opening the container-contents menu on top of it.
     *
     * <p>Aligns the cell-level container link with the variant's
     * {@code linkedLootPrefabId} so the menu reads + writes through the
     * intended template. If the cell already had a different link, this
     * action overwrites it — the variant's row is the user's most recent
     * authoritative statement about what loot lives here.</p>
     */
    private static void openLinkedContainer(ServerPlayer player, ServerLevel level,
                                            BlockVariantPlot plot, BlockPos localPos,
                                            int entryIndex) {
        List<VariantState> current = plot.statesAt(localPos);
        if (current == null || entryIndex < 0 || entryIndex >= current.size()) return;
        VariantState picked = current.get(entryIndex);
        String prefabId = picked.linkedLootPrefabId();
        if (prefabId == null) return;
        if (LootPrefabStore.load(prefabId).isEmpty()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.loot_template_missing", prefabId),
                ChatFormatting.YELLOW);
            return;
        }
        // Place the variant block at the cell so the container menu has a
        // real container to anchor on. Lock-group siblings stay in sync.
        previewEntry(level, plot, localPos, entryIndex);

        ContainerContentsStore store = ContainerContentsStore.loadFor(plot.key());
        String existing = store.linkAt(localPos);
        if (!java.util.Objects.equals(existing, prefabId)) {
            store.setLink(localPos, prefabId);
            try {
                store.save();
            } catch (IOException e) {
                LOGGER.error("[DungeonTrain] OpenLinkedContainer link save failed for {}: {}",
                    plot.key(), e.toString());
                actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
                return;
            }
        }

        OpenMenu open = INSTANCE.open(player);
        Direction face = open != null ? open.face() : Direction.UP;
        Vec3 up = open != null ? open.up() : MenuPanelGeometry.computeUp(face, player);
        // Close the block-variant menu — the container menu takes over.
        INSTANCE.remove(player);
        CHILD_CELL.remove(player.getUUID());
        DungeonTrainNet.sendTo(player, BlockVariantSyncPacket.empty());
        ContainerContentsMenuController.openAt(player, plot, localPos, face, up);
    }

    /**
     * OPEN_PLAYER_MOB: open the PlayerMob mod's screen on a stand-in of the row's mob. The block
     * variant menu stays open underneath, so the save that follows the screen closing is
     * authorised like any other edit of this cell.
     */
    private static void openPlayerMob(ServerPlayer player, ServerLevel level,
                                      BlockVariantPlot plot, BlockPos localPos, int entryIndex) {
        List<VariantState> current = plot.statesAt(localPos);
        if (current == null || entryIndex < 0 || entryIndex >= current.size()) return;
        VariantState row = current.get(entryIndex);
        if (!row.isMob() || row.isGroupRef() || !VariantPlayerMob.isPlayerMob(row.entityId())) return;
        BlockPos worldPos = plot.origin().offset(localPos);
        if (!PlayerMobRowEditSession.open(player, level, plot.key(), localPos, entryIndex, worldPos, row)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.player_mob_edit_failed"),
                ChatFormatting.YELLOW);
        }
    }

    /**
     * COPY: build a clipboard ItemStack capturing the cell's states + lockId
     * + (when authored) the cell's container contents pool. The pool snapshot
     * is read from the same {@link ContainerContentsStore} the loot menu writes
     * to, so a chest cell's hand-tuned drop pool round-trips through paste
     * instead of resetting to empty on the new cell.
     */
    private static void handleCopy(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos) {
        Clipboard clip = buildClipboardStack(player, plot, localPos);
        if (clip == null) return;
        // Same delivery as middle-click: into the hotbar, over the held slot when it is full.
        giveToHotbar(player, clip);
    }

    /**
     * Middle-click on a group-reference row: put that group in the hotbar as a clipboard locked to
     * it — the same thing Copy on one of the group's own cells produces, so Add makes a reference
     * and right-click paste rebuilds the group. Works when no cell carries the group any more,
     * from the options the reference keeps.
     */
    private static void copyGroupEntry(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos, int idx) {
        List<VariantState> rows = plot.statesAt(localPos);
        if (rows == null || idx < 0 || idx >= rows.size() || !rows.get(idx).isGroupRef()) return;
        VariantState row = rows.get(idx);
        int group = row.groupRef();
        List<VariantState> options = plot.groupRefs().statesForLockId(group);
        if (options == null || options.isEmpty()) options = row.groupStates();
        if (options.isEmpty()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.no_cell_uses_lock_id", group),
                ChatFormatting.YELLOW);
            return;
        }
        ItemStack stack = new ItemStack(ModItems.VARIANT_CLIPBOARD.get());
        // The group's Rot Lock / Rot Free travels with it, so a group rebuilt from this copy faces
        // the way the original did.
        boolean rotationFree = plot.positionsWithLockId(group).stream().anyMatch(plot::rotationFreeAt);
        VariantClipboardItem.writeClipboardTag(stack, VariantClipboardItem.withRefRotation(
            VariantClipboardItem.withRotationFree(
                VariantClipboardItem.encodeStates(plot.groupRefs().refreshed(options, group), group), rotationFree),
            row.rotation()));
        giveToHotbar(player, new Clipboard(stack, Component.translatable("chat.dungeontrain.editor_bar.clipboard.summary",
            options.size(), Component.translatable("chat.dungeontrain.editor_bar.clipboard.lock_suffix", group),
            Component.empty(), Component.empty(), Component.empty())));
    }

    /**
     * The cell a look at {@code local} copies: a door's top half (or any square of a painting)
     * copies the cell the menu opens on. Shared with the hover push that arms middle-click copy
     * ({@code VariantOverlayRenderer}), so the two can never disagree on which cell is targeted.
     */
    static BlockPos copyCell(ServerLevel level, BlockVariantPlot plot, BlockPos local) {
        return MultiBlockFootprint.ownerCell(plot, paintingCell(level, plot, local));
    }

    /** A freshly-built clipboard item plus the action-bar summary describing what it captured. */
    private record Clipboard(ItemStack stack, Component summary) {}

    /**
     * Middle-click shortcut for {@link #handleCopy}: resolve the plot + cell
     * the player is looking at (same preamble {@link #toggle} uses — no open
     * menu required) and deliver the clipboard item straight to the hotbar.
     *
     * <p>Driven by {@link games.brennan.dungeontrain.net.BlockVariantCopyPickPacket},
     * whose client half only fires when the crosshair is on a cell that
     * actually has variants — so vanilla pick-block keeps working everywhere
     * else in the editor.</p>
     */
    public static void copyAtCrosshair(ServerPlayer player) {
        if (!player.hasPermissions(2)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copy_requires_op"), ChatFormatting.RED);
            return;
        }
        ServerLevel level = player.serverLevel();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();

        HitResult hit = player.pick(TOGGLE_REACH, 1.0f, false);
        if (!(hit instanceof BlockHitResult bhit) || bhit.getType() == HitResult.Type.MISS) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.look_at_block_to_copy"), ChatFormatting.YELLOW);
            return;
        }
        // From the targeted block, as the menu itself now resolves — copying a cell you can see but
        // are not standing in is the same gesture.
        BlockVariantPlot plot = BlockVariantPlot.resolveAtPos(level, bhit.getBlockPos(), dims);
        if (plot == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.not_in_variant_plot"), ChatFormatting.YELLOW);
            return;
        }
        BlockPos localPos = bhit.getBlockPos().subtract(plot.origin());
        if (!plot.inBounds(localPos)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.block_outside_plot"), ChatFormatting.YELLOW);
            return;
        }
        localPos = copyCell(level, plot, localPos);

        Clipboard clip = buildClipboardStack(player, plot, localPos);
        if (clip == null) return;
        giveToHotbar(player, clip);
    }

    /**
     * Build the clipboard {@link ItemStack} for {@code localPos} — the cell's
     * candidate list + lock-id + (when authored) its container contents pool,
     * read from the same {@link ContainerContentsStore} the loot menu writes
     * to, so a chest cell's hand-tuned drop pool round-trips through paste
     * instead of resetting to empty on the new cell.
     *
     * <p>Sends the "nothing to copy" action bar itself and returns {@code null}
     * when the cell has too few candidates to be worth copying; on success the
     * caller decides the wording, since delivery differs (copied vs switched
     * to an identical clipboard already in the hotbar).</p>
     */
    private static @Nullable Clipboard buildClipboardStack(ServerPlayer player, BlockVariantPlot plot,
                                                           BlockPos localPos) {
        List<VariantState> current = plot.statesAt(localPos);
        if (current == null || current.size() < CarriageVariantBlocks.MIN_STATES_PER_ENTRY) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.nothing_to_copy", CarriageVariantBlocks.MIN_STATES_PER_ENTRY),
                ChatFormatting.YELLOW);
            return null;
        }
        int lockId = plot.lockIdAt(localPos);
        ContainerContentsPool pool = ContainerContentsStore.loadFor(plot.key()).poolAt(localPos);
        boolean poolCaptured = !pool.isEmpty() || !pool.isDefaultRange();
        // The two repeating-room settings ride along with the lock-id: they are authored on the
        // cell, so a copy that dropped them handed back a cell that read the same in the menu and
        // stamped differently down the hall.
        VariantCopyRoll roll = plot.copyRollAt(localPos);
        VariantCopyScope scope = plot.copyScopeAt(localPos);
        ItemStack stack = new ItemStack(ModItems.VARIANT_CLIPBOARD.get());
        CompoundTag tag = VariantClipboardItem.withRotationFree(
            VariantClipboardItem.withSpan(VariantClipboardItem.encodeStates(current, lockId,
                poolCaptured ? pool : null, roll, scope), plot.spanAt(localPos)),
            lockId > 0 && plot.rotationFreeAt(localPos));
        // A Rot Free group's cells each face their own way, so the copy remembers which way this
        // one faces: Add then makes a reference pinned to it (GroupRefFacing), and the same group
        // can be added again from a cell facing another way.
        if (lockId > 0 && plot.rotationFreeAt(localPos)) {
            BlockState standing = player.serverLevel().getBlockState(plot.origin().offset(localPos));
            tag = VariantClipboardItem.withRefRotation(tag, RotationApplier.lockToCurrent(standing));
        }
        VariantClipboardItem.writeClipboardTag(stack, tag);
        Component lockSuffix = lockId > 0
            ? Component.translatable("chat.dungeontrain.editor_bar.clipboard.lock_suffix", lockId)
            : Component.empty();
        Component poolSuffix = poolCaptured
            ? Component.translatable("chat.dungeontrain.editor_bar.clipboard.pool_suffix", pool.size())
            : Component.empty();
        Component rollSuffix = roll.isDefault() ? Component.empty()
            : Component.translatable("chat.dungeontrain.editor_bar.clipboard.roll_suffix", rollName(roll));
        Component scopeSuffix = scope.isDefault() ? Component.empty()
            : Component.translatable("chat.dungeontrain.editor_bar.clipboard.scope_suffix", scopeName(scope));
        return new Clipboard(stack, Component.translatable("chat.dungeontrain.editor_bar.clipboard.summary", current.size(), lockSuffix, poolSuffix, rollSuffix, scopeSuffix));
    }

    /** Translatable label for a non-default copy roll (the enum's displayName() is English-only). */
    private static Component rollName(VariantCopyRoll roll) {
        return switch (roll) {
            case DEFAULT -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.roll.default");
            case EXACT -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.roll.exact");
            case VARY -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.roll.vary");
        };
    }

    /** Translatable label for a copy scope (the enum's displayName() is English-only). */
    private static Component scopeName(VariantCopyScope scope) {
        return switch (scope) {
            case BOTH -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.scope.both");
            case COPIES -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.scope.copies");
            case NOT_COPIES -> Component.translatable("chat.dungeontrain.editor_bar.variant_menu.scope.not_copies");
        };
    }

    /**
     * Put {@code clip} in the player's hand.
     *
     * <p>Mirrors vanilla pick-block's "already have it" behaviour first: when
     * an identical clipboard (same item, same captured payload) is already in
     * the hotbar, just switch to that slot rather than minting a duplicate.</p>
     *
     * <p>Otherwise slot choice is vanilla's
     * {@link net.minecraft.world.entity.player.Inventory#getSuitableHotbarSlot()}:
     * the selected slot when it's empty, else the first empty hotbar slot,
     * else the selected slot — i.e. a full hotbar means the held stack is
     * displaced. The displaced stack goes back into the inventory and is
     * only dropped when there's nowhere left to put it, so nothing is
     * silently destroyed.</p>
     */
    private static void giveToHotbar(ServerPlayer player, Clipboard clip) {
        net.minecraft.world.entity.player.Inventory inv = player.getInventory();

        int existing = findInHotbar(inv, clip.stack());
        if (existing >= 0) {
            selectSlot(player, inv, existing);
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.switched_to_clipboard", clip.summary()), ChatFormatting.GREEN);
            return;
        }

        int slot = inv.getSuitableHotbarSlot();
        ItemStack displaced = inv.getItem(slot);
        inv.setItem(slot, clip.stack());
        selectSlot(player, inv, slot);
        if (!displaced.isEmpty() && !inv.add(displaced)) {
            player.drop(displaced, false);
        }
        player.inventoryMenu.broadcastChanges();
        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.copied", clip.summary()), ChatFormatting.GREEN);
    }

    /**
     * Hotbar slot holding a clipboard identical to {@code stack} (same item and
     * same captured components — the encoded states / lock-id / pool live in
     * {@code CUSTOM_DATA}), or {@code -1} when there is none.
     */
    private static int findInHotbar(net.minecraft.world.entity.player.Inventory inv, ItemStack stack) {
        for (int i = 0; i < net.minecraft.world.entity.player.Inventory.getSelectionSize(); i++) {
            if (ItemStack.isSameItemSameComponents(inv.getItem(i), stack)) return i;
        }
        return -1;
    }

    /** Set the held hotbar slot server-side and tell the client so its selection follows. */
    private static void selectSlot(ServerPlayer player, net.minecraft.world.entity.player.Inventory inv, int slot) {
        inv.selected = slot;
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(slot));
    }

    /**
     * Capture the current world block as a {@link VariantState} for ADD-on-empty-cell
     * seeding.
     *
     * <p>A liquid base is normalised to its source state — a captured {@code level=3} flow has
     * nothing feeding it once stamped into a carriage and would drain to air.</p>
     */
    /**
     * Seed a cell that has no sidecar entry yet with what the world already
     * holds at that position: the block standing there (via
     * {@link #captureBaseVariant}), or an armor stand floating in an air cell
     * (via {@link #captureArmorStandBaseVariant}). Shared by every Add branch
     * whose new entry needs a concrete base to fall back on.
     *
     * @return {@code true} if a base was appended to {@code mutated};
     *         {@code false} after telling the player the target is bare air.
     */
    private static boolean seedEmptyCellFromWorld(ServerPlayer player, ServerLevel level,
                                                  BlockVariantPlot plot, BlockPos localPos,
                                                  List<VariantState> mutated) {
        BlockPos worldPos = plot.origin().offset(localPos);
        BlockState baseState = level.getBlockState(worldPos);
        if (baseState.isAir()) {
            // Air cell — but an armor stand may float here as an entity (the
            // stand isn't a block). Capture it, with its current gear, as the
            // base candidate so "add a block to a placed armor stand" yields a
            // stand-or-block variant. Truly-empty air (no stand) still needs a
            // base.
            VariantState standBase = captureArmorStandBaseVariant(level, worldPos);
            if (standBase == null) {
                actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.place_base_first"),
                    ChatFormatting.YELLOW);
                return false;
            }
            mutated.add(standBase);
            return true;
        }
        // A player head seeding a cell looks into the room (HeadAim).
        mutated.add(HeadAim.aim(captureBaseVariant(level, worldPos, baseState), localPos, plot.footprint()));
        return true;
    }

    private static @Nullable VariantState captureBaseVariant(ServerLevel level, BlockPos clicked, BlockState rawBaseState) {
        if (rawBaseState.isAir()) return null;
        BlockState baseState = VariantLiquids.toSource(rawBaseState);
        CompoundTag beNbt = null;
        if (baseState.hasBlockEntity()) {
            BlockEntity be = level.getBlockEntity(clicked);
            if (be != null) beNbt = be.saveWithoutMetadata(level.registryAccess());
        }
        VariantState base = new VariantState(baseState, beNbt, 1, RotationApplier.lockToCurrent(baseState));
        return VariantBlockInteractions.withWholePainting(level, clicked, base);
    }

    /**
     * {@link VariantRowOrientation#orientToCell} for the clicked cell's own new row, with its state
     * turned to a locked facing so state and rotation stay aligned, as on any other Add.
     */
    static VariantState orientedToCell(VariantState row, List<VariantState> cellRows) {
        VariantState out = VariantRowOrientation.orientToCell(row, cellRows);
        VariantRotation rot = out.rotation();
        if (rot.mode() != VariantRotation.Mode.LOCK || Integer.bitCount(rot.dirMask()) != 1) return out;
        BlockState turned = RotationApplier.applySlot(out.state(), Integer.numberOfTrailingZeros(rot.dirMask()));
        return turned == out.state() ? out : out.withState(turned, out.blockEntityNbt());
    }

    /**
     * A freshly added row's option defaults: a candle starts lit with a Random count, so a new
     * candle row varies without the author touching it; a sign with no text of its own starts
     * waxed, so passengers can't rewrite it. Everything else is unchanged.
     */
    static VariantState withNewRowDefaults(VariantState v) {
        if (v.isMob()) return v;
        if (SignVariants.isSign(v.state())) {
            return v.withState(v.state(), SignVariants.defaultNbt(v.state(), v.blockEntityNbt()));
        }
        if (!VariantCandles.isCandle(v.state())) return v;
        return v.withActive(VariantActive.active()).withCandles(VariantCandles.RANDOM);
    }

    /** The cell's rows after one of the Sign popup's edits, or {@code null} to ignore it. */
    @org.jetbrains.annotations.Nullable
    static List<VariantState> signEdit(List<VariantState> rows, int idx, BlockVariantEditPacket packet,
                                       boolean autoAllowed) {
        return switch (packet.op()) {
            case SET_SIGN_MOUNT -> SignRowEdits.setMount(rows, idx, packet.delta(), autoAllowed);
            case SET_SIGN_SHARED -> SignRowEdits.setShared(rows, idx, packet.delta() != 0);
            case SET_SIGN_WAXED -> SignRowEdits.setWaxed(rows, idx, packet.delta() != 0);
            case SET_SIGN_LOCKED -> SignRowEdits.setLocked(rows, idx, packet.delta() != 0);
            case SET_SIGN_TEXT -> {
                SignVariants.Text text = SignVariants.fromWire(packet.stateString());
                yield text == null ? null : SignRowEdits.setText(rows, idx, text);
            }
            default -> null;
        };
    }

    /**
     * The flower pot option after one of the Plant popup's edits, or {@code null} to ignore it
     * (unknown plant, nothing pottable held, list full).
     */
    @org.jetbrains.annotations.Nullable
    private static VariantPot potEdit(VariantPot current, BlockVariantEditPacket packet, ServerPlayer player) {
        String arg = packet.stateString() == null ? "" : packet.stateString().trim();
        switch (packet.op()) {
            case SET_POT -> {
                return arg.isEmpty() ? VariantPot.NONE : VariantPot.RANDOM;
            }
            case ADD_POT_PLANT -> {
                ResourceLocation plant = arg.isEmpty()
                    ? FlowerPots.plantOf(player.getMainHandItem()) : ResourceLocation.tryParse(arg);
                if (plant == null || FlowerPots.pottedFor(plant) == null) {
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.pot_hold_plant"),
                        ChatFormatting.YELLOW);
                    return null;
                }
                if (current.plants().size() >= VariantPot.MAX_PLANTS) return null;
                return current.withPlant(plant);
            }
            case REMOVE_POT_PLANT -> {
                ResourceLocation plant = ResourceLocation.tryParse(arg);
                return plant == null ? null : current.withoutPlant(plant);
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * The cell a hung painting's square belongs to — the painting's anchor, when that lies inside
     * the plot — so every square of a painting opens (and copies) the one cell that varies the whole
     * painting. {@code local} unchanged for anything else.
     */
    private static BlockPos paintingCell(ServerLevel level, BlockVariantPlot plot, BlockPos local) {
        PaintingPass.Whole whole = PaintingPass.whole(level, plot.origin().offset(local));
        if (whole == null) return local;
        BlockPos anchor = whole.anchor().subtract(plot.origin());
        return plot.inBounds(anchor) ? anchor : local;
    }

    /**
     * Capture an armor stand floating at {@code worldPos} (an air cell) as a
     * base variant candidate, snapshotting its current equipment / pose into
     * entity NBT so it respawns identically through the entity-NBT path in
     * {@link games.brennan.dungeontrain.train.CarriageContentsPlacer#spawnVariantMob}.
     * Lets an author start a stand-or-block variant from a placed armor stand
     * (whose cell has an air block). Returns {@code null} when no armor stand
     * occupies the cell, so truly-empty air still falls through to the
     * base-block requirement.
     */
    private static @Nullable VariantState captureArmorStandBaseVariant(ServerLevel level, BlockPos worldPos) {
        java.util.List<net.minecraft.world.entity.decoration.ArmorStand> stands =
            level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                new net.minecraft.world.phys.AABB(worldPos));
        if (stands.isEmpty()) return null;
        CompoundTag snapshot = new CompoundTag();
        stands.get(0).saveWithoutId(snapshot);
        // Drop transient / identity / position fields: spawnVariantMob assigns a
        // fresh UUID and moves the entity to the cell, so keeping these would
        // only pin the captured world position or cause initial drift.
        for (String key : new String[]{"Pos", "Motion", "Rotation", "UUID",
                "FallDistance", "OnGround", "Air", "Fire", "PortalCooldown"}) {
            snapshot.remove(key);
        }
        net.minecraft.resources.ResourceLocation standId =
            net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(
                net.minecraft.world.entity.EntityType.ARMOR_STAND);
        return VariantState.ofMob(standId, snapshot, 1, VariantRotation.NONE);
    }

    /**
     * Shift-click on a row name: build the row's replacement from the
     * player's main hand, or return {@code null} (after telling the player
     * why) when nothing should change. Resolves the held stack the way
     * {@code ADD} does — empty hand, filled bucket, or block item — and
     * carries the old row's orientation over via
     * {@link TemplateBlocksMenuController#transferProperties} so a facing
     * stair swapped for another stair keeps pointing the same way. Weight,
     * rotation lock, half mode and difficulty band are preserved; the loot
     * link follows the held item, so a plain block clears a stale one.
     * A variant clipboard means the same thing it means on Add — a group
     * reference — and may also retarget an existing reference row.
     */
    private static VariantState replaceWithHeld(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos,
                                                List<VariantState> rows, int idx) {
        VariantState old = rows.get(idx);
        ItemStack held = player.getMainHandItem();
        if (held.getItem() instanceof VariantClipboardItem) {
            return replaceWithClipboard(player, plot, localPos, rows, idx, held);
        }
        if (old.isMob() || old.isGroupRef()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.replace_only_block_rows"),
                ChatFormatting.YELLOW);
            return null;
        }
        BlockState newState;
        CompoundTag newBeNbt = null;
        String linkedPrefabId = null;
        BlockState bucketSource = VariantLiquids.sourceStateFrom(held);
        if (held.isEmpty()) {
            newState = CarriageVariantBlocks.emptyPlaceholder();
        } else if (bucketSource != null) {
            newState = bucketSource;
        } else if (held.getItem() instanceof BlockItem blockItem) {
            newState = TemplateBlocksMenuController.transferProperties(old.state(), blockItem.getBlock());
            net.minecraft.world.item.component.CustomData heldData =
                held.get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
            newBeNbt = heldData == null ? null : heldData.copyTag();
            net.minecraft.world.item.component.CustomData custom =
                held.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            if (custom != null) {
                CompoundTag customTag = custom.copyTag();
                if (customTag.contains(PrefabUseHandler.NBT_LOOT_PREFAB_ID, net.minecraft.nbt.Tag.TAG_STRING)) {
                    String id = customTag.getString(PrefabUseHandler.NBT_LOOT_PREFAB_ID);
                    if (!id.isEmpty()) linkedPrefabId = id;
                }
            }
        } else {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.hold_to_replace_variant"), ChatFormatting.YELLOW);
            return null;
        }
        VariantState replacement = old.withState(newState, newBeNbt).withLinkedLootPrefabId(linkedPrefabId);
        if (sameCandidate(old, replacement)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.row_already_this_block"), ChatFormatting.YELLOW);
            return null;
        }
        for (int i = 0; i < rows.size(); i++) {
            VariantState other = rows.get(i);
            if (i != idx && !other.isGroupRef() && sameCandidate(other, replacement)) {
                actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.variant_already_in_cell"), ChatFormatting.YELLOW);
                return null;
            }
        }
        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.replaced_block", blockName(old.state()), blockName(newState)),
            ChatFormatting.GREEN);
        return replacement;
    }

    /**
     * Shift-click with a variant clipboard in hand: the row becomes a reference to the
     * clipboard's lock group, under the same rules the Add button applies to a clipboard
     * (locked source, not this cell's own group, group exists, no reference cycle, one
     * reference per group per cell). Mob rows are refused; a reference row is retargeted.
     * Only the row's weight survives — rotation, half and difficulty are meaningless on a
     * reference and {@link VariantState#ofGroupRef} leaves them at their defaults.
     */
    private static VariantState replaceWithClipboard(ServerPlayer player, BlockVariantPlot plot, BlockPos localPos,
                                                     List<VariantState> rows, int idx, ItemStack held) {
        VariantState old = rows.get(idx);
        if (old.isMob()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.cannot_replace_mob_row"), ChatFormatting.YELLOW);
            return null;
        }
        CompoundTag clipTag = VariantClipboardItem.readClipboardTag(held);
        int refGroup = VariantClipboardItem.decodeLockId(clipTag);
        if (refGroup <= 0) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.clipboard_unlocked_source"),
                ChatFormatting.YELLOW);
            return null;
        }
        int cellLock = plot.lockIdAt(localPos);
        if (refGroup == cellLock) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.cannot_reference_own_group", refGroup), ChatFormatting.YELLOW);
            return null;
        }
        List<VariantState> targetStates = groupOptionsFor(plot, refGroup, held);
        if (targetStates == null) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.no_cell_uses_lock_id", refGroup), ChatFormatting.YELLOW);
            return null;
        }
        if (wouldLoop(plot, targetStates, cellLock)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.group_would_loop", refGroup, cellLock), ChatFormatting.YELLOW);
            return null;
        }
        VariantState replacement = VariantState.ofGroupRef(refGroup, targetStates,
            VariantClipboardItem.decodeRefRotation(clipTag)).withWeight(old.weight());
        if (GroupRefFacing.sameRef(old, replacement)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.row_already_references_group", refGroup), ChatFormatting.YELLOW);
            return null;
        }
        for (int i = 0; i < rows.size(); i++) {
            if (i != idx && GroupRefFacing.sameRef(rows.get(i), replacement)) {
                actionBar(player, alreadyReferences(replacement), ChatFormatting.YELLOW);
                return null;
            }
        }
        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.variant_menu.replaced_with_group_reference", rowName(old), refGroup),
            ChatFormatting.GREEN);
        return replacement;
    }

    /**
     * The options a new reference to {@code refGroup} copies: the group as this template knows it
     * (a cell, or another reference's copy), else the options on the held clipboard — so a group
     * copied from a template where it no longer has cells, or from another template, can still be
     * referenced. {@code null} when neither has any. Nested references carry their own copies.
     */
    @Nullable
    private static List<VariantState> groupOptionsFor(BlockVariantPlot plot, int refGroup, ItemStack held) {
        List<VariantState> known = plot.groupRefs().statesForLockId(refGroup);
        List<VariantState> options = known != null && !known.isEmpty()
            ? known
            : VariantClipboardItem.decodeStates(VariantClipboardItem.readClipboardTag(held));
        if (options.isEmpty()) return null;
        return plot.groupRefs().refreshed(options, refGroup);
    }

    /**
     * True when referencing a group with {@code options} from a cell in {@code cellLock} would
     * close a loop. Walks the options themselves rather than the group's id, because a clipboard's
     * group may not exist in this template yet.
     */
    private static boolean wouldLoop(BlockVariantPlot plot, List<VariantState> options, int cellLock) {
        if (cellLock <= 0) return false;
        for (VariantState s : options) {
            if (!s.isGroupRef()) continue;
            if (VariantGroupRefs.reaches(plot.groupRefs(), s.groupRef(), cellLock)) return true;
        }
        return false;
    }

    /** "This cell already references group N" — with the facing when the reference pins one. */
    private static Component alreadyReferences(VariantState ref) {
        int slot = GroupRefFacing.slotOf(ref);
        if (slot < 0) {
            return Component.translatable("chat.dungeontrain.editor_bar.common.cell_already_references_group", ref.groupRef());
        }
        return Component.translatable("chat.dungeontrain.editor_bar.common.cell_already_references_group_facing",
            ref.groupRef(), GroupRefFacing.facingLabel(ref));
    }

    private static Component rowName(VariantState row) {
        return row.isGroupRef() ? Component.translatable("chat.dungeontrain.editor_bar.variant_menu.group_row", row.groupRef()) : blockName(row.state());
    }

    /** The dedup key {@code ADD} uses: state, block-entity payload, loot link and entity id. */
    private static boolean sameCandidate(VariantState a, VariantState b) {
        return a.state().equals(b.state())
            && Objects.equals(a.blockEntityNbt(), b.blockEntityNbt())
            && Objects.equals(a.linkedLootPrefabId(), b.linkedLootPrefabId())
            && Objects.equals(a.entityId(), b.entityId());
    }

    private static Component blockName(BlockState state) {
        return CarriageVariantBlocks.isEmptyPlaceholder(state)
            ? Component.translatable("chat.dungeontrain.editor_bar.variant_menu.empty_block")
            : state.getBlock().getName();
    }
}
