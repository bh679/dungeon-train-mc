package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-side tick handler that animates variant cells in the editor world
 * so the author sees a live preview of what each entry's chosen rotation
 * would produce at carriage spawn time.
 *
 * <p>Behaviour (editor-only — never fires at carriage spawn):
 * <ul>
 *   <li>Cells with multiple variant entries cycle through entries every
 *       3 seconds (unpinned).</li>
 *   <li>Within each entry slot, if the entry's rotation is RANDOM or
 *       OPTIONS, the direction cycles every 1 second across the
 *       valid+selected direction set. LOCK shows its single direction
 *       statically.</li>
 *   <li>When the author clicks any rotation control on a row, that row's
 *       cell becomes pinned (entry cycle stops; direction cycle continues).
 *       See {@link VariantEditorPreviewState}.</li>
 * </ul></p>
 *
 * <p>Hot-path filter — cells skip the per-tick work unless they would
 * actually animate ({@code entries.size() > 1} or any entry has a
 * non-default rotation). Static / single-entry cells are written once
 * (when the author first enters their plot) and then idle.</p>
 *
 * <p>Performance: rate-gated to 1 Hz (every 20 server ticks). Only OP
 * players in editor plots trigger the scan. Worst case is a single
 * carriage editor plot with ~100 variant cells = 100 cheap state
 * comparisons + the few that actually changed get a {@code setBlockSilent}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VariantEditorPreviewTicker {

    /** Cycle rate — one tick of preview work per second. Shared with the mob-ghost snapshot so both frames agree. */
    static final int TICK_PERIOD = 20;

    /** Entry cycle slot length in 1Hz ticks (3 seconds at 1Hz). */
    private static final int ENTRY_SLOT_TICKS = 3;

    private VariantEditorPreviewTicker() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        long gameTime = level.getGameTime();
        if (gameTime % TICK_PERIOD != 0) return;

        long previewTick = gameTime / TICK_PERIOD;

        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        for (ServerPlayer player : level.players()) {
            if (!player.hasPermissions(2)) continue;
            BlockVariantPlot plot = BlockVariantPlot.resolveAt(player, dims);
            if (plot == null) continue;
            updatePlot(level, plot, previewTick);
        }
    }

    /**
     * Walk every cell in {@code plot} and update its world block to reflect
     * the current preview frame. Cells that wouldn't animate are skipped on
     * the second-and-later visits — first visit sets the initial state for
     * LOCK entries, subsequent ticks no-op.
     */
    private static void updatePlot(ServerLevel level, BlockVariantPlot plot, long previewTick) {
        // Under the stamp guard so an observer facing a cycling cell stays quiet: the display
        // rewrite is DT's own scaffolding, not a gameplay event (ObserverBlockStampMixin).
        CarriageStampGuard.run(() -> updatePlotGuarded(level, plot, previewTick));
    }

    private static void updatePlotGuarded(ServerLevel level, BlockVariantPlot plot, long previewTick) {
        java.util.Map<BlockPos, java.util.List<VariantState>> snapshot = collectCells(plot);
        for (java.util.Map.Entry<BlockPos, java.util.List<VariantState>> e : snapshot.entrySet()) {
            BlockPos localPos = e.getKey();
            List<VariantState> states = e.getValue();
            if (states == null || states.isEmpty()) continue;

            int entryIdx = pickEntryIndex(plot.key(), localPos, states.size(), previewTick);
            VariantState picked = states.get(entryIdx);
            BlockPos worldPos = plot.origin().offset(localPos);
            // A mob entry's slot shows the mob standing in the ghost-cube placeholder: the client
            // draws the mob ghost there (EditorMobGhostRenderer, fed by the same previewTick frame
            // from VariantOverlayRenderer.pushMobGhostsSnapshot) and the translucent placeholder
            // underneath gives the author a face to build against — plain air would not. Under
            // Live the ghosts are off, so the cell keeps whatever the neighbouring slots show.
            if (picked.isMob()) {
                if (FrozenMobs.isBlocksMode(level)) showPlaceholder(level, worldPos);
                continue;
            }
            // A two-space cell (door / bed / tall plant) or a Respawn Obelisk cell (three tall) previews every space, rolled the way
            // spawn rolls them (MultiBlockVariants), with the preview tick as the seed so the
            // span choices cycle too.
            if (MultiBlockFootprint.cellFootprint(states) != null || MultiBlockVariants.cellHasObelisk(states)) {
                previewMultiSpace(level, plot, localPos, states, picked, previewTick);
                continue;
            }
            // The empty-placeholder slot shows the placeholder block itself — the ghost cube IS
            // the "this is a variant cell, and it can be nothing" marker, so a cell with a block
            // and an empty entry alternates block <-> ghost the way two blocks do. Legacy
            // templates stamp a command block there (the sentinel's old form) — swapping it for
            // the ghost cube here is what migrates those cells, and the author's next save bakes
            // the swap into the template.
            if (CarriageVariantBlocks.isEmptyPlaceholder(picked.state())) {
                showPlaceholder(level, worldPos);
                continue;
            }

            BlockState toShow = computePreviewState(picked, previewTick);
            // Fence / wall / pane connect mode: show the arms spawn will give it (ConnectPass),
            // resolved up front so the equality check below stays quiet once set. Auto is written
            // with the cascade so adjacent fences join back, as they do at spawn; Lock's arms are the
            // stored state's own, which the no-cascade path below holds exactly.
            boolean connects = plot.supportsConnectMode() && VariantConnect.canConnect(toShow);
            if (connects) {
                toShow = VariantConnect.resolve(toShow, picked.connect(), level, worldPos);
            }
            boolean joins = connects && picked.connect() == VariantConnect.Mode.AUTO;
            BlockState existing = level.getBlockState(worldPos);
            if (!existing.equals(toShow)) {
                if (joins) {
                    SilentBlockOps.setBlockSilent(level, worldPos, toShow);
                } else if (VariantLiquids.writesSectionLocal(toShow)) {
                    // (Fire too: a ticking previewed fire would spread over the build and burn it.)
                    // Liquids go in section-local, which is the whole reason a previewed source
                    // sits still: a section write never reaches LevelChunk.setBlockState, so
                    // LiquidBlock.onPlace never runs and no fluid tick is ever scheduled. That
                    // matters because an editor plot's world blocks ARE the template until the
                    // author saves — spread water would be baked in as authored water. Liquids
                    // have no block entity, which is this path's one precondition, and the plot
                    // the author is standing in is loaded FULL (see SilentBlockOps).
                    SilentBlockOps.setBlockSectionLocal(level, worldPos, toShow);
                } else {
                    SilentBlockOps.setBlockSilentNoCascade(level, worldPos, toShow, picked.blockEntityNbt());
                }
            }
        }
    }

    private static void previewMultiSpace(ServerLevel level, BlockVariantPlot plot, BlockPos localPos,
                                          List<VariantState> states, VariantState picked, long previewTick) {
        for (MultiBlockVariants.Write w : MultiBlockVariants.expand(states, plot.spanAt(localPos), picked, localPos,
                previewTick, 0, v -> computePreviewState(v, previewTick))) {
            BlockPos worldPos = plot.origin().offset(w.localPos());
            if (w.isAir()) {
                // The cell itself keeps the ghost cube as its "can be nothing" marker; the
                // partner space is just cleared.
                if (w.localPos().equals(localPos)) {
                    showPlaceholder(level, worldPos);
                } else if (!level.getBlockState(worldPos).isAir()) {
                    SilentBlockOps.setBlockSilentNoCascade(level, worldPos, Blocks.AIR.defaultBlockState(), null);
                }
                continue;
            }
            if (!level.getBlockState(worldPos).equals(w.state())) {
                SilentBlockOps.setBlockSilentNoCascade(level, worldPos, w.state(), w.entry().blockEntityNbt());
            }
        }
    }

    /**
     * Stand the ghost-cube placeholder at {@code worldPos} unless it is already there — the same
     * silent no-cascade write the block slots use, so an observer facing the cell stays quiet.
     */
    private static void showPlaceholder(ServerLevel level, BlockPos worldPos) {
        BlockState placeholder = CarriageVariantBlocks.emptyPlaceholder();
        if (level.getBlockState(worldPos).equals(placeholder)) return;
        SilentBlockOps.setBlockSilentNoCascade(level, worldPos, placeholder, null);
    }

    /**
     * Snapshot the plot's cells to a local map — defensive copy so the
     * sidecar can mutate freely while we iterate (the menu controller
     * runs on the same thread but this matches the existing ticker
     * patterns elsewhere in the codebase).
     */
    private static java.util.Map<BlockPos, java.util.List<VariantState>> collectCells(BlockVariantPlot plot) {
        java.util.Map<BlockPos, java.util.List<VariantState>> out = new java.util.LinkedHashMap<>();
        net.minecraft.core.Vec3i fp = plot.footprint();
        // Iterate the footprint; statesAt returns null for non-cells. This
        // is O(footprint) per tick — for a typical carriage plot ~500 cells
        // checked at 1 Hz, ~25 reads on average that need processing.
        for (int x = 0; x < fp.getX(); x++) {
            for (int y = 0; y < fp.getY(); y++) {
                for (int z = 0; z < fp.getZ(); z++) {
                    BlockPos local = new BlockPos(x, y, z);
                    java.util.List<VariantState> states = plot.statesAt(local);
                    if (states != null && !states.isEmpty()) out.put(local, states);
                }
            }
        }
        return out;
    }

    /**
     * Pinned entry overrides cycle. Otherwise rotate through entries one
     * per {@link #ENTRY_SLOT_TICKS}-tick slot.
     */
    static int pickEntryIndex(String plotKey, BlockPos localPos, int entryCount, long previewTick) {
        Integer pinned = VariantEditorPreviewState.pinnedEntry(plotKey, localPos);
        if (pinned != null && pinned >= 0 && pinned < entryCount) return pinned;
        if (entryCount <= 1) return 0;
        return (int) ((previewTick / ENTRY_SLOT_TICKS) % entryCount);
    }

    /**
     * Pure function: given a picked variant entry and the current preview
     * tick, return the BlockState to display in the world.
     * <ul>
     *   <li>LOCK with a direction → that direction; HALF/SLAB_TYPE preserved.</li>
     *   <li>RANDOM → cycle 1Hz over directions valid for the block's
     *       rotation property, and cycle HALF/SLAB_TYPE so each direction
     *       shows in both upright and upside-down form over one full
     *       period (mirrors {@link RotationApplier#apply} in RANDOM mode).</li>
     *   <li>OPTIONS → cycle 1Hz over the intersection of the author's
     *       selected dirs and the property-valid set; HALF/SLAB_TYPE preserved.</li>
     *   <li>No rotation property OR mode RANDOM with no valid dirs →
     *       return the base state unchanged (slabs still flip via the
     *       HALF/SLAB_TYPE pass when in RANDOM mode).</li>
     * </ul>
     */
    static BlockState computePreviewState(VariantState picked, long previewTick) {
        BlockState shown = applyActivePreview(computeOrientationPreview(picked, previewTick),
            picked.active(), previewTick);
        // Random candle counts, pot plants, anchor charges and bed colours re-roll each preview
        // tick, so the author sees the spread. Both bed halves share the tick, so they agree.
        shown = picked.candles().apply(shown, previewTick, 0L, 0);
        shown = picked.pot().apply(shown, previewTick, 0L, 0);
        shown = picked.charges().apply(shown, previewTick, 0L, 0);
        return picked.bedColours().apply(shown, previewTick, 0L, 0);
    }

    /** Facing + half portion of {@link #computePreviewState}; the redstone toggle layers on top. */
    private static BlockState computeOrientationPreview(VariantState picked, long previewTick) {
        VariantRotation rot = picked.rotation();
        BlockState base = picked.state();
        BlockState afterFacing = pickFacingPreview(rot, base, previewTick);
        VariantHalf half = picked.half();
        // Explicit TOP/BOTTOM always wins — author has authored a fixed
        // orientation, show it directly.
        if (half.mode() == VariantHalf.Mode.TOP) return applyHalfPreview(afterFacing, true);
        if (half.mode() == VariantHalf.Mode.BOTTOM) return applyHalfPreview(afterFacing, false);
        // halfMode == RANDOM (default). For backwards-compat with v7
        // semantics, gate the flip cycle on the rotation mode: only cycle
        // when facing is also RANDOM. LOCK / OPTIONS preserve captured HALF
        // — matches the spawn-time legacy applier and the historical
        // editor preview.
        if (rot.mode() == VariantRotation.Mode.RANDOM) {
            return cycleFlipPreview(afterFacing, base, previewTick);
        }
        return afterFacing;
    }

    /**
     * Redstone-toggle pass for the editor preview: ACTIVE / INACTIVE force
     * the block's toggle property (the stored state already carries it, but
     * the facing/half passes above may have rebuilt the state); RANDOM
     * alternates every preview tick so the author sees both forms. No-op for
     * blocks without a toggle.
     */
    static BlockState applyActivePreview(BlockState state, VariantActive active, long previewTick) {
        if (active == null || !RedstoneToggle.canToggle(state)) return state;
        boolean on = switch (active.mode()) {
            case ACTIVE -> true;
            case RANDOM -> (previewTick & 1L) != 0L;
            case INACTIVE -> false;
        };
        return RedstoneToggle.set(state, on);
    }

    /**
     * Force a specific half ({@code top} = TOP, otherwise BOTTOM) on the
     * preview state. No-op for blocks without HALF/SLAB_TYPE.
     */
    private static BlockState applyHalfPreview(BlockState afterFacing, boolean top) {
        BlockState out = afterFacing;
        if (afterFacing.hasProperty(BlockStateProperties.HALF)) {
            out = out.setValue(BlockStateProperties.HALF, top ? Half.TOP : Half.BOTTOM);
        }
        if (afterFacing.hasProperty(BlockStateProperties.SLAB_TYPE)) {
            out = out.setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        }
        return out;
    }

    /**
     * Direction-pick portion of {@link #computePreviewState} — extracted so
     * the RANDOM branch can layer the flip cycle on top without re-flowing
     * the early-return paths.
     */
    private static BlockState pickFacingPreview(VariantRotation rot, BlockState base, long previewTick) {
        int validMask = RotationApplier.validDirMask(base);
        if (validMask == VariantRotation.ALL_DIRS_MASK) {
            // No rotation property → no facing to cycle. The HALF/SLAB_TYPE
            // pass (when in RANDOM mode) still flips slabs.
            if (!RotationApplier.canRotate(base)) return base;
        }

        if (rot.mode() == VariantRotation.Mode.LOCK && rot.dirMask() != 0) {
            int bit = Integer.lowestOneBit(rot.dirMask());
            if ((validMask & bit) == 0) return base;
            return RotationApplier.applySlot(base, Integer.numberOfTrailingZeros(bit));
        }

        // RANDOM spawns a button or lever on the surface it was placed on, so show that.
        if (rot.isDefault() && AttachFacing.isAttach(base)) return base;

        int requestMask = rot.mode() == VariantRotation.Mode.OPTIONS
            ? rot.dirMask()
            : VariantRotation.ALL_SLOTS_MASK;
        int finalMask = validMask & requestMask;
        if (finalMask == 0) return base;
        int slotCount = RotationApplier.slotCount(base);
        List<Integer> options = new ArrayList<>(slotCount);
        for (int slot = 0; slot < slotCount; slot++) {
            if ((finalMask & (1 << slot)) != 0) options.add(slot);
        }
        if (options.isEmpty()) return base;
        int dirIdx = (int) (previewTick % options.size());
        return RotationApplier.applySlot(base, options.get(dirIdx));
    }

    /**
     * Cycle HALF / SLAB_TYPE between TOP and BOTTOM for the editor preview.
     * Period = one full facing sweep (so each direction appears in both
     * upright and flipped form over one cycle). For blocks with no facing
     * (slabs), period = 2 ticks → 2 seconds at 1 Hz.
     *
     * <p>SLAB_TYPE only ever picks TOP or BOTTOM — never DOUBLE. Matches
     * {@link RotationApplier#apply}'s flip pass at spawn time.</p>
     */
    static BlockState cycleFlipPreview(BlockState afterFacing, BlockState base, long previewTick) {
        boolean hasHalf = afterFacing.hasProperty(BlockStateProperties.HALF);
        boolean hasSlab = afterFacing.hasProperty(BlockStateProperties.SLAB_TYPE);
        if (!hasHalf && !hasSlab) return afterFacing;

        int numDirs = RotationApplier.canRotate(base)
            ? Integer.bitCount(RotationApplier.validDirMask(base))
            : 1;
        boolean top = ((previewTick / numDirs) & 1L) != 0L;

        BlockState out = afterFacing;
        if (hasHalf) {
            out = out.setValue(BlockStateProperties.HALF, top ? Half.TOP : Half.BOTTOM);
        }
        if (hasSlab) {
            out = out.setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        }
        return out;
    }
}
