package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.StageBlocksSyncPacket;
import games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks;
import games.brennan.dungeontrain.block.stage.StageStoneFamily;
import games.brennan.dungeontrain.block.stage.StageWoodFamily;
import games.brennan.dungeontrain.net.StagePaletteEditPacket;
import games.brennan.dungeontrain.net.StagePaletteSyncPacket;
import games.brennan.dungeontrain.net.StagePanelEditPacket;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;

import static games.brennan.dungeontrain.editor.EditorFeedback.actionBar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side driver for the Stage Blocks panel (the "stage V menu") — the sibling billboard
 * beside the Stages panel that shows a stage's aggregated blocks + per-part strips and hosts the
 * replace / hide-unused actions. Mirrors {@link BlockVariantMenuController}'s
 * toggle/applyEdit/sendSync shape with a per-player open map.
 *
 * <p><b>Deliberate divergence</b> from the block-variant menu: no
 * {@link BlockVariantPlot#resolveAt} plot check — the Stages panel sits at the editor door
 * outside any plot, and its existing gate edits already run plot-free via
 * {@code /dt editor stage …}. OP≥2 plus an actively-stamped editor category is the gate.</p>
 */
public final class StagePanelController extends PlayerMenuController<String> {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The open record is the stage id the player's panel is open on (lowercased). */
    public static final StagePanelController INSTANCE = new StagePanelController();

    /**
     * The {@link StageBlockIndex#generation()} the open panels were last synced at — the same
     * change signal the row strips key on, so a part save / sidecar edit / stage duplicate made
     * OUTSIDE the panel (in a plot, or via chat commands) refreshes every open panel too, not
     * just the two panel-op paths. Checked once per level tick by {@link #resyncIfStale}.
     */
    private static volatile long lastSyncedGeneration = -1;

    private StagePanelController() {
        super("StagePanel", "stage");
    }

    @Override
    protected String requiresOpKey() {
        return "chat.dungeontrain.editor_bar.stage_panel.requires_op";
    }

    @Override
    protected String keyOf(String state) {
        return state;
    }

    @Override
    protected void resync(ServerPlayer player, String stageId) {
        if (StageStore.exists(stageId)) {
            sendSync(player, stageId);
        } else {
            close(player);
        }
    }

    /** Stage panels are shared rather than per-player — another author may be looking at the stage this step just changed. */
    @Override
    public void resyncAfterHistory(ServerPlayer player) {
        resyncAllOpen(player.server);
    }

    @Override
    public void clearAll() {
        super.clearAll();
        lastSyncedGeneration = -1;
    }

    /** Resync every open panel when the stage-blocks index has changed since the last sync. */
    public static void resyncIfStale(MinecraftServer server) {
        long gen = StageBlockIndex.generation();
        if (gen == lastSyncedGeneration) return;
        lastSyncedGeneration = gen;
        resyncAllOpen(server);
    }

    /** Apply a {@link StagePanelEditPacket} op, with OP validation. Runs on the server thread. */
    public static void applyEdit(ServerPlayer player, StagePanelEditPacket packet) {
        if (!INSTANCE.requireOp(player)) return;
        INSTANCE.armUndo(player);
        switch (packet.op()) {
            case OPEN -> openPanel(player, packet.stageId());
            case CLOSE -> close(player);
            case SWAP_BLOCK -> swapBlock(player, packet);
            case TOGGLE_HIDE_UNUSED -> toggleHideUnused(player);
        }
    }

    private static void openPanel(ServerPlayer player, String rawStageId) {
        String stageId = rawStageId == null ? "" : rawStageId.toLowerCase(Locale.ROOT);
        if (!StageStore.exists(stageId)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.no_such_stage", rawStageId), ChatFormatting.YELLOW);
            return;
        }
        if (EditorStampedCategoryState.current().isEmpty()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.enter_category_first"), ChatFormatting.YELLOW);
            return;
        }
        INSTANCE.put(player, stageId);
        sendSync(player, stageId);
    }

    private static void close(ServerPlayer player) {
        INSTANCE.remove(player);
        DungeonTrainNet.sendTo(player, StageBlocksSyncPacket.closed());
        DungeonTrainNet.sendTo(player, StagePaletteSyncPacket.closed());
    }

    // ---------------------------------------------------------------- Stage Palette panel

    /** Apply a {@link StagePaletteEditPacket} op, with OP validation. Runs on the server thread. */
    public static void applyPaletteEdit(ServerPlayer player, StagePaletteEditPacket packet) {
        if (!player.hasPermissions(2)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.palette_requires_op"), ChatFormatting.RED);
            return;
        }
        INSTANCE.armUndo(player);
        String stageId = packet.stageId() == null ? "" : packet.stageId().toLowerCase(Locale.ROOT);
        // The editor screen's Palette page edits any stage it shows; the world-space panel only the
        // one it has open, since its rows are that snapshot.
        if (!packet.fromScreen() && !stageId.equals(INSTANCE.open(player))) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.open_stage_panel_first"), ChatFormatting.YELLOW);
            return;
        }
        // A track edit names a track stage (Default / Nether / Deeper Dark), not a carriage stage.
        boolean track = packet.track();
        Optional<games.brennan.dungeontrain.template.TrackStage> trackStage = track
            ? games.brennan.dungeontrain.template.TrackStage.byId(stageId) : Optional.empty();
        Optional<games.brennan.dungeontrain.template.Stage> stage = track ? Optional.empty() : StageStore.get(stageId);
        if (track ? trackStage.isEmpty() : stage.isEmpty()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.no_such_stage", stageId), ChatFormatting.YELLOW);
            return;
        }
        ServerLevel overworld = player.getServer().overworld();
        games.brennan.dungeontrain.template.StagePalette current = track
            ? TrackStagePaletteBaker.current(trackStage.get())
            : stage.get().palette() != null
                ? stage.get().palette()
                : StagePaletteBaker.deriveFor(overworld, stageId);
        List<String> names = track
            ? games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.names()
            : StagePlaceholderBlocks.names();
        String heldId = heldBlockId(player);
        games.brennan.dungeontrain.template.StagePalette next;
        switch (packet.op()) {
            case SET_OVERRIDE -> {
                if (!names.contains(packet.name())) {
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.unknown_placeholder", packet.name()), ChatFormatting.RED);
                    return;
                }
                if (heldId == null) {
                    // Empty hand ⇒ clear — the same gesture as a CLEAR_OVERRIDE op.
                    next = current.withOverride(packet.name(), null);
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.placeholder_reset", packet.name()), ChatFormatting.YELLOW);
                } else if (heldId.startsWith(DungeonTrain.MOD_ID + ":stage_")
                        || heldId.startsWith(DungeonTrain.MOD_ID + ":"
                            + games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.PREFIX)) {
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.placeholder_to_placeholder"), ChatFormatting.RED);
                    return;
                } else {
                    next = current.withOverride(packet.name(), heldId);
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.placeholder_set", packet.name(), heldId), ChatFormatting.GREEN);
                }
            }
            case CLEAR_OVERRIDE -> {
                next = current.withOverride(packet.name(), null);
                actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.placeholder_reset", packet.name()), ChatFormatting.YELLOW);
            }
            case SET_WOOD -> {
                if (heldId == null) {
                    next = current.withWood(null);
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.wood_family_unlocked"), ChatFormatting.YELLOW);
                } else {
                    Optional<StageWoodFamily> f = StageWoodFamily.owning(heldId);
                    if (f.isEmpty()) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.not_wood_family", heldId), ChatFormatting.RED);
                        return;
                    }
                    next = current.withWood(f.get());
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.wood_family_set", f.get().id()), ChatFormatting.GREEN);
                }
            }
            case SET_STONE -> {
                if (heldId == null) {
                    next = current.withStone(null);
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.stone_family_unlocked"), ChatFormatting.YELLOW);
                } else {
                    Optional<StageStoneFamily> f = StageStoneFamily.owning(heldId, id -> blockById(id).isPresent());
                    if (f.isEmpty()) {
                        actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.not_stone_family", heldId), ChatFormatting.RED);
                        return;
                    }
                    next = current.withStone(f.get());
                    actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.stone_family_set", f.get().id()), ChatFormatting.GREEN);
                }
            }
            case REBAKE -> {
                if (track) TrackStagePaletteBaker.bake(overworld, trackStage.get());
                else StagePaletteBaker.bake(overworld, stageId);
                actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.palette_rebaked"), ChatFormatting.GREEN);
                resyncAllOpen(player.getServer());
                return;
            }
            default -> { return; }
        }
        try {
            if (track) TrackStageStore.save(trackStage.get(), next);
            else StageStore.savePalettes(Map.of(stageId, next));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Stage palette edit failed for '{}': {}", stageId, e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getMessage()), ChatFormatting.RED);
        }
        resyncAllOpen(player.getServer());
    }

    /** Registry id of the block the player holds, or null for an empty / non-block hand. */
    private static String heldBlockId(ServerPlayer player) {
        net.minecraft.world.item.ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || !(held.getItem() instanceof net.minecraft.world.item.BlockItem blockItem)) return null;
        return BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()).toString();
    }

    /** Compose + send the palette snapshot for {@code stageId} — every placeholder's effective target. */
    private static void sendPaletteSync(ServerPlayer player, String stageId, BlockPos anchor) {
        games.brennan.dungeontrain.template.StagePalette pal = StagePlaceholderBlocks.paletteFor(stageId);
        List<StagePaletteSyncPacket.Entry> entries = new ArrayList<>();
        for (games.brennan.dungeontrain.block.stage.PlaceholderBlockSet.Placeholder p : StagePlaceholderBlocks.placeholders()) {
            entries.add(new StagePaletteSyncPacket.Entry(p.name(),
                StagePlaceholderBlocks.effectiveTarget(p, pal), pal.override(p.name()) != null));
        }
        DungeonTrainNet.sendTo(player, new StagePaletteSyncPacket(true, stageId, anchor, entries,
            pal.wood(), pal.stone(), pal.woodLocked(), pal.stoneLocked()));
    }

    /**
     * Auto-open the panel for {@code player} on {@code stageId} (the stage-select hook) — silent
     * no-op when the stage is gone or no editor category is stamped, so a command-block / console
     * {@code stage select} doesn't spam or NPE. Unlike the {@code OPEN} packet op it emits no
     * "enter a category first" hint (selection can happen outside CARRIAGES).
     */
    public static void openFor(ServerPlayer player, String stageId) {
        if (player == null) return;
        String id = stageId == null ? "" : stageId.toLowerCase(Locale.ROOT);
        if (!StageStore.exists(id) || EditorStampedCategoryState.current().isEmpty()) return;
        INSTANCE.put(player, id);
        sendSync(player, id);
    }

    /** Close the panel for {@code player} (the stage-deselect hook). No-op when none is open. */
    public static void closeFor(ServerPlayer player) {
        if (player == null || !INSTANCE.isOpen(player)) return;
        close(player);
    }

    /**
     * Stage-wide swap of the clicked block with the player's <b>held block</b>, orientation-
     * preserving — the "click to replace from hand" flow (reuses #636's held-item capture, applied
     * across every part the stage uses via {@link StageBlockReplacer}). No target-from-list, no
     * confirm: a single click swaps.
     */
    private static void swapBlock(ServerPlayer player, StagePanelEditPacket packet) {
        String stageId = packet.stageId() == null ? "" : packet.stageId().toLowerCase(Locale.ROOT);
        if (!stageId.equals(INSTANCE.open(player))) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.open_stage_panel_first"), ChatFormatting.YELLOW);
            return;
        }
        // Editor-presence gate (the open map isn't cleared on editor exit) — never rewrite part files
        // for a player who has left the editor. Mirrors open()'s stamped-category check.
        if (EditorStampedCategoryState.current().isEmpty()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.enter_category_first"), ChatFormatting.YELLOW);
            return;
        }
        Optional<Block> from = blockById(packet.blockId());
        if (from.isEmpty()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.unknown_block", packet.blockId()), ChatFormatting.RED);
            return;
        }
        // Replacement comes from the hand (mirrors #636's SWAP_BLOCK) — must be a placeable block.
        net.minecraft.world.item.ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || !(held.getItem() instanceof net.minecraft.world.item.BlockItem blockItem)) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.hold_block_to_replace"), ChatFormatting.YELLOW);
            return;
        }
        Block to = blockItem.getBlock();
        if (to == from.get()) {
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.held_block_same"), ChatFormatting.YELLOW);
            return;
        }
        net.minecraft.nbt.CompoundTag heldBeNbt = null;
        if (to.defaultBlockState().hasBlockEntity()) {
            net.minecraft.world.item.component.CustomData data =
                held.get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
            heldBeNbt = data == null ? null : data.copyTag();
        }
        String fromId = packet.blockId();
        String toId = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(to).toString();
        try {
            StageBlockReplacer.Result r = StageBlockReplacer.replaceAcrossStage(
                player.getServer().overworld(), stageId, from.get(), to, heldBeNbt);
            if (r.isEmpty()) {
                player.sendSystemMessage(Component.literal("Editor: no occurrences of " + fromId
                    + " in stage '" + stageId + "'.").withStyle(ChatFormatting.YELLOW));
            } else {
                player.sendSystemMessage(Component.literal("Editor: swapped " + fromId + " → " + toId
                    + " across " + r.partsTouched().size() + " part(s) ("
                    + r.paletteStatesRewritten() + " structural, " + r.sidecarStatesRewritten()
                    + " variant state(s)). Plots re-stamped — unsaved plot edits were reset.")
                    .withStyle(ChatFormatting.GREEN));
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Stage panel swap failed for '{}': {}", stageId, e.toString());
            actionBar(player, Component.translatable("chat.dungeontrain.editor_bar.stage_panel.swap_failed", e.getMessage()), ChatFormatting.RED);
        }
        // Data changed for everyone — refresh every open panel, not just the actor's.
        resyncAllOpen(player.getServer());
    }

    private static void toggleHideUnused(ServerPlayer player) {
        boolean active = EditorPartsStageFilter.toggle();
        // Bulk-set per-part visibility from the toggle: ON snapshots the focused stage's parts as
        // the only displayed ones; OFF displays all. Manual per-part checkboxes and new parts stay
        // put afterward — the snapshot only fires on this toggle.
        if (active) {
            EditorPartVisibility.hideUnused(EditorStageSelection.effective());
        } else {
            EditorPartVisibility.showAll();
        }
        ServerLevel overworld = player.getServer().overworld();
        if (EditorStampedCategoryState.current().orElse(null) == EditorCategory.CARRIAGES) {
            CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
            CarriagePartEditor.stampAllPlots(overworld, dims);
        }
        actionBar(player, active ? Component.translatable("chat.dungeontrain.editor_bar.stage_panel.parts_grid_focused")
                : Component.translatable("chat.dungeontrain.editor_bar.stage_panel.parts_grid_all"),
            active ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        // The flag is global — reflect the new button state on every open panel.
        resyncAllOpen(player.getServer());
    }

    /** Compose + send the panel snapshot for {@code stageId} to {@code player}. */
    public static void sendSync(ServerPlayer player, String stageId) {
        // The editor category was cleared (editor exit) — the panel has no context; close it.
        if (EditorStampedCategoryState.current().isEmpty()) {
            close(player);
            return;
        }
        ServerLevel overworld = player.getServer().overworld();
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        BlockPos anchor = EditorTypeMenus.stagePanelAnchor(dims);
        if (anchor == null) {
            close(player);
            return;
        }
        StageBlockIndex.StageBlocks blocks = StageBlockIndex.blocksForStage(overworld, stageId);
        // Display names are unbounded (greedyString rename) — clamp to the wire budget so a long
        // name can never desync the client (decode allows 256; header text truncates fine).
        String stageName = StageStore.get(stageId)
            .map(games.brennan.dungeontrain.template.Stage::name).orElse(stageId);
        if (stageName.length() > 64) stageName = stageName.substring(0, 64);

        List<StageBlockIndex.BlockUse> aggregated = blocks.aggregated();
        List<StageBlocksSyncPacket.BlockCount> cappedBlocks = new ArrayList<>();
        int blockLimit = Math.min(aggregated.size(), StageBlocksSyncPacket.BLOCKS_CAP);
        for (int i = 0; i < blockLimit; i++) {
            StageBlockIndex.BlockUse u = aggregated.get(i);
            cappedBlocks.add(new StageBlocksSyncPacket.BlockCount(u.blockId(), u.count()));
        }

        List<StageBlocksSyncPacket.PartEntry> parts = new ArrayList<>(blocks.parts().size());
        for (StageBlockIndex.PartBlocks pb : blocks.parts()) {
            List<String> ids = pb.blockIds();
            List<String> capped = ids.size() <= StageBlocksSyncPacket.PART_STRIP_CAP
                ? ids
                : List.copyOf(ids.subList(0, StageBlocksSyncPacket.PART_STRIP_CAP));
            parts.add(new StageBlocksSyncPacket.PartEntry(
                (byte) pb.part().kind().ordinal(), pb.part().name(), capped, ids.size()));
        }

        DungeonTrainNet.sendTo(player, new StageBlocksSyncPacket(true, stageId, stageName, anchor,
            cappedBlocks, aggregated.size(), parts, EditorPartsStageFilter.isActive()));
        BlockPos paletteAnchor = EditorTypeMenus.stagePaletteAnchor(dims);
        if (paletteAnchor != null) sendPaletteSync(player, stageId, paletteAnchor);
    }

    /** Re-send the snapshot to every player with an open panel (shared data changed). */
    public static void resyncAllOpen(MinecraftServer server) {
        if (server == null) return;
        for (Map.Entry<UUID, String> e : INSTANCE.openEntries().entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                INSTANCE.removeById(e.getKey());
                continue;
            }
            INSTANCE.resync(p, e.getValue());
        }
    }

    /** Close the panel for every player showing {@code stageId} — the stage-deleted hook. */
    public static void closeForStage(MinecraftServer server, String stageId) {
        if (server == null || stageId == null) return;
        String key = stageId.toLowerCase(Locale.ROOT);
        for (Map.Entry<UUID, String> e : INSTANCE.openEntries().entrySet()) {
            if (!key.equals(e.getValue())) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) {
                close(p);
            } else {
                INSTANCE.removeById(e.getKey());
            }
        }
    }

    private static Optional<Block> blockById(String id) {
        ResourceLocation loc = ResourceLocation.tryParse(id == null ? "" : id);
        return loc == null ? Optional.empty() : BuiltInRegistries.BLOCK.getOptional(loc);
    }
}
