package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.memorial.MemorialRooms;
import games.brennan.dungeontrain.provenance.ProvenanceScope;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.GrowthPass;
import games.brennan.dungeontrain.editor.ConnectPass;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.MultiBlockVariants;
import games.brennan.dungeontrain.editor.CarriagePartTemplateStore;
import games.brennan.dungeontrain.editor.CarriageTemplateStore;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.CarriageVariantPartsStore;
import games.brennan.dungeontrain.editor.VariantConditions;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalCarriageRole;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.PortalCorridorKind;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.portal.PortalCorridorSize;
import games.brennan.dungeontrain.portal.PortalRegistry;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.template.StageResolver;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.template.TemplateKind;
import games.brennan.dungeontrain.template.TemplateType;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongPredicate;

/**
 * Carriage blueprint — a hollow box whose dimensions are captured per-world
 * in {@link CarriageDims} (default 9×7×7, X×Z×Y). Variants are selected
 * per-carriage via {@link CarriageVariant} and
 * {@link #variantForIndex(int, CarriageGenerationConfig)}; the generation
 * mode decides whether indices cycle deterministically through the full
 * registered set, roll seeded dice, or emit fixed-spacing flatbed separators.
 *
 * <p>{@link #placeAt(ServerLevel, BlockPos, CarriageVariant, CarriageDims)}
 * first tries an NBT-backed template from {@link CarriageTemplateStore}; if
 * none is saved (or the file's footprint doesn't match the world's current
 * dims), built-ins fall back to the hardcoded generator in
 * {@link #legacyPlaceAt}, while custom variants place nothing (their blocks
 * only exist on disk, never in fallback).
 */
public final class CarriagePlacer {

    private static final Logger LOGGER = LogUtils.getLogger();

    public enum CarriageType implements TemplateType {
        STANDARD,
        WINDOWED,
        FLATBED;

        @Override
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.CARRIAGE;
        }
    }

    /**
     * Which end of a sub-level a half-flatbed pad sits on. Both sides
     * stamp the SAME {@code halfPadLen × height × width} half-template
     * derived from {@link CarriageType#FLATBED}'s NBT — {@link #BACK}
     * places it as-is; {@link #FRONT} places it with
     * {@link Mirror#FRONT_BACK} (X-axis mirror) so the two pads visually
     * mirror each other across the sub-level interior, and the seam
     * between two adjacent sub-levels reads as one continuous bed.
     *
     * <p>See {@link TrainAssembler#spawnGroup} for the world layout:
     * {@code [BACK pad | groupSize × enclosed | FRONT pad]} where each
     * pad occupies {@code halfPadLen} blocks (= {@code (length+1)/2}).</p>
     */
    public enum HalfPadSide { BACK, FRONT }

    /** Cached immutable handle to the flatbed built-in — used as the Random-Grouped separator. */
    private static final CarriageVariant FLATBED_VARIANT = CarriageVariant.of(CarriageType.FLATBED);

    /** The flatbed built-in — what Test the Carriage stands the author on before the copies. */
    public static CarriageVariant flatbedVariant() {
        return FLATBED_VARIANT;
    }

    /**
     * In-memory cache of half-sized flatbed templates derived once per
     * {@link CarriageDims} from the full {@link CarriageType#FLATBED}'s
     * stored NBT. Keyed on {@code CarriageDims} (record-based equality).
     * Cleared on {@link net.neoforged.neoforge.event.server.ServerStoppedEvent}
     * via {@link #clearHalfFlatbedCache()} so a hot-reload between worlds
     * with different dims doesn't reuse a stale half-template.
     *
     * <p>{@code Optional.empty()} entries are negative-cache markers —
     * they record "tried to extract for these dims and the FLATBED has
     * no NBT," so subsequent spawns short-circuit straight to the
     * hardcoded floor fallback without re-attempting the extraction.</p>
     */
    private static final Map<HalfFlatbedKey, Optional<StructureTemplate>> HALF_FLATBED_CACHE
        = new ConcurrentHashMap<>();

    /** A half-flatbed template is cut per flatbed (the built-in or a variant) and per dims. */
    private record HalfFlatbedKey(String flatbedId, CarriageDims dims) {}

    /**
     * Lazy-init holder for the {@link BlockState} templates. Keeping
     * {@code Blocks.*} access off {@link CarriagePlacer}'s own static init
     * means plain JUnit tests can call
     * {@link #variantForIndex(int, CarriageGenerationConfig)} without
     * requiring a Forge/Minecraft {@code Bootstrap}. The holder is only
     * loaded on first reference from {@link #stateAt} (i.e. from a live
     * server-thread {@code placeAt} call), so there is no behavioural change.
     */
    private static final class BlockStates {
        static final BlockState FLOOR = Blocks.STONE_BRICKS.defaultBlockState();
        static final BlockState WALL = Blocks.STONE_BRICKS.defaultBlockState();
        static final BlockState GLASS_CEILING = Blocks.GLASS.defaultBlockState();
        static final BlockState WINDOW = Blocks.GLASS.defaultBlockState();
    }

    private CarriagePlacer() {}

    /**
     * Place a single carriage of the given variant + dims at origin (= minimum
     * corner). Returns the set of block positions filled — pass directly to
     * {@code ShipAssembler.assembleToShip()}.
     *
     * <p><b>Composition model</b> (overlay, not replace): the carriage's own
     * monolithic NBT is always stamped first as the base (or, for built-ins
     * with no NBT, the legacy hardcoded generator runs). If the variant has a
     * {@code <id>.parts.json} sidecar with non-{@link CarriagePartKind#NONE}
     * slots, each declared part template is stamped <em>on top</em> of that
     * base — replacing only the blocks inside its footprint. A part whose
     * slot is {@code "none"} or whose template is missing from disk becomes a
     * no-op overlay, leaving the monolithic content in place for that region.
     * This lets authors customise individual kinds (e.g. swap just the floor)
     * without having to re-author every kind from scratch.</p>
     *
     * <p>This 4-arg overload is used by the editor's in-plot preview and the
     * duplicate flow — no per-position variant-block randomisation, and the
     * parts pick is seeded deterministically with {@code (0, 0)} so the
     * preview is stable across re-entries.</p>
     */
    public static Set<BlockPos> placeAt(ServerLevel level, BlockPos origin, CarriageVariant variant, CarriageDims dims) {
        // Guarded like the spawn path: this stamps with relight=true (flag 3), so the cascade runs
        // over a carriage interior whose light engine has not caught up, and it runs at ordinary
        // coordinates near the origin where the mixin's shipyard test cannot see it. Without this a
        // saved wheat template came back empty the next time its author opened it in the editor.
        // No StagePlacementScope here on purpose: editor plots are captured back into templates on
        // save, so stage placeholders must stay placeholders in every editor stamp.
        return CarriageStampGuard.call(() -> placeAtPreviewGuarded(level, origin, variant, dims));
    }

    /**
     * The editor screen's stage preview: the same "keep shell, swap parts" composition the plot
     * preview makes for the focused Stage, but for an explicit {@code stageId} and rolled from an
     * explicit {@code seed} — so the Stages tab can show any stage without selecting it, and
     * re-roll the part and shell block variants on demand. Stamped silently (no relight): the
     * scratch footprint is captured and erased within the tick, so no light ever needs to be right.
     *
     * <p>Unlike the plot preview ({@link #placeAt(ServerLevel, BlockPos, CarriageVariant, CarriageDims)}),
     * this stamp runs inside a {@link StagePlacementScope} for {@code stageId}, so stage placeholder
     * blocks resolve to that stage's real palette — the whole point of the picture. That is safe
     * here and nowhere else in the editor: the scratch footprint is captured and erased within the
     * tick and never saved back into a template.</p>
     */
    public static Set<BlockPos> placeStagePreview(ServerLevel level, BlockPos origin, CarriageVariant variant,
                                                  CarriageDims dims, long seed, String stageId) {
        return CarriageStampGuard.call(() -> StagePlacementScope.with(stageId, () -> {
            String base = stampBase(level, origin, variant, dims, seed, 0, false, false,
                GateContext.WORLDX_FROM_PIDX, /*relight*/ false);
            String overlay = stampPartsOverlay(level, origin, variant, dims, seed, 0, false, false,
                GateContext.WORLDX_FROM_PIDX, stageId, /*relight*/ false);
            applyVariantBlocks(level, origin, variant, dims, seed, 0);
            return finishPlace(level, origin, variant, dims, base, overlay);
        }));
    }

    private static Set<BlockPos> placeAtPreviewGuarded(ServerLevel level, BlockPos origin, CarriageVariant variant, CarriageDims dims) {
        // Editor preview: no group context, so end-mode tags fall back to BOTH-behaviour and the
        // dimension gate uses the pIdx-formula fallback (no real placed world-X here).
        // relight=true: editor previews are permanent overworld blocks that are NEVER lifted into a
        // Sable sub-level, so nothing relights them afterward — stamp through the light engine (flag 3)
        // exactly as before #645. The spawn path keeps the section-local fast path (Sable relights it).
        String base = stampBase(level, origin, variant, dims, 0L, 0, false, false, GateContext.WORLDX_FROM_PIDX, /*relight*/ true);
        // Preview each carriage for the focused Stage: keep the base shell, stamp only stage-linked
        // parts (or gate-overlapping ones), air out the rest. Defaults to the first stage when none is
        // explicitly selected; null (no stages exist at all) = today's unfiltered preview.
        String stageFilter = games.brennan.dungeontrain.editor.EditorStageSelection.effective();
        String overlay = stampPartsOverlay(level, origin, variant, dims, 0L, 0, false, false,
            GateContext.WORLDX_FROM_PIDX, stageFilter, /*relight*/ true);
        return finishPlace(level, origin, variant, dims, base, overlay);
    }

    /**
     * 6-arg spawn variant — same monolithic-base + parts-overlay composition
     * as the 4-arg overload, but also resolves any
     * {@link CarriageVariantBlocks} sidecar entries after the stamp pass by
     * picking a random candidate state per flagged position, deterministically
     * seeded on {@code (world seed, carriage index, local pos)}. Same seed +
     * same index = same carriage on reload; different indices along the same
     * track visibly vary.
     *
     * <p>Variant blocks apply on top of NBT-backed content (monolithic stored
     * template and / or parts overlay). If a built-in falls back to
     * {@link #legacyPlaceAt} because it has no stored NBT, the sidecar is
     * skipped — the legacy geometry doesn't define a stable local position
     * basis for the sidecar entries.</p>
     */
    public static Set<BlockPos> placeAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex
    ) {
        return placeAt(level, origin, variant, dims, config, carriageIndex, true, false, false);
    }

    /**
     * Overload that lets the caller skip the contents pass. Used by the
     * initial-spawn path in {@code TrainAssembler.spawnTrain} which places
     * carriages in WORLD space and then calls {@code ShipAssembler.assembleToShip}
     * to move the blocks into the ship's shipyard space. Entities from
     * {@code applyContents} would be spawned in world space and stay there
     * (VS's shipyard-entity mixin only handles entities already in shipyard
     * chunks), so TrainAssembler defers the contents pass until after assembly
     * and runs it at the shipyard coordinates of each carriage.
     *
     * <p>The rolling-window spawns in {@code TrainWindowManager} place
     * directly at shipyard coordinates and so keep {@code applyContents=true}.
     */
    public static Set<BlockPos> placeAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex,
        boolean applyContents
    ) {
        return placeAt(level, origin, variant, dims, config, carriageIndex, applyContents, false, false);
    }

    /**
     * 9-arg spawn variant — same as {@link #placeAt(ServerLevel, BlockPos,
     * CarriageVariant, CarriageDims, CarriageGenerationConfig, int, boolean)}
     * but also takes the flatbed-neighbour flags used by the door part
     * picker. {@code flatbedAtBack}/{@code flatbedAtFront} say whether
     * this carriage's BACK/FRONT door faces a flatbed (or half-flatbed
     * pad). Authors can tag a door variant {@code end} or {@code mid} to
     * restrict it to one or the other; see {@link CarriagePartAssignment.EndMode}.
     *
     * <p>Used by {@link TrainAssembler#spawnGroup} where the slot's
     * position within the group determines flatbed adjacency. Other call
     * sites that don't know the group context pass {@code (false, false)}
     * via the 7-arg overload, which is the LOOPING / RANDOM fallback —
     * end/mid tags become no-ops and the picker sees the full pool.</p>
     */
    public static Set<BlockPos> placeAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex,
        boolean applyContents, boolean flatbedAtBack, boolean flatbedAtFront
    ) {
        return placeAt(level, origin, variant, dims, config, carriageIndex,
            applyContents, flatbedAtBack, flatbedAtFront, GateContext.WORLDX_FROM_PIDX);
    }

    /**
     * 10-arg spawn variant — same as the 9-arg overload but also takes the carriage group's
     * <b>actual placed world-X</b> ({@code groupAnchorWorldX}) so the shell / contents / parts
     * dimension gate resolves from where the carriage is physically stamped (the track's frame),
     * not the static {@code pIdx → X} formula. See {@link GateContext#forCarriageAtWorldX}. Pass
     * {@link GateContext#WORLDX_FROM_PIDX} for the formula fallback (editor / templates / tests).
     */
    public static Set<BlockPos> placeAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex,
        boolean applyContents, boolean flatbedAtBack, boolean flatbedAtFront, int groupAnchorWorldX
    ) {
        // Held for the whole stamp: this runs in the SOURCE world at ordinary track coordinates,
        // the one window the mixin's shipyard test cannot see. The shell is written section-local
        // (so the carriage's own lanterns aren't in the light engine yet) and the very next pass
        // cascades over it, which is what was popping saved crops out of farm carriages. See
        // CarriageStampGuard. Nesting-safe: TrainAssembler holds the same guard across the wider
        // place/assemble/contents sequence.
        // The stage this carriage lands in is what its stage placeholder blocks resolve to — held
        // in scope for the whole stamp (shell, parts, portal corridor, sidecars, contents).
        String stageId = stageIdFor(level, carriageIndex, dims, groupAnchorWorldX);
        return CarriageStampGuard.call(() -> StagePlacementScope.with(stageId, () -> ProvenanceScope.with(carriageIndex,
            () -> placeAtGuarded(level, origin, variant, dims, config, carriageIndex,
                applyContents, flatbedAtBack, flatbedAtFront, groupAnchorWorldX))));
    }

    /**
     * The stage carriage {@code carriageIndex} resolves to — {@link StageResolver} over the same
     * gate context the parts pick uses — or {@code null} when no stage claims that level/phase
     * (placeholders then resolve through the default palette).
     */
    static String stageIdFor(ServerLevel level, int carriageIndex, CarriageDims dims, int groupAnchorWorldX) {
        return StageResolver.stageIdFor(
            partGateContext(level, carriageIndex, dims, groupAnchorWorldX));
    }

    private static Set<BlockPos> placeAtGuarded(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex,
        boolean applyContents, boolean flatbedAtBack, boolean flatbedAtFront, int groupAnchorWorldX
    ) {
        // The portal verdict, asked ONCE here and then written down.
        //
        // Everything that runs after placement — above all PortalCarriageEvents, which builds a
        // corridor's swap plane every tick — reads the record rather than asking the lottery again.
        // It has to: PortalCarriageSelection.rateFor folds in the level's live game modes, so the
        // same index answers differently the moment somebody switches to creative, joins or quits,
        // while the blocks stamped here do not change with it. Re-deriving at tick time is how an
        // ordinary carriage grew a portal frame it had no corridor for and teleported whoever
        // walked down it into a pocket room. See PortalRegistry#stampedPortalParts.
        boolean portalCorridor = PortalCarriageSelection.isPortalCarriage(level, carriageIndex);
        boolean portalMiddle = !portalCorridor
            && PortalCarriageSelection.isPortalMiddle(level, carriageIndex);
        // Recorded for every carriage, not only the portal ones: an index the rolling window brings
        // back round as an ordinary carriage has to stop answering yes, or the swap plane outlives
        // the corridor it was built for.
        // With the stage in scope — the one this carriage's stage placeholders resolve through —
        // so every copy of a portal corridor (twin, room tile, extra exit) can resolve through the
        // same stage later, when the world-X this stage was picked from is long gone. See
        // PortalRegistry#stampedStages.
        PortalRegistry.get(level).noteStamped(carriageIndex, portalCorridor || portalMiddle,
            StagePlacementScope.current());

        // Portal carriages replace the whole carriage with a hallway-portal corridor
        // (games.brennan.dungeontrain.portal). Returning here deliberately skips the parts overlay,
        // the variant-block sidecar and the contents pass: the corridor's geometry IS the carriage,
        // and loot or furniture stamped into it would both block the walkway and break the
        // block-for-block match with its twin that the illusion depends on.
        if (portalCorridor) {
            // A corridor is longer than the slot it was placed for and grows inward, into the cart
            // between the pair — so an ENTRY runs forward out of its slot and an EXIT starts before
            // its own (PortalCorridorSize). Both the stamp and the footprint sweep have to use that
            // box, not the slot's: the EXIT's overrun is written AFTER the cart's own footprint was
            // collected, so a slot-sized sweep here would leave those blocks behind in the world
            // instead of lifting them into the group's Sable sub-level.
            int groupSize = DungeonTrainConfig.getGroupSize();
            PortalCarriageRole role = PortalCarriageRole.roleFor(carriageIndex, groupSize);

            // The pair's key, derived the same way PortalCarriageEvents derives it for the twin —
            // a pure function of the carriage index, so the corridor placed here and the twin
            // placed underground later roll the same contents sub-variant without either knowing
            // about the other. Entry and exit share the key, and so share a corridor.
            int pairKey = PortalCarriageRole.entryIndexOf(carriageIndex, groupSize);
            // The shell about to be written is whole, so whatever broke the last one is gone with
            // it — see repairSeveredPair.
            repairSeveredPair(level, pairKey);
            // And the pair's corridor shape, drawn from the same key for the same reason: the
            // carriage stamped here and the twin stamped later must agree on the box without either
            // consulting the other. PortalCarriageBuilder.planStructure draws it identically.
            PortalCorridorKind kind = PortalCarriageSelection.corridorKindFor(level, pairKey);
            BlockPos corridorOrigin =
                origin.offset(PortalCorridorSize.originOffsetX(role, dims, kind), 0, 0);
            CarriageDims corridorDims = PortalCorridorSize.corridorDims(dims, kind);

            // role as well as pairKey: together they give the corridor's own carriage index, which is
            // what its shell variants and contents roll against. The twin underground is stamped with
            // the same pair and the same role, so the two land on identical blocks — see
            // PortalCarriageRole.corridorIndexOf.
            PortalCarriageBuilder.stampCarriage(
                level, corridorOrigin, dims, kind, /*relight*/ false, pairKey, role);
            // The pair's furnishing draw, for the debug panel. forPair is memoised per pair, so this
            // returns exactly what the corridor was just stamped with rather than rolling again.
            PlacedCarriageFacts.recordPortalContents(carriageIndex,
                games.brennan.dungeontrain.portal.PortalCorridorContents.forPair(level, kind, pairKey));
            // Report the portal variant, not the one the roll happened to land on: what stands here
            // is a portal corridor, and a log line reading "variant=fancywood sources=portal" sends
            // anyone reading it after the fact looking for a bug that isn't there.
            CarriageVariant portal = PortalCarriageBuilder.portalVariant(kind);
            return finishPlace(level, corridorOrigin, portal, corridorDims, portal.id(), null);
        }

        // The cart between a portal's two corridors, from its own template. Sealed space by
        // construction — the corridors either side swap a player out before they can reach it — so it
        // skips the same passes the corridors do. Furnishing a room nobody can enter with loot, and
        // trapping mobs in it, is the waste that pinning a portal to one group exists to remove.
        if (portalMiddle) {
            int pairKey =
                PortalCarriageRole.entryIndexOf(carriageIndex, DungeonTrainConfig.getGroupSize());
            // Before stampMiddle, which reads the severed state to decide whether to leave the
            // doorway column open: repairing first is what re-seals the plate on the same pass that
            // restores the corridors, so a healed pair stops being a walk-through.
            repairSeveredPair(level, pairKey);
            PortalCarriageBuilder.stampMiddle(level, origin, dims,
                PortalCarriageSelection.corridorKindFor(level, pairKey),
                /*relight*/ false, carriageIndex);
            return finishPlace(level, origin, PortalCarriageBuilder.middleVariant(), dims, "portal_middle", null);
        }

        // relight=false: the spawn shell/parts are placed in the SOURCE world and lifted into a Sable
        // sub-level this same tick; Sable's moveBlocks re-places each block via LevelChunk.setBlockState
        // and relights it in the plot, so the world-side light engine work here would be discarded (#645).
        String base = stampBase(level, origin, variant, dims,
            config.seed(), carriageIndex, flatbedAtBack, flatbedAtFront, groupAnchorWorldX, /*relight*/ false);
        String overlay = stampPartsOverlay(level, origin, variant, dims,
            config.seed(), carriageIndex, flatbedAtBack, flatbedAtFront, groupAnchorWorldX, /*stageFilter*/ null, /*relight*/ false);

        // Variant-block overlays are position-based and assume a stable NBT-
        // backed basis. legacyPlaceAt's hardcoded geometry doesn't qualify,
        // so skip the sidecar in that case (same gate as before the refactor).
        boolean nbtBacked = "stored".equals(base) || overlay != null;
        if (nbtBacked) {
            applyVariantBlocks(level, origin, variant, dims, config, carriageIndex);
        } else {
            // Warn for EVERY base that drops a non-empty sidecar, not just "legacy". stampBase also
            // returns "portal", "portal_middle" and null, and all three used to fall through both
            // arms in silence — which is how a 264-cell portal sidecar sat unapplied without ever
            // saying so. If a sidecar was authored and nothing laid it, that is worth a line.
            VariantDoc sidecar = CarriageVariantBlocks.loadFor(variant, variantDims(variant, dims));
            if (!sidecar.isEmpty()) {
                LOGGER.warn("[DungeonTrain] Variant sidecar for '{}' ignored — {} basis has no "
                        + "per-position overlay ({} cells dropped).",
                    variant.id(), base == null ? "absent" : base, sidecar.entries().size());
            }
        }

        // Contents apply on any source (stored / legacy / parts overlay) —
        // the interior volume at (1..L-2, 1..H-2, 1..W-2) is identical across
        // shell variants, so CarriageContentsPlacer doesn't care which one
        // it lands inside. finishPlace's collectFootprint re-reads the region
        // afterwards so contents blocks are included in the returned set.
        if (applyContents && (base != null || overlay != null)) {
            applyContents(level, origin, variant, dims, config, carriageIndex,
                /*placeBlocks*/ true, /*spawnEntities*/ true, groupAnchorWorldX, /*withoutEnemies*/ false);
        }

        return finishPlace(level, origin, variant, dims, base, overlay);
    }

    /**
     * Stand one whole carriage up as ordinary world blocks for Test the Carriage — shell, parts,
     * variant blocks, then {@code contents} — rolled at {@code (seed, carriageIndex)} the way the
     * train rolls a carriage.
     *
     * <p><b>Relit, unlike the spawn path.</b> {@link #placeAtGuarded} writes section-local because
     * Sable lifts those blocks into a sub-level the same tick and relights them there. Nothing lifts
     * a test copy, so written that way its lanterns would stand dark and its item frames and
     * paintings would never hang: {@code relight=true} is what makes the stamp spawn template decor
     * where it lands, as an editor plot does.</p>
     *
     * <p>Portal corridors and the cart between them stand up too — the shells a dimensional carriage
     * is built from, tested as carriages in their own right.</p>
     *
     * <p><b>No records.</b> The portal lottery, {@link PortalRegistry#noteStamped} and
     * {@link PlacedCarriageFacts} all describe the real train at a carriage index; a test copy is at
     * no place on the track, and writing it into them would tell the train something false about the
     * carriage that really is at that index.</p>
     *
     * @param contents the interior to furnish it with, or {@code null} for none (a flatbed)
     */
    public static void placeForTest(ServerLevel level, BlockPos origin, CarriageVariant variant,
                                    CarriageContents contents, CarriageDims dims, long seed,
                                    long contentsSeed, int carriageIndex) {
        placeForTest(level, origin, variant, contents, dims, seed, contentsSeed, carriageIndex,
            /*flatbedAtBack*/ false, /*flatbedAtFront*/ false);
    }

    /**
     * {@link #placeForTest(ServerLevel, BlockPos, CarriageVariant, CarriageContents, CarriageDims,
     * long, long, int)} with the flatbed-neighbour flags the door part picker reads — so a copy
     * stood behind the test's flatbed picks its {@code end} doors the way the train would.
     */
    public static void placeForTest(ServerLevel level, BlockPos origin, CarriageVariant variant,
                                    CarriageContents contents, CarriageDims dims, long seed,
                                    long contentsSeed, int carriageIndex,
                                    boolean flatbedAtBack, boolean flatbedAtFront) {
        int anchor = GateContext.WORLDX_FROM_PIDX;
        // Placeholders resolve for the stage the editor is previewing, so the test copy matches the
        // preview (null only when no stages exist ⇒ the default palette) — unless the author has
        // picked a stage, level or band on the test settings rows.
        String stage = games.brennan.dungeontrain.template.TestGate.stageInScopeOr(
            games.brennan.dungeontrain.editor.EditorStageSelection.effective());
        CarriageStampGuard.run(() -> StagePlacementScope.run(stage, () -> {
            // A portal corridor is built the way the train builds one — its own geometry, doors and
            // rolled variants, keyed like a pair — with the requested contents laid in after, rather
            // than the pair's own roll, so the author sees the contents they asked for.
            for (PortalCorridorKind kind : PortalCorridorKind.values()) {
                if (!variant.equals(PortalCarriageBuilder.portalVariant(kind))) continue;
                PortalCarriageBuilder.stampCorridorFrom(level, origin, dims, kind, /*relight*/ true,
                    /*withContents*/ false, carriageIndex, PortalCarriageRole.ENTRY);
                if (contents != null) {
                    CarriageContentsPlacer.placeAt(level, origin, contents, dims, contentsSeed, carriageIndex);
                }
                return;
            }
            String base = stampBase(level, origin, variant, dims, seed, carriageIndex,
                flatbedAtBack, flatbedAtFront, anchor, /*relight*/ true);
            String overlay = stampPartsOverlay(level, origin, variant, dims, seed, carriageIndex,
                flatbedAtBack, flatbedAtFront, anchor, /*stageFilter*/ null, /*relight*/ true);
            if ("stored".equals(base) || overlay != null) {
                applyVariantBlocks(level, origin, variant, dims, seed, carriageIndex);
            }
            spawnShellAndPartsVariantMobs(level, origin, variant, dims, seed, carriageIndex, anchor);
            if (contents != null) {
                CarriageContentsPlacer.placeAt(level, origin, contents, dims, contentsSeed, carriageIndex,
                    ShellWinsMask.forShell(level, origin, variant, contents, dims));
            }
        }));
    }

    /**
     * Public wrapper around the private {@code applyContents} method — exposes
     * the contents pass so {@code TrainAssembler} can call it in a second pass
     * after {@code ShipAssembler.assembleToShip}. Passes the variant so
     * FLATBED skips automatically.
     *
     * <p>This is the legacy combined pass (blocks + entities together). The
     * train spawn path uses {@link #applyContentsBlocksAt} +
     * {@link #applyContentsEntitiesAt} instead so entity spawn can be
     * deferred until the placement tracker confirms the carriage has settled.</p>
     */
    public static void applyContentsAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex
    ) {
        if (PortalCarriageSelection.isPortalPart(level, carriageIndex)) return;
        applyContents(level, origin, variant, dims, config, carriageIndex,
            /*placeBlocks*/ true, /*spawnEntities*/ true, GateContext.WORLDX_FROM_PIDX, /*withoutEnemies*/ false);
    }

    /**
     * Split-pass variant — places ONLY the interior contents blocks at
     * {@code origin}. The matching entity pass is {@link #applyContentsEntitiesAt}
     * and should be invoked once the carriage's placement-collision tracker
     * marks {@code placedSuccessfully}.
     *
     * <p>FLATBED carriages skip both passes — they have no interior. Returns
     * the {@link CarriageContents} picked for this carriage so the caller can
     * stash it in a pending-spawn record (avoiding a second deterministic
     * lookup later, though the lookup IS deterministic and re-picking would
     * land on the same value).</p>
     *
     * <p>{@code withoutEnemies}: {@link EnemyContentsGate}'s answer for this group. Both passes must get
     * the same one, or they draw different rooms.</p>
     */
    public static CarriageContents applyContentsBlocksAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex, int groupAnchorWorldX,
        boolean withoutEnemies
    ) {
        if (variant instanceof CarriageVariant.Builtin b && b.type() == CarriageType.FLATBED) {
            // Skips the contents roll, so record the shell here or the debug panel has nothing to
            // report for a carriage that plainly exists.
            if (carriageIndex != CarriageContentsPlacer.EDITOR_SENTINEL_PIDX) {
                PlacedCarriageFacts.recordShellOnly(carriageIndex, variant);
            }
            return null;
        }
        // No part of a portal gets contents, for the same reason FLATBED gets none: there is no
        // interior to furnish. Loot in a corridor's walkway would also break the block-for-block
        // match with its twin that the crossing depends on, and loot in the cart between the two
        // corridors would sit in a room with no way into it.
        if (PortalCarriageSelection.isPortalPart(level, carriageIndex)) return null;
        // Contents stamp after Sable assembly, outside placeAt's scope — re-enter it for the same stage.
        String stageId = stageIdFor(level, carriageIndex, dims, groupAnchorWorldX);
        return StagePlacementScope.with(stageId, () -> ProvenanceScope.with(carriageIndex, () -> applyContents(level,
            origin, variant, dims, config, carriageIndex, /*placeBlocks*/ true, /*spawnEntities*/ false, groupAnchorWorldX,
            withoutEnemies)));
    }

    /**
     * Split-pass variant — discards stale interior entities then spawns the
     * entities for the {@code (variant, contents)} pick at {@code origin}. The
     * blocks must already exist via {@link #applyContentsBlocksAt}.
     *
     * <p>FLATBED carriages are skipped — they have no interior. The discard
     * pass cleans up any leftover armor stands / paintings / mobs from a
     * previous carriage at this shipyard position (rolling-window cycle).</p>
     */
    public static void applyContentsEntitiesAt(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex, int groupAnchorWorldX,
        boolean withoutEnemies
    ) {
        // Gear rolled onto stands and into frames here is marked with this carriage (ItemProvenance).
        ProvenanceScope.run(carriageIndex,
            () -> applyContentsEntitiesInScope(level, origin, variant, dims, config, carriageIndex, groupAnchorWorldX,
                withoutEnemies));
    }

    private static void applyContentsEntitiesInScope(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex, int groupAnchorWorldX,
        boolean withoutEnemies
    ) {
        // Shell + parts mob-variant entity-pass — runs for every variant
        // including FLATBED. The block pass already AIRed mob-entry cells
        // via the existing empty-placeholder branch (mob entries' state is
        // forced to the empty-placeholder sentinel by the canonical
        // VariantState constructor). Subject to the same 48-block player-
        // distance gate that wraps this entity pass.
        // Decoration runs on EVERY exit of this pass, including the portal early-return below. That
        // return is a rule about MOBS, and decor inverts it: a corridor's twin stands in the world and
        // so hangs its template's pictures at stamp time, which is precisely why the corridor riding
        // the train has to hang the same ones here. A picture that appeared on one side of the
        // crossing and not the other would break the illusion the twin exists to keep.
        //
        // But it runs LAST, after the contents pass — not first, as it once did. The contents pass
        // opens with {@code CarriageContentsPlacer.discardEntitiesAt}, a sweep of every non-player
        // entity in the interior, meant for a previous carriage's leftovers at this shipyard slot.
        // Sable lifts a plot entity out to the carriage's world pose on the entity's first TICK, not
        // when it is added, so decor spawned a moment before that sweep was still standing at plot
        // coordinates and went with the leftovers: a template's boat, minecart, armor stand or mob was
        // logged as spawned and never seen. Spawning after the sweep is what lets it reach the deck.
        // No part of a portal takes the mob or contents pass — a mob standing in one corridor and not
        // its twin is exactly the difference a player would see at the crossing, and a mob in the cart
        // between them would spend its life in a sealed room — so for those the decor is all there is.
        if (PortalCarriageSelection.isPortalPart(level, carriageIndex)) {
            spawnShellAndPartsDecor(level, origin, variant, dims, config.seed(), carriageIndex, groupAnchorWorldX);
            return;
        }

        spawnShellAndPartsVariantMobs(level, origin, variant, dims, config.seed(), carriageIndex, groupAnchorWorldX);
        if (!(variant instanceof CarriageVariant.Builtin b && b.type() == CarriageType.FLATBED)) {
            applyContents(level, origin, variant, dims, config, carriageIndex,
                /*placeBlocks*/ false, /*spawnEntities*/ true, groupAnchorWorldX, withoutEnemies);
        }
        spawnShellAndPartsDecor(level, origin, variant, dims, config.seed(), carriageIndex, groupAnchorWorldX);
    }

    /**
     * Hang the shell's and every part's template decoration — item frames and paintings — on a
     * carriage that has already been assembled into its Sable sub-level.
     *
     * <p><b>Why deferred.</b> A carriage's blocks are stamped in the source world and lifted into the
     * sub-level the same tick, so anything spawned at stamp time is left standing on the track when
     * the train pulls away. The decor therefore rides the same settle point the contents entities do
     * ({@link #applyContentsEntitiesAt}), at the carriage's shipyard origin — the frame in which
     * {@code TrainStaticContentsCarrier} re-anchors it every tick. An editor plot or a portal twin
     * never moves, so those hang their decor at stamp time instead; see
     * {@link #stampTemplate}.</p>
     *
     * <p>The tag is what makes it move. {@code TrainStaticContentsCarrier} carries item frames and
     * paintings with their carriage only if they hold {@link CarriageContentsPlacer#contentsTagFor}
     * and the spawn anchor beside it — untagged, a picture hangs in the air where the carriage used
     * to be.</p>
     */
    private static void spawnShellAndPartsDecor(ServerLevel level, BlockPos origin,
                                                CarriageVariant variant, CarriageDims dims,
                                                long seed, int carriageIndex, int groupAnchorWorldX) {
        try {
            if (PortalCarriageSelection.isPortalCarriage(level, carriageIndex)) {
                spawnCorridorDecor(level, origin, dims, carriageIndex);
                return;
            }
            // The sealed cart between a pair's two corridors is deliberately left out: nobody can
            // reach it (the corridors swap a player out first), which is the same reason it takes
            // neither the contents pass nor the mob pass.
            if (PortalCarriageSelection.isPortalMiddle(level, carriageIndex)) return;

            Optional<StructureTemplate> shell =
                CarriageTemplateStore.get(level, variant, variantDims(variant, dims));
            if (shell.isPresent()) {
                int spawned = TemplateDecor.spawn(level, origin, shell.get(), contentsMark(level, carriageIndex));
                // The contents pass reports what it spawned; the shell pass is the only other
                // entity-placing stamp on a carriage and used to say nothing, so a boat missing
                // from a deck could not be told apart from one never carried.
                if (spawned > 0) {
                    LOGGER.info("[DungeonTrain] Shell decor: spawned {} entities for variant={} pIdx={} at origin={}",
                        spawned, variant.id(), carriageIndex, origin);
                }
            }
            spawnPartsDecor(level, origin, variant, dims, seed, carriageIndex, groupAnchorWorldX);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] template decor: shell/parts pass failed at origin={} pIdx={}: {}",
                origin, carriageIndex, t.toString());
        }
    }

    /**
     * A portal corridor's own decor, from the corridor variant's template at the corridor's box.
     *
     * <p>Not the slot's rolled variant and not the slot's origin: what stands in a portal slot is a
     * corridor, and a corridor is longer than the slot it was placed for and grows into the cart
     * between the pair. Both figures are re-derived exactly as {@code placeAtGuarded} derives them,
     * from the carriage index alone, so this pass and the stamp agree without either consulting the
     * other.</p>
     */
    private static void spawnCorridorDecor(ServerLevel level, BlockPos origin, CarriageDims dims,
                                           int carriageIndex) {
        int groupSize = DungeonTrainConfig.getGroupSize();
        PortalCarriageRole role = PortalCarriageRole.roleFor(carriageIndex, groupSize);
        int pairKey = PortalCarriageRole.entryIndexOf(carriageIndex, groupSize);
        PortalCorridorKind kind = PortalCarriageSelection.corridorKindFor(level, pairKey);
        BlockPos corridorOrigin =
            origin.offset(PortalCorridorSize.originOffsetX(role, dims, kind), 0, 0);
        CarriageVariant portal = PortalCarriageBuilder.portalVariant(kind);
        CarriageTemplateStore.get(level, portal, PortalCorridorSize.corridorDims(dims, kind))
            .ifPresent(t -> TemplateDecor.spawn(level, corridorOrigin, t,
                contentsMark(level, carriageIndex)));
    }

    /** Every declared part's decoration, at the placement's own origin and under its own mirror. */
    private static void spawnPartsDecor(ServerLevel level, BlockPos origin, CarriageVariant variant,
                                        CarriageDims dims, long seed, int carriageIndex,
                                        int groupAnchorWorldX) {
        Optional<CarriagePartAssignment> assignment = CarriageVariantPartsStore.get(variant);
        if (assignment.isEmpty()) return;
        CarriagePartAssignment a = assignment.get();
        if (a.allNone()) return;
        GateContext gateCtx = partGateContext(level, carriageIndex, dims, groupAnchorWorldX);
        Consumer<Entity> mark = contentsMark(level, carriageIndex);
        for (CarriagePartKind kind : CarriagePartKind.values()) {
            java.util.List<String> picks = a.pickPerPlacement(kind, seed, carriageIndex, gateCtx);
            CarriagePartPlacer.spawnPartDecorAt(level, origin, kind, picks, dims, mark);
        }
    }

    /**
     * Put a whole room's or whole group's decoration back, one carriage at a time.
     *
     * <p>The whole path's answer to {@link #spawnShellAndPartsDecor}, and it runs in the same place for
     * the same reason: a whole slot is stamped in the world only to be lifted into its Sable sub-level
     * the same tick, so its entities are spawned deferred, at shipyard coordinates, once the group has
     * settled ({@code TrainCarriageAppender.firePendingWholeDecorSpawns}).</p>
     *
     * <p>Per carriage rather than one call over the run, because the mark is per carriage: each entity
     * has to be tagged to the carriage it actually stands in, or {@code TrainStaticContentsCarrier}
     * re-anchors a group's far end from the wrong carriage. The slicing is
     * {@link StructurePlaceSettings#setBoundingBox}, which {@link TemplateDecor#spawn} already clips
     * against — the same mechanism the portal room's resize path uses to keep a picture out of the plot
     * next door.</p>
     *
     * @param shipyardOrigin the run's lowest corner in shipyard coords
     * @param firstPIdx      the pIdx of the carriage at {@code shipyardOrigin}
     * @param carriages      how many carriages the template spans — 1 for a room
     */
    public static void spawnWholeDecorAt(ServerLevel level, BlockPos shipyardOrigin, StructureTemplate template,
                                         int firstPIdx, int carriages, CarriageDims dims) {
        try {
            int runs = Math.max(1, carriages);
            int spawned = 0;
            for (int i = 0; i < runs; i++) {
                BlockPos slotMin = shipyardOrigin.offset(i * dims.length(), 0, 0);
                BoundingBox slot = BoundingBox.fromCorners(slotMin,
                    slotMin.offset(dims.length() - 1, dims.height() - 1, dims.width() - 1));
                StructurePlaceSettings settings = new StructurePlaceSettings().setBoundingBox(slot);
                // The template's own origin stays shipyardOrigin for every slice — the bounding box is
                // what selects this carriage's entities, not a shifted origin, or a group's second
                // carriage would spawn its neighbour's decor on top of its own.
                spawned += TemplateDecor.spawn(level, shipyardOrigin, template, settings,
                    contentsMark(level, firstPIdx + i));
            }
            if (spawned > 0) {
                LOGGER.info("[DungeonTrain] Whole decor: spawned {} entities across {} carriage(s) pIdx={} at origin={}",
                    spawned, runs, firstPIdx, shipyardOrigin);
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] template decor: whole pass failed at origin={} pIdx={}: {}",
                shipyardOrigin, firstPIdx, t.toString());
        }
    }

    /**
     * The claim a carriage's decor is spawned under: DT's contents tag plus the spawn anchor, in the
     * shipyard frame, written with the same keys {@link CarriageContentsPlacer} uses. Read by
     * {@code TrainStaticContentsCarrier}, which resolves the carriage owning that coordinate and
     * re-anchors the entity from it every tick.
     */
    private static Consumer<Entity> contentsMark(ServerLevel level, int carriageIndex) {
        long tick = level.getGameTime();
        return entity -> {
            CarriageContentsPlacer.setContentsTag(entity, carriageIndex);
            CompoundTag data = entity.getPersistentData();
            data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X, entity.getX());
            data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y, entity.getY());
            data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z, entity.getZ());
            data.putLong(CarriageContentsPlacer.NBT_SPAWN_GAME_TICK, tick);
            data.putInt(CarriageContentsPlacer.NBT_SPAWN_CARRIAGE_PIDX, carriageIndex);
        };
    }

    /**
     * Re-roll the shell {@link CarriageVariantBlocks} sidecar AND every
     * declared part's {@link CarriagePartVariantBlocks} sidecar, spawning
     * a mob at each cell whose pick has {@code entityId != null}. The
     * block pass already AIRed those cells (the mob entry's state is the
     * empty-placeholder sentinel), so this pass only spawns entities.
     */
    private static void spawnShellAndPartsVariantMobs(ServerLevel level, BlockPos origin,
                                                       CarriageVariant variant, CarriageDims dims,
                                                       long seed, int carriageIndex, int groupAnchorWorldX) {
        spawnShellVariantMobs(level, origin, variant, dims, seed, carriageIndex);
        spawnPartsVariantMobs(level, origin, variant, dims, seed, carriageIndex, groupAnchorWorldX);
    }

    private static void spawnShellVariantMobs(ServerLevel level, BlockPos origin,
                                               CarriageVariant variant, CarriageDims dims,
                                               long seed, int carriageIndex) {
        CarriageDims sidecarDims = variantDims(variant, dims);
        VariantDoc sidecar = CarriageVariantBlocks.loadFor(variant, sidecarDims);
        if (sidecar.isEmpty()) return;
        int spawned = 0;
        try (VariantConditions.Scope conds = VariantConditions.open(
                 VariantConditions.stamped(level, origin::offset, new net.minecraft.core.Vec3i(sidecarDims.length(), sidecarDims.height(), sidecarDims.width())))) {
            for (CarriageVariantBlocks.Entry e : sidecar.entries()) {
                VariantState picked = sidecar.resolve(e.localPos(), seed, carriageIndex);
                if (picked == null || !picked.isMob()) continue;
                BlockPos world = origin.offset(e.localPos());
                if (CarriageContentsPlacer.spawnVariantMob(level, world, picked, carriageIndex)) spawned++;
            }
        }
        if (spawned > 0) {
            LOGGER.info("[DungeonTrain] Mob-variant: spawned {} shell mobs for variant={} pIdx={}",
                spawned, variant.id(), carriageIndex);
        }
    }

    private static void spawnPartsVariantMobs(ServerLevel level, BlockPos origin,
                                               CarriageVariant variant, CarriageDims dims,
                                               long seed, int carriageIndex, int groupAnchorWorldX) {
        Optional<CarriagePartAssignment> assignment =
            games.brennan.dungeontrain.editor.CarriageVariantPartsStore.get(variant);
        if (assignment.isEmpty()) return;
        CarriagePartAssignment a = assignment.get();
        if (a.allNone()) return;
        GateContext gateCtx = partGateContext(level, carriageIndex, dims, groupAnchorWorldX);
        for (CarriagePartKind kind : CarriagePartKind.values()) {
            java.util.List<String> picks = a.pickPerPlacement(kind, seed, carriageIndex, gateCtx);
            CarriagePartPlacer.spawnPartVariantMobsAt(level, origin, kind, picks, dims, seed, carriageIndex);
        }
    }

    /**
     * The spawn-gate context for a carriage's part picks: its Diff-Level band + {@link
     * games.brennan.dungeontrain.worldgen.TrainPhase dimension}, or {@code null} for the
     * editor-preview / template-load sentinel ({@link CarriageContentsPlacer#EDITOR_SENTINEL_PIDX})
     * so authoring shows every part regardless of where the player stands. Shared by {@link
     * #stampPartsOverlay}, {@link #spawnPartsVariantMobs}, and {@link PartRegionFilterProcessor} so
     * all three resolve the identical gated pool — the stamped part, its claimed footprint, and its
     * baked mobs always agree. Mirrors the contents gate at the {@code applyContents} call site.
     */
    static GateContext partGateContext(ServerLevel level, int carriageIndex, CarriageDims dims, int groupAnchorWorldX) {
        return carriageIndex == CarriageContentsPlacer.EDITOR_SENTINEL_PIDX
            ? null
            : GateContext.forCarriageAtWorldX(level, groupAnchorWorldX, carriageIndex, dims.length());
    }

    /**
     * Pick a {@link CarriageContents} variant deterministically for this
     * carriage and stamp its interior on top of the already-placed shell.
     * Wrapped in try/catch so a contents-load failure can't abort the spawn —
     * worst case the interior stays empty with a warning.
     *
     * <p>Skipped for the {@link CarriageType#FLATBED} built-in: a flatbed is
     * just a floor with no walls or roof, so any interior contents would
     * appear as floating blocks visible from every side. Keep flatbeds empty
     * so they read as the train's "separators" between enclosed carriages.</p>
     *
     * <p>{@code placeBlocks} / {@code spawnEntities} let the train-spawn path
     * split the contents pass in two — blocks immediately after assembly
     * (safe regardless of collision-tracker shifts because shipyard chunks
     * track the shift transparently), entities deferred until the carriage
     * has stopped shifting (avoids any timing race with VS's shipyard-entity
     * mixin).</p>
     */
    private static CarriageContents applyContents(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex,
        boolean placeBlocks, boolean spawnEntities, int groupAnchorWorldX, boolean withoutEnemies
    ) {
        if (variant instanceof CarriageVariant.Builtin b && b.type() == CarriageType.FLATBED) {
            return null;
        }
        try {
            // Editor preview / template-load path uses EDITOR_SENTINEL_PIDX — bypass the spawn gate
            // so the editor still rolls from the full candidate pool. Real carriages derive the gate
            // from their group's real placed world-X (groupAnchorWorldX) so the block pass and the
            // deferred entity pass agree AND the dimension flips in lockstep with the band terrain.
            GateContext gateCtx = carriageIndex == CarriageContentsPlacer.EDITOR_SENTINEL_PIDX
                ? null
                : GateContext.forCarriageAtWorldX(level, groupAnchorWorldX, carriageIndex, dims.length());
            boolean enderCarrier = carriageIndex != CarriageContentsPlacer.EDITOR_SENTINEL_PIDX
                && BlackCarriagePlan.VARIANT_ID.equals(variant.id());
            CarriageContents contents = enderCarrier
                ? pickEnderRoom(config.seed(), carriageIndex, variant, gateCtx)
                : CarriageContentsRegistry.pick(config.seed(), carriageIndex, variant, gateCtx,
                    EnemyContentsGate.filter(withoutEnemies));
            RestStopPlan.Kind restStop = enderCarrier ? RestStopPlan.Kind.NONE
                : restStopKind(level, variant, config, carriageIndex, gateCtx);
            if (restStop != RestStopPlan.Kind.NONE) {
                contents = CarriageContentsRegistry.find(restStop.contentsId()).orElse(contents);
            }
            // A memorial somebody riding this way is owed goes in instead. Decided once, in the blocks pass of a
            // carriage being built; the entities pass finds the same answer standing.
            boolean memorial = MemorialRooms.isAt(level, origin)
                || (placeBlocks && !spawnEntities && !enderCarrier && restStop == RestStopPlan.Kind.NONE
                    && MemorialRooms.claim(level, origin, variant, dims, config, carriageIndex, groupAnchorWorldX, withoutEnemies));
            if (memorial) contents = CarriageContentsRegistry.find(MemorialRooms.CONTENTS_ID).orElse(contents);
            // The one place the roll actually happens, with the placement-time gate context. The
            // F3+4 panel reads this back rather than re-rolling, which it cannot do correctly once
            // the train has moved — see PlacedCarriageFacts.
            if (carriageIndex != CarriageContentsPlacer.EDITOR_SENTINEL_PIDX) {
                // Same helper the stamp itself rolls with — pure in (id, seed, pIdx), so the panel
                // reports the orientation the player is standing in, not a second opinion.
                PlacedCarriageFacts.record(carriageIndex, variant, contents,
                    CarriageContentsPlacer.carriageFlip(contents, config.seed(), carriageIndex));
            }
            // Clear any entities left over from a previous carriage at this
            // shipyard position — the block-only clearBoundingBox in
            // TrainAssembler doesn't discard entities, so armor stands and
            // paintings from prior contents at this index would otherwise
            // accumulate each rolling-window cycle. Only relevant when we're
            // about to spawn new entities (the blocks-only pass keeps any
            // pre-existing entities so an in-flight deferred-spawn pending
            // from a prior life of this slot can still complete).
            if (spawnEntities) {
                CarriageContentsPlacer.discardEntitiesAt(level, origin, dims);
            }
            // "Carriage blocks win": read what the shell has standing before any contents block lands.
            PortalCorridorMask keep = placeBlocks
                ? ShellWinsMask.forShell(level, origin, variant, contents, dims) : PortalCorridorMask.NONE;
            if (placeBlocks && spawnEntities) {
                CarriageContentsPlacer.placeAt(level, origin, contents, dims, config.seed(), carriageIndex, keep);
            } else if (placeBlocks) {
                CarriageContentsPlacer.placeBlocksOnly(level, origin, contents, dims, config.seed(), carriageIndex, keep);
                if (memorial) MemorialRooms.dress(level, origin);
            } else if (spawnEntities) {
                CarriageContentsPlacer.placeEntitiesOnly(level, origin, contents, dims, config.seed(), carriageIndex);
            }
            return contents;
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Failed to apply contents at origin={} carriageIndex={} placeBlocks={} spawnEntities={}: {}",
                origin, carriageIndex, placeBlocks, spawnEntities, t.toString());
            return null;
        }
    }

    /**
     * The room of a black carriage: always the Ender Chest room (its group still rolls which version),
     * since {@link #plannedBlack} only places black where that room fits. Editor previews don't come here.
     */
    static CarriageContents pickEnderRoom(long seed, int carriageIndex, CarriageVariant variant, GateContext gateCtx) {
        CarriageContentsAllowList onlyEnder = new CarriageContentsAllowList(
            java.util.Set.of(), java.util.Set.of(BlackCarriagePlan.CONTENTS_ID));
        java.util.function.Predicate<String> ender = id -> BlackCarriagePlan.CONTENTS_ID.equals(id);
        if (!CarriageContentsRegistry.anyAllowed(onlyEnder, ender)) {
            return CarriageContentsRegistry.pick(seed, carriageIndex, variant, gateCtx);
        }
        return CarriageContentsRegistry.pick(seed, carriageIndex, onlyEnder, gateCtx,
            ender.and(CarriageContentsRegistry.sizeFilter(sizeOf(variant))));
    }

    /**
     * The box {@code variant} actually occupies — which is <b>not</b> always the world's carriage
     * dims.
     *
     * <p>It is the box of the shell's {@link #sizeOf size}. The {@code portal} corridor (HALF) runs
     * past its slot into the cart between a portal's pair, and a FULL shell spans its whole group,
     * so their template, editor plot, sidecar bounds and mirror axis are all measured over that
     * longer box instead. Every question of the form
     * "how big is this variant's box" has to come through here, because the pieces disagreeing is
     * not a visible mistake — it is a template silently rejected on size, a mirror reflecting around
     * the wrong axis, and a sidecar entry dropped for being out of bounds.</p>
     *
     * <p><b>{@code portal_short} needs no case of its own</b>, and that is the point of it being a
     * separate variant rather than a second size of {@code portal}: its box <i>is</i> the carriage's,
     * so it falls through to the default. The kind never has to be threaded in here.</p>
     *
     * <p><b>Never feed the result back into {@link #placeAt} or {@code stampBase}.</b> Those derive
     * the corridor length from the world's carriage dims themselves; handing them an
     * already-lengthened figure would apply the growth twice.</p>
     */
    public static CarriageDims variantDims(CarriageVariant variant, CarriageDims dims) {
        return sizeOf(variant).boxOrRoom(dims, games.brennan.dungeontrain.config.DungeonTrainConfig.getGroupSize());
    }

    /**
     * What rest stop this carriage is ({@link RestStopPlan}), or {@link RestStopPlan.Kind#NONE}.
     * Neighbouring shells are predicted with {@link #variantForIndex} under this carriage's gate, so a
     * stretch whose phase or level flips inside the window can rarely miss or double its stop; the
     * gap rule still holds everywhere else.
     */
    private static RestStopPlan.Kind restStopKind(ServerLevel level, CarriageVariant variant,
                                                  CarriageGenerationConfig config, int carriageIndex,
                                                  GateContext gateCtx) {
        if (gateCtx == null || RestStopPlan.windowOf(config.seed(), carriageIndex) == null) return RestStopPlan.Kind.NONE;
        RestStopPlan.Kind kind = RestStopPlan.kindFor(gateCtx.phase());
        if (kind == RestStopPlan.Kind.NONE) return kind;
        // No authored room for this kind yet (the Nether's anchor room): no rest stop rather than a
        // room that would not work here.
        if (CarriageContentsRegistry.find(kind.contentsId()).isEmpty()) return RestStopPlan.Kind.NONE;
        LongPredicate portalGroups = PortalCarriageSelection.portalGroups(level, config.groupSize());
        boolean isStop = RestStopPlan.isRestStop(config.seed(), carriageIndex, i -> {
            CarriageVariant v = i == carriageIndex ? variant
                : variantForIndex(i, config, CarriageWeights.current(), gateCtx, portalGroups);
            return !isAnyFlatbed(v) && sizeOf(v) == ContentsSize.ROOM && takesRestStop(v, kind);
        });
        return isStop ? kind : RestStopPlan.Kind.NONE;
    }

    /** A shell whose author's allow-list keeps the rest-stop room out never gets one forced in. */
    private static boolean takesRestStop(CarriageVariant v, RestStopPlan.Kind kind) {
        return games.brennan.dungeontrain.editor.CarriageVariantContentsAllowStore.get(v)
            .map(allow -> allow.isAllowed(kind.contentsId()))
            .orElse(true);
    }

    /**
     * The {@link ContentsSize} a shell is built at, and so the only size of contents it may take.
     * Declared once when the shell is made ({@code templates/sizes.json}): {@code portal} is
     * {@link ContentsSize#HALF}, a group-long carriage {@link ContentsSize#FULL}, everything else a
     * one-carriage {@link ContentsSize#ROOM}.
     */
    /** {@link #sizeOf(CarriageVariant)} by id — Room for an id with no variant. */
    public static ContentsSize sizeOfId(String id) {
        return CarriageVariantRegistry.find(id).map(CarriagePlacer::sizeOf).orElse(ContentsSize.ROOM);
    }

    public static ContentsSize sizeOf(CarriageVariant variant) {
        // A Workbench carriage under test was measured when it was stood up; it has no sizes.json row.
        ContentsSize scratch = games.brennan.dungeontrain.editor.workbench.WorkbenchTestScratch.shellSizeOf(variant.id());
        if (scratch != null) return scratch;
        // A template's pool is its size (ShellPool). One in the Room folder may still carry a size
        // declaration: the portal corridors, and a Group carriage made before the pools existed.
        ShellPool pool = ShellPool.poolOf(variant.id());
        if (pool != ShellPool.ROOM) return pool.size();
        return games.brennan.dungeontrain.editor.TemplateSizeStore.SHELLS.sizeOf(variant.id());
    }

    private static void applyVariantBlocks(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, CarriageGenerationConfig config, int carriageIndex
    ) {
        applyVariantBlocks(level, origin, variant, dims, config.seed(), carriageIndex);
    }

    /**
     * Resolve and lay a variant's template sidecar over an already-stamped shell, rolled at an
     * explicit {@code (seed, index)}.
     *
     * <p><b>Public because the portal corridor needs the same three behaviours and must not
     * reimplement them:</b> the placeholder→air translation, the lock-aware
     * {@code RotationApplier} call, and the {@code ContainerContentsPlacement} hand-off that lets a
     * picked chest roll its pool. A corridor cannot reuse the {@code CarriageGenerationConfig}
     * overload because it does not roll against its own carriage index — both halves of a crossing
     * have to resolve identically and neither knows about the other, so
     * {@code PortalCarriageBuilder} passes the pair's key instead. See
     * {@code PortalCarriageBuilder.stampCorridorFrom}.</p>
     */
    public static void applyVariantBlocks(
        ServerLevel level, BlockPos origin, CarriageVariant variant,
        CarriageDims dims, long seed, int carriageIndex
    ) {
        CarriageDims sidecarDims = variantDims(variant, dims);
        VariantDoc sidecar = CarriageVariantBlocks.loadFor(variant, sidecarDims);
        if (sidecar.isEmpty()) return;
        java.util.function.Predicate<BlockPos> within = GrowthPass.inside(origin,
            sidecarDims.length(), sidecarDims.height(), sidecarDims.width());
        try (ConnectPass.Scope ignored = ConnectPass.open();
             GrowthPass.Scope grown = GrowthPass.open();
             VariantConditions.Scope conds = VariantConditions.open(
                 VariantConditions.stamped(level, origin::offset, new net.minecraft.core.Vec3i(sidecarDims.length(), sidecarDims.height(), sidecarDims.width())))) {
            for (CarriageVariantBlocks.Entry e : sidecar.entries()) {
                VariantState picked = sidecar.resolve(e.localPos(), seed, carriageIndex);
                int lockId = sidecar.lockIdAt(e.localPos());
                // One write per space: a door / bed / tall plant cell owns two (MultiBlockVariants).
                for (MultiBlockVariants.Write w : MultiBlockVariants.expand(e.states(), sidecar.spanAt(e.localPos()), picked, e.localPos(),
                        seed, carriageIndex, v -> games.brennan.dungeontrain.editor.RotationApplier.apply(
                            StagePlacementScope.resolve(v.state()), v,
                            e.localPos(), seed, carriageIndex, lockId,
                            sidecar.rotationLockIdAt(e.localPos())))) {
                    BlockPos world = origin.offset(w.localPos());
                    if (w.isAir()) {
                        SilentBlockOps.setBlockSilent(level, world, Blocks.AIR.defaultBlockState());
                    } else {
                        games.brennan.dungeontrain.editor.ContainerContentsPlacement.place(
                            level, world, w.state(), w.entry().blockEntityNbt(),
                            games.brennan.dungeontrain.editor.BlockVariantPlot.carriageKey(variant.id()), w.localPos(), seed, carriageIndex,
                            w.entry().linkedLootPrefabId());
                        ConnectPass.note(level, world, w.entry(), w.state());
                        games.brennan.dungeontrain.editor.RotationApplier.stampObeliskGems(level, world, w.state(),
                            w.entry(), e.localPos(), seed, carriageIndex, lockId);
                        GrowthPass.note(level, world, w.entry(), w.state(), w.localPos(), seed, carriageIndex, within);
                    }
                }
            }
        }
    }

    /**
     * Stamp the carriage's monolithic base layer: tier-1 config override →
     * tier-2 bundled resource (handled inside {@link CarriageTemplateStore})
     * → tier-3 legacy hardcoded generator (built-ins only). Returns a source
     * tag for logging, or {@code null} when nothing was stamped (custom
     * variants without any NBT on disk).
     *
     * <p>Half-flatbed pads are NOT placed via this method — they're
     * placed directly by {@link TrainAssembler#spawnGroup} via
     * {@link #placeHalfFlatbedPad}, OUTSIDE the integer carriage-slot
     * grid.</p>
     */
    /**
     * Forget a portal pair's severing as its group is re-stamped.
     *
     * <p><b>Why a re-stamp is a repair.</b> {@link games.brennan.dungeontrain.portal.PortalSever}
     * closes a pair's way in when a hole is broken in the twin-side half of a corridor's shell,
     * because from inside the corridor that hole shows open sky on the train side and a deepslate
     * plug in the twin, and the illusion cannot survive being contradicted. The record has to be
     * stored rather than re-derived, since the hole itself does not last — which is exactly what
     * this is about: the template stamped here <b>restores the shell</b>, so a moment from now
     * there will be no contradiction left to refuse for.</p>
     *
     * <p>Left permanent, as it used to be, a single creeper — or one stray swing at a floor block —
     * killed that place on the track for the life of the world, and the pair that came back round
     * intact still led nowhere. Live telemetry had severing as four out of five of every reported
     * dimensional-carriage breakage, which is what settled it.</p>
     *
     * <p>Called from the spawn path only. The editor's own {@code placeAt} has no carriage index and
     * no train pair to repair; see the two-placeAt note on this class.</p>
     */
    private static void repairSeveredPair(ServerLevel level, int pairKey) {
        // A rebuild is a copy; the real pair's severed state is none of its business.
        if (games.brennan.dungeontrain.train.id.RebuildScope.active()) return;
        if (!PortalRegistry.get(level).repairPair(pairKey)) return;
        LOGGER.info("[DungeonTrain] Portal pair {} repaired: its corridors are being re-stamped from "
            + "their template, so the shell that was broken open is whole again.", pairKey);
    }

    private static String stampBase(ServerLevel level, BlockPos origin, CarriageVariant variant,
                                    CarriageDims dims, long seed, int carriageIndex,
                                    boolean flatbedAtBack, boolean flatbedAtFront, int groupAnchorWorldX,
                                    boolean relight) {
        // Looked up against the VARIANT's box, not the world's carriage dims. CarriageTemplateStore
        // caches by variant id alone and re-checks the cached entry against whatever dims the caller
        // passed — so asking for the portal corridor at carriage dims does not merely miss, it caches
        // an empty result under "portal" that then defeats the correctly-sized lookup for the rest of
        // the session, dropping every corridor (and every saved edit to it) back to the built-in.
        Optional<StructureTemplate> stored =
            CarriageTemplateStore.get(level, variant, variantDims(variant, dims));
        if (stored.isPresent()) {
            // Filter cells the parts overlay will claim — keeps the base from
            // stamping (and the parts overlay from having to pre-erase) any
            // 2-tall paired-half block whose cascade would drop an item.
            Optional<PartRegionFilterProcessor> filter = PartRegionFilterProcessor.forVariant(
                level, origin, variant, dims, seed, carriageIndex, flatbedAtBack, flatbedAtFront, groupAnchorWorldX);
            // Silent-clear claimed cells first so any leftover content (rolling-
            // window cycle, returning to a saved chunk) doesn't show through
            // the parts template's air cells (e.g. an open-doorway frame).
            // Without this pre-clear, the base filter alone leaves whatever
            // was previously in those cells untouched.
            filter.ifPresent(p -> p.clearClaimedCellsSilently(level));
            stampTemplate(level, origin, stored.get(), filter.orElse(null), relight, /*decorBox*/ null,
                TemplateDecor.Rule.CARRIAGE);
            return "stored";
        }
        if (variant instanceof CarriageVariant.Builtin b) {
            legacyPlaceAt(level, origin, b.type(), dims, relight);
            return "legacy";
        }
        // Both portal corridors are customs with code-generated geometry to fall back on, so they
        // stamp something even before anyone has authored their .nbt. Without this the editor would
        // open an empty plot for them — and the editor is where those .nbt files are meant to come
        // from.
        for (PortalCorridorKind kind : PortalCorridorKind.values()) {
            if (!variant.equals(PortalCarriageBuilder.portalVariant(kind))) continue;
            PortalCarriageBuilder.stampCorridorFrom(level, origin, dims, kind, relight);
            return PortalCarriageBuilder.portalVariant(kind).id();
        }
        // Same for the cart between a portal's corridors: something to open in the editor before
        // anyone has authored its .nbt, since the editor is where that .nbt comes from. SHORT is the
        // kind that leaves a whole cart standing, so it is the shape the editor's plot wants.
        if (variant.equals(PortalCarriageBuilder.middleVariant())) {
            PortalCarriageBuilder.stampMiddle(
                level, origin, dims, PortalCorridorKind.SHORT, relight, carriageIndex);
            return "portal_middle";
        }
        return null;
    }

    // ─── Half-flatbed pad placement ─────────────────────────────────────
    // Half-flatbed pads sit OUTSIDE the integer carriage-slot grid at
    // each end of a sub-level: [BACK pad | groupSize × enclosed | FRONT pad].
    // Both pads use a single half-sized template derived once from the
    // FLATBED's stored NBT — BACK stamps it as-is, FRONT stamps it with
    // Mirror.FRONT_BACK so the two pads are visual mirror images.
    // Adjacent sub-levels' BACK + FRONT pads at every seam combine to
    // 2 × halfPadLen blocks of contiguous floor — for length=9 (the
    // default), halfPadLen=5 → 10 contiguous floor blocks straddling
    // each seam.
    // ────────────────────────────────────────────────────────────────────

    /**
     * Width (in blocks along the carriage's X axis) of one half-flatbed
     * pad. Defined as {@code (length + 1) / 2} so a SINGLE half-sized
     * NBT works for both pads at any length, and adjacent groups'
     * BACK + FRONT pads at every seam combine to {@code 2 × halfPadLen}
     * blocks of contiguous floor (= {@code length + 1} for odd lengths,
     * exact {@code length} for even).
     *
     * <p>For length=9, halfPadLen=5 → 5+5=10 contiguous floor at every
     * seam (1 block of overshoot vs a single carriage's floor —
     * invisible visually). For length=8, halfPadLen=4 → 4+4=8, exact.</p>
     */
    public static int halfPadLen(CarriageDims dims) {
        return (dims.length() + 1) / 2;
    }

    /** Invalidate the half-flatbed template cache. Wired to {@code ServerStoppedEvent}. */
    public static void clearHalfFlatbedCache() {
        HALF_FLATBED_CACHE.clear();
    }

    /**
     * Eagerly populate the body, parts, and half-flatbed template caches so
     * subsequent {@link #placeAt} / {@link #placeHalfFlatbedPad} calls hit the
     * in-memory cache instead of paying a first-access NBT-load-from-disk hit.
     *
     * <p>Without this, the first spawn touching a given variant pays the disk
     * read on the server thread — manifesting as per-spawn variance of
     * 5-2500 ms during the bootstrap eager-fill. Warming once up-front
     * collapses that variance into a single, observable phase.</p>
     *
     * <p>Called from {@link games.brennan.dungeontrain.event.TrainBootstrapEvents}
     * during {@code ServerStartedEvent} before any train is spawned. Idempotent;
     * subsequent calls are cheap cache hits.</p>
     */
    public static void warmTemplateCaches(ServerLevel level, CarriageDims dims) {
        long t0 = System.nanoTime();
        int bodyHits = 0;
        int partHits = 0;
        for (CarriageVariant variant : CarriageVariantRegistry.allVariants()) {
            // At the variant's OWN box — this sweep runs over every registered variant on
            // ServerStartedEvent, so warming the portal corridor at plain carriage dims would log a
            // size-mismatch warning on every world load and leave the one variant that most needs
            // warming un-warmed.
            CarriageTemplateStore.get(level, variant, variantDims(variant, dims));
            bodyHits++;
            Optional<CarriagePartAssignment> assignment = CarriageVariantPartsStore.get(variant);
            if (assignment.isEmpty()) continue;
            CarriagePartAssignment a = assignment.get();
            for (CarriagePartKind kind : CarriagePartKind.values()) {
                for (String name : a.names(kind)) {
                    if (name == null || name.isBlank() || CarriagePartKind.NONE.equals(name)) continue;
                    CarriagePartTemplateStore.get(level, kind, name, dims);
                    partHits++;
                }
            }
        }
        getOrBuildHalfFlatbedTemplate(level, dims);
        // The Whole pool too, so the first whole slot or group never reads disk on the server thread.
        int wholeHits = 0;
        for (String id : WholeCarriageRegistry.ids()) {
            games.brennan.dungeontrain.editor.WholeCarriageTemplateStore.get(level, new WholeCarriage(id), dims);
            wholeHits++;
        }
        for (String id : CarriageGroupRegistry.ids()) {
            games.brennan.dungeontrain.editor.CarriageGroupTemplateStore.carriagesIn(level, new CarriageGroup(id), dims);
            wholeHits++;
        }
        LOGGER.info("[DungeonTrain] Template caches warmed: {} body, {} part, {} whole, +half-flatbed in {}ms",
            bodyHits, partHits, wholeHits, (System.nanoTime() - t0) / 1_000_000);
    }

    /**
     * Resolve the half-sized flatbed template for {@code dims}, deriving
     * it from the full FLATBED's stored NBT on first call and caching
     * the result. {@code Optional.empty()} marks "FLATBED has no NBT
     * for these dims" so subsequent spawns short-circuit straight to
     * {@link #legacyHalfFlatbedFloor} without re-attempting extraction.
     */
    private static Optional<StructureTemplate> getOrBuildHalfFlatbedTemplate(ServerLevel level, CarriageDims dims) {
        return getOrBuildHalfFlatbedTemplate(level, dims, FLATBED_VARIANT);
    }

    private static Optional<StructureTemplate> getOrBuildHalfFlatbedTemplate(ServerLevel level, CarriageDims dims,
                                                                             CarriageVariant flatbed) {
        HalfFlatbedKey key = new HalfFlatbedKey(flatbed.id(), dims);
        Optional<StructureTemplate> cached = HALF_FLATBED_CACHE.get(key);
        if (cached != null) return cached;
        Optional<StructureTemplate> built = buildHalfFlatbedTemplate(level, dims, flatbed);
        HALF_FLATBED_CACHE.put(key, built);
        return built;
    }

    /**
     * Build a {@code halfPadLen × height × width} sub-template from
     * FLATBED's stored NBT by saving the full template's CompoundTag,
     * shrinking the {@code "size"} field's X dimension to halfPadLen,
     * filtering the {@code "blocks"} list to keep only entries with
     * {@code pos[0] < halfPadLen}, and reloading the trimmed tag into a
     * fresh {@link StructureTemplate}. The {@code "palette"} and
     * {@code "entities"} lists carry over unchanged — orphaned palette
     * entries don't hurt placement.
     */
    private static Optional<StructureTemplate> buildHalfFlatbedTemplate(ServerLevel level, CarriageDims dims,
                                                                        CarriageVariant flatbed) {
        Optional<StructureTemplate> source = CarriageTemplateStore.get(level, flatbed, dims);
        if (source.isEmpty()) {
            LOGGER.debug("[DungeonTrain] No FLATBED NBT for dims {}x{}x{} — half-flatbed pads will use hardcoded floor fallback.",
                dims.length(), dims.height(), dims.width());
            return Optional.empty();
        }

        int padLen = halfPadLen(dims);
        CompoundTag fullTag = source.get().save(new CompoundTag());

        ListTag sizeList = fullTag.getList("size", Tag.TAG_INT);
        if (sizeList.size() != 3) {
            LOGGER.warn("[DungeonTrain] FLATBED template size list malformed (size={}); skipping half-flatbed extraction.",
                sizeList.size());
            return Optional.empty();
        }
        sizeList.set(0, IntTag.valueOf(padLen));

        ListTag fullBlocks = fullTag.getList("blocks", Tag.TAG_COMPOUND);
        ListTag filtered = new ListTag();
        for (int i = 0; i < fullBlocks.size(); i++) {
            CompoundTag blockTag = fullBlocks.getCompound(i);
            ListTag posList = blockTag.getList("pos", Tag.TAG_INT);
            if (posList.size() != 3) continue;
            if (posList.getInt(0) < padLen) filtered.add(blockTag);
        }
        fullTag.put("blocks", filtered);

        HolderGetter<Block> blockHolders = level.holderLookup(Registries.BLOCK);
        StructureTemplate half = new StructureTemplate();
        half.load(blockHolders, fullTag);

        LOGGER.info("[DungeonTrain] Built half-flatbed template for dims {}x{}x{} — halfPadLen={}, kept {}/{} blocks.",
            dims.length(), dims.height(), dims.width(), padLen, filtered.size(), fullBlocks.size());
        return Optional.of(half);
    }

    /**
     * Place a half-flatbed pad at world {@code origin}, occupying
     * {@code halfPadLen × dims.height() × dims.width()} blocks at world
     * X range {@code [origin.x, origin.x + halfPadLen - 1]}.
     * {@link HalfPadSide#BACK} stamps the half-template as-is;
     * {@link HalfPadSide#FRONT} stamps it with {@link Mirror#FRONT_BACK}
     * (X-axis mirror) so the two pads are visual mirrors of each other
     * across each sub-level's interior.
     *
     * <p>{@code Mirror.FRONT_BACK} negates template-local X relative to
     * the stamp pivot, so a naive {@code placeInWorld(origin, origin, …)}
     * with mirror would land blocks at world X ∈ {@code [origin.x − padLen + 1, origin.x]}
     * (extending BACKWARDS from origin, overlapping the previous enclosed
     * carriage). To keep the FRONT pad's footprint at
     * {@code [origin.x, origin.x + padLen - 1]}, the stamp position is
     * pre-shifted by {@code padLen − 1} on X (same trick as
     * {@link games.brennan.dungeontrain.tunnel.TunnelPlacer#placePortalNamed}).</p>
     *
     * <p>If FLATBED has no NBT, falls back to a hardcoded stone-bricks
     * floor over the pad footprint via {@link #legacyHalfFlatbedFloor}.</p>
     *
     * @return the set of block positions filled — pass directly to
     *     {@code Shipyards.assemble()} alongside the enclosed carriages.
     */
    public static Set<BlockPos> placeHalfFlatbedPad(ServerLevel level, BlockPos origin, HalfPadSide side, CarriageDims dims) {
        return placeHalfFlatbedPad(level, origin, side, dims, FLATBED_VARIANT);
    }

    /**
     * As above, cut from {@code flatbed} — the built-in or a flatbed variant ({@link FlatbedPadSelection}).
     * A group's two pads are cut from the same one.
     */
    public static Set<BlockPos> placeHalfFlatbedPad(ServerLevel level, BlockPos origin, HalfPadSide side, CarriageDims dims,
                                                    CarriageVariant flatbed) {
        int padLen = halfPadLen(dims);
        Optional<StructureTemplate> halfTemplate = getOrBuildHalfFlatbedTemplate(level, dims, flatbed);
        if (halfTemplate.isPresent()) {
            StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true);
            BlockPos stampOrigin;
            if (side == HalfPadSide.FRONT) {
                settings.setMirror(Mirror.FRONT_BACK);
                // Shift the stamp pivot to origin + padLen - 1 so that
                // Mirror.FRONT_BACK's negation of local-x lands the
                // template's blocks at world X ∈ [origin.x, origin.x + padLen - 1]
                // instead of [origin.x - padLen + 1, origin.x].
                stampOrigin = origin.offset(padLen - 1, 0, 0);
            } else {
                stampOrigin = origin;
            }
            stampTemplateSectionLocal(level, stampOrigin, halfTemplate.get(), settings);
        } else {
            legacyHalfFlatbedFloor(level, origin, padLen, dims);
        }
        Set<BlockPos> placed = collectHalfPadFootprint(level, origin, padLen, dims);
        LOGGER.debug("[DungeonTrain] Placed half-flatbed pad side={} origin={} padLen={} expectedExtent=[{}, {}]x[y,y+{}]x[z,z+{}] blocks={}",
            side, origin, padLen,
            origin.getX(), origin.getX() + padLen - 1,
            dims.height() - 1, dims.width() - 1,
            placed.size());
        return placed;
    }

    private static void legacyHalfFlatbedFloor(ServerLevel level, BlockPos origin, int padLen, CarriageDims dims) {
        BlockState floor = BlockStates.FLOOR;
        for (int dx = 0; dx < padLen; dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                // Section-local: ephemeral, lifted into a Sable sub-level this tick.
                SilentBlockOps.setBlockSectionLocal(level, origin.offset(dx, 0, dz), floor);
            }
        }
    }

    private static Set<BlockPos> collectHalfPadFootprint(ServerLevel level, BlockPos origin, int padLen, CarriageDims dims) {
        Set<BlockPos> placed = new HashSet<>();
        for (int dx = 0; dx < padLen; dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (!level.getBlockState(pos).isAir()) {
                        placed.add(pos.immutable());
                    }
                }
            }
        }
        return placed;
    }

    /**
     * Stamp any declared part templates on top of whatever base already sits
     * in the carriage footprint. Each slot's pick is resolved deterministically
     * from {@link CarriagePartAssignment#pick}; slots set to
     * {@link CarriagePartKind#NONE} or whose picked template is missing from
     * disk are skipped (leaving the base's content in that region untouched).
     * Returns a short descriptor of which kinds were overlaid, or {@code null}
     * when no overlay ran.
     */
    private static String stampPartsOverlay(ServerLevel level, BlockPos origin, CarriageVariant variant,
                                             CarriageDims dims, long seed, int carriageIndex,
                                             boolean flatbedAtBack, boolean flatbedAtFront,
                                             int groupAnchorWorldX, String stageFilter, boolean relight) {
        Optional<CarriagePartAssignment> assignment = CarriageVariantPartsStore.get(variant);
        if (assignment.isEmpty()) return null;
        CarriagePartAssignment a = assignment.get();
        // Stage preview still processes an all-NONE assignment so its swappable slots air out over the
        // kept base shell; the normal path keeps its early-out (base shows through unchanged).
        if (a.allNone() && stageFilter == null) return null;

        if (stageFilter != null) {
            return stampPartsOverlayForStage(level, origin, a, dims, seed, carriageIndex,
                flatbedAtBack, flatbedAtFront, stageFilter, relight);
        }

        GateContext gateCtx = partGateContext(level, carriageIndex, dims, groupAnchorWorldX);
        StringBuilder desc = new StringBuilder();
        for (CarriagePartKind kind : CarriagePartKind.values()) {
            // Pick once per placement so walls / doors honour the per-entry
            // SideMode (BOTH = mirror; ONE = always pick a different name
            // for the other side; EITHER = seeded coin-flip). Door entries
            // additionally filter by EndMode against the flatbed-neighbour
            // flags. Floor / roof resolves to a single-element list and
            // behaves as before. The gate drops out-of-band / out-of-dimension
            // entries before the draw (ungated fallback keeps the slot fillable).
            java.util.List<String> picks = a.pickPerPlacement(
                kind, seed, carriageIndex, flatbedAtBack, flatbedAtFront, gateCtx);
            boolean stamped = false;
            for (String picked : picks) {
                if (!CarriagePartKind.NONE.equals(picked)
                    && CarriagePartTemplateStore.get(level, kind, picked, dims).isPresent()) {
                    stamped = true;
                    break;
                }
            }
            if (!stamped) continue;
            CarriagePartPlacer.placeAtPerPlacement(level, origin, kind, picks, dims, seed, carriageIndex, relight);
            if (desc.length() > 0) desc.append(",");
            desc.append(kind.id()).append("=");
            if (picks.size() == 1 || picks.get(0).equals(picks.get(picks.size() - 1))) {
                desc.append(picks.get(0));
            } else {
                desc.append(String.join("/", picks));
            }
        }
        return desc.length() == 0 ? null : "parts(" + desc + ")";
    }

    /**
     * Stage-filtered editor-preview overlay — the "Keep shell, swap parts" view for a focused
     * {@link games.brennan.dungeontrain.editor.EditorStageSelection Stage}. Editor-only: reached
     * solely from the 4-arg {@link #placeAt} when a stage is selected; every spawn path passes
     * {@code stageFilter == null} and never lands here.
     *
     * <p>The base shell is left as {@code stampBase} placed it. Then, per swappable kind, the whole
     * slot is aired out ({@link CarriagePartPlacer#eraseKind}) and only the part linked to the selected
     * stage is stamped back on top — so an unassigned slot reads as air while the carriage's non-slot
     * structure stays. Unlike the gated path there is no ungated fallback: nothing linked ⇒ air.</p>
     */
    private static String stampPartsOverlayForStage(ServerLevel level, BlockPos origin, CarriagePartAssignment a,
                                                    CarriageDims dims, long seed, int carriageIndex,
                                                    boolean flatbedAtBack, boolean flatbedAtFront, String stageFilter,
                                                    boolean relight) {
        // The selected stage's own gate — the tier-2 fallback target: when a slot has nothing explicitly
        // linked to the stage, any part whose effective gate overlaps this gate shows instead of air.
        games.brennan.dungeontrain.template.TemplateGate stageGate =
            games.brennan.dungeontrain.editor.StageStore.gateOf(stageFilter).orElse(null);
        StringBuilder desc = new StringBuilder();
        for (CarriagePartKind kind : CarriagePartKind.values()) {
            java.util.List<String> picks = a.pickPerPlacementForStage(
                kind, seed, carriageIndex, flatbedAtBack, flatbedAtFront, stageFilter, stageGate);
            // Air out the whole slot first (drop the base shell inside this swappable band), then stamp
            // any stage-linked placement on top. Nothing linked (or template missing) ⇒ the slot stays air.
            CarriagePartPlacer.eraseKind(level, origin, kind, dims);
            boolean stamped = false;
            for (String picked : picks) {
                if (!CarriagePartKind.NONE.equals(picked)
                    && CarriagePartTemplateStore.get(level, kind, picked, dims).isPresent()) {
                    stamped = true;
                    break;
                }
            }
            if (!stamped) continue;
            CarriagePartPlacer.placeAtPerPlacement(level, origin, kind, picks, dims, seed, carriageIndex, relight);
            if (desc.length() > 0) desc.append(",");
            desc.append(kind.id()).append("=");
            if (picks.size() == 1 || picks.get(0).equals(picks.get(picks.size() - 1))) {
                desc.append(picks.get(0));
            } else {
                desc.append(String.join("/", picks));
            }
        }
        return "parts(stage:" + stageFilter + (desc.length() == 0 ? " —" : " " + desc) + ")";
    }

    private static Set<BlockPos> finishPlace(ServerLevel level, BlockPos origin,
                                             CarriageVariant variant, CarriageDims dims,
                                             String base, String overlay) {
        Set<BlockPos> placed = collectFootprint(level, origin, dims);
        String sources = joinSources(base, overlay);
        if (placed.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Empty carriage placed — variant={} origin={} sources={}{}",
                variant.id(), origin, sources.isEmpty() ? "none" : sources,
                sources.isEmpty() ? " (custom variant missing NBT and no parts overlay; "
                    + CarriageTemplateStore.fileFor(variant) + " not found)" : "");
        } else {
            LOGGER.info("[DungeonTrain] Placed carriage variant={} origin={} sources={} blocks={}",
                variant.id(), origin, sources, placed.size());
        }
        return placed;
    }

    private static String joinSources(String base, String overlay) {
        if (base != null && overlay != null) return base + "+" + overlay;
        if (base != null) return base;
        if (overlay != null) return overlay;
        return "";
    }

    /** For the picks made without a train (tests): no group holds a portal. */
    private static final LongPredicate NO_PORTAL_GROUPS = g -> false;

    /**
     * Deterministic variant selector for carriage index {@code i}, dispatched
     * on {@link CarriageGenerationMode}. Delegates to the weighted overload
     * using the active server's {@link CarriageWeights#current()}, ungated and with no portal groups. Weight 1
     * (the default for any variant not mentioned in {@code weights.json}) makes
     * the pick uniform over the pool, matching the pre-weighting behaviour.
     */
    public static CarriageVariant variantForIndex(int i, CarriageGenerationConfig config) {
        return variantForIndex(i, config, CarriageWeights.current());
    }

    /**
     * Like {@link #variantForIndex(int, CarriageGenerationConfig)} but
     * guaranteed to return a non-flatbed (enclosed) variant — used by
     * {@link TrainAssembler#spawnGroup} for the inner slots of a group
     * (where the half-flatbeds at the ends already provide the bed at
     * sub-level seams; a mid-group flatbed would be a wasted slot).
     *
     * <p>If {@code variantForIndex} returns a flatbed-like variant
     * (full flatbed or half-flatbed), this falls back to a weighted seeded
     * pick from the non-flatbed pool.</p>
     */
    public static CarriageVariant enclosedVariantForIndex(int i, CarriageGenerationConfig config) {
        return enclosedVariantForIndex(i, config, null, NO_PORTAL_GROUPS);
    }

    /**
     * Gate-aware {@link #enclosedVariantForIndex(int, CarriageGenerationConfig)}: when
     * {@code gateCtx} is non-null, out-of-level / out-of-phase variants are dropped from the pool
     * before the weighted pick (an emptied pool falls back to the ungated pool — the train never
     * stalls). {@code null} skips gating (editor previews / tests).
     *
     * @param portalGroups which group ordinals hold a portal, so no black carriage is planned there; on a
     *                     live train {@link PortalCarriageSelection#portalGroups(ServerLevel, int)}
     */
    public static CarriageVariant enclosedVariantForIndex(int i, CarriageGenerationConfig config, GateContext gateCtx,
                                                          LongPredicate portalGroups) {
        CarriageVariant v = variantForIndex(i, config, CarriageWeights.current(), gateCtx, portalGroups);
        if (!isAnyFlatbed(v)) return v;
        CarriageVariant black = plannedBlack(i, config, CarriageWeights.current(), gateCtx, portalGroups);
        if (black != null) return black;
        List<CarriageVariant> pool =
            filterOutFlatbed(filterOutBlack(filterOutPortal(CarriageVariantRegistry.allVariants())));
        if (pool.isEmpty()) return v; // fallback to whatever variantForIndex gave
        return weightedSeededPick(config.seed(), i, pool, CarriageWeights.current(), gateCtx);
    }

    /**
     * Weighted deterministic variant selector for carriage index {@code i},
     * dispatched on {@link CarriageGenerationMode}:
     *
     * <ul>
     *   <li><b>LOOPING</b> — cycles through {@link CarriageVariantRegistry#allVariants()}
     *       so built-ins come first, customs after. Ignores {@code weights} —
     *       the deterministic cycle doesn't apply to random distributions.</li>
     *   <li><b>RANDOM</b> — seeded {@code (seed, index)} pick from all variants,
     *       biased by {@code weights}. Weight 0 excludes a variant from the pool.</li>
     *   <li><b>RANDOM_GROUPED</b> — every {@code (groupSize + 1)}th index is the built-in
     *       flatbed regardless of weights (the separator slot is a fixed visual rhythm);
     *       every other index is a weighted seeded pick from all non-flatbed variants.</li>
     * </ul>
     *
     * <p>All three modes are pure functions of {@code (i, config, registry state,
     * weights state)}, plus the gate and portal groups where an overload takes them — no
     * {@code java.util.Random} state escapes the call and no server is looked up. So
     * long as the registry and weights are stable, walking back over a stretch
     * of track always re-places the identical carriage.</p>
     */
    public static CarriageVariant variantForIndex(int i, CarriageGenerationConfig config, CarriageWeights weights) {
        return variantForIndex(i, config, weights, null, NO_PORTAL_GROUPS);
    }

    /**
     * Gate-aware {@link #variantForIndex(int, CarriageGenerationConfig, CarriageWeights)}.
     * {@code gateCtx} (when non-null) prunes out-of-level / out-of-phase variants from the weighted
     * pool. The LOOPING mode is a deterministic cycle and ignores both weights and the gate (its
     * fixed rhythm must not be perturbed), matching how it already ignores {@code weights}.
     *
     * @param portalGroups which group ordinals hold a portal, so no black carriage is planned there; on a
     *                     live train {@link PortalCarriageSelection#portalGroups(ServerLevel, int)}
     */
    public static CarriageVariant variantForIndex(int i, CarriageGenerationConfig config, CarriageWeights weights,
                                                  GateContext gateCtx, LongPredicate portalGroups) {
        // Portal templates are never an ordinary carriage's business — which carriages are portal
        // corridors is PortalCarriageSelection's answer alone, and it is given long before this is
        // asked. Filtered structurally rather than left to a weight of 0: LOOPING ignores weights
        // entirely and would cycle a corridor into the train, and the weights now carry the split
        // between the two corridor kinds so they can no longer be zero.
        List<CarriageVariant> allVariants = filterOutPortal(CarriageVariantRegistry.allVariants());
        // Black carriages are spaced by BlackCarriagePlan, never by the weighted draw.
        List<CarriageVariant> variants = config.mode() == CarriageGenerationMode.LOOPING
            ? allVariants : filterOutBlack(allVariants);
        if (variants.isEmpty()) variants = allVariants;
        if (allVariants.isEmpty()) {
            // Defensive: registry should always have the four built-ins, but
            // if tests clear() it we still need a well-defined answer.
            return FLATBED_VARIANT;
        }
        return switch (config.mode()) {
            case LOOPING -> variants.get(Math.floorMod(i, variants.size()));
            case RANDOM -> {
                CarriageVariant black = plannedBlack(i, config, weights, gateCtx, portalGroups);
                yield black != null ? black : weightedSeededPick(config.seed(), i, variants, weights, gateCtx);
            }
            case RANDOM_GROUPED -> {
                int cycleLen = config.groupSize() + 1;
                int pos = Math.floorMod(i, cycleLen);
                if (pos == config.groupSize()) {
                    yield FLATBED_VARIANT;
                }
                CarriageVariant black = plannedBlack(i, config, weights, gateCtx, portalGroups);
                if (black != null) yield black;
                List<CarriageVariant> nonFlatbed = filterOutFlatbed(variants);
                if (nonFlatbed.isEmpty()) {
                    // Only the flatbed registered — no meaningful "group member"
                    // choice, so fall back to flatbed for those slots too.
                    yield FLATBED_VARIANT;
                }
                yield weightedSeededPick(config.seed(), i, nonFlatbed, weights, gateCtx);
            }
        };
    }

    /**
     * The pool without any portal template in it — see
     * {@link games.brennan.dungeontrain.portal.PortalCarriageBuilder#isPortalVariant}.
     */
    private static List<CarriageVariant> filterOutPortal(List<CarriageVariant> variants) {
        List<CarriageVariant> out = new ArrayList<>(variants.size());
        for (CarriageVariant v : variants) {
            if (games.brennan.dungeontrain.portal.PortalCarriageBuilder.isPortalVariant(v)) continue;
            // A Full shell is a whole group long; only FullCarriageSelection places one, over a run.
            if (sizeOf(v) == ContentsSize.FULL) continue;
            // A Half shell runs past its slot; only HalfCarriageSelection places one, as a pair.
            if (sizeOf(v) == ContentsSize.HALF) continue;
            out.add(v);
        }
        return out;
    }

    /** The pool without the black carriage, which only {@link BlackCarriagePlan} places. */
    private static List<CarriageVariant> filterOutBlack(List<CarriageVariant> variants) {
        List<CarriageVariant> out = new ArrayList<>(variants.size());
        for (CarriageVariant v : variants) {
            if (BlackCarriagePlan.VARIANT_ID.equals(v.id())) continue;
            out.add(v);
        }
        return out;
    }

    /**
     * The black carriage when {@link BlackCarriagePlan} puts one at index {@code i}, else null: also
     * null when no {@code black} template is registered, its weight is 0 (off), its gate excludes
     * {@code gateCtx}, or the Ender Chest room it carries ({@link BlackCarriagePlan#CONTENTS_ID}) can't
     * go here. A null sends the index to the ordinary draw, which never holds black.
     */
    private static CarriageVariant plannedBlack(int i, CarriageGenerationConfig config, CarriageWeights weights,
                                                GateContext gateCtx, LongPredicate portalGroups) {
        if (weights.weightFor(BlackCarriagePlan.VARIANT_ID) <= 0) return null;
        CarriageVariant black = CarriageVariantRegistry.find(BlackCarriagePlan.VARIANT_ID).orElse(null);
        if (black == null) return null;
        if (gateCtx != null && !gateCtx.allows(weights.gateFor(BlackCarriagePlan.VARIANT_ID))) return null;
        if (!enderRoomFits(gateCtx)) return null;
        if (!BlackCarriagePlan.isBlack(config.seed(), i, config.groupSize(), portalGroups)) return null;
        return black;
    }

    /** Whether the Ender Chest room exists and its own contents gate lets it stand at {@code gateCtx}. */
    static boolean enderRoomFits(GateContext gateCtx) {
        if (CarriageContentsRegistry.find(BlackCarriagePlan.CONTENTS_ID).isEmpty()) return false;
        return gateCtx == null
            || gateCtx.allows(CarriageContentsWeights.current().gateFor(BlackCarriagePlan.CONTENTS_ID));
    }

    private static List<CarriageVariant> filterOutFlatbed(List<CarriageVariant> variants) {
        List<CarriageVariant> out = new ArrayList<>(variants.size());
        for (CarriageVariant v : variants) {
            if (isAnyFlatbed(v)) continue;
            out.add(v);
        }
        return out;
    }

    /**
     * True for the full flatbed — the only floor-only carriage variant
     * after the Gate B.2 pad refactor (half-flatbeds are no longer
     * carriage variants; they're placed directly as sub-level boundary
     * pads via {@link #placeHalfFlatbedPad}). Kept as
     * {@code isAnyFlatbed} for caller-API stability.
     */
    static boolean isAnyFlatbed(CarriageVariant v) {
        // A flatbed variant (the flatbed pool) is as much a flatbed as the built-in: pads only.
        if (ShellPool.poolOf(v.id()) == ShellPool.FLATBED) return true;
        if (!(v instanceof CarriageVariant.Builtin b)) return false;
        return b.type() == CarriageType.FLATBED;
    }

    /**
     * Deterministic {@code [0, bound)} pick from {@code (seed, index)}. Mixes
     * the index through the 64-bit golden-ratio constant before seeding
     * {@code Random} so adjacent indices don't produce correlated outputs —
     * fresh {@code Random} per call is cheap (HotSpot allocates and inlines
     * away) and keeps the helper pure.
     */
    private static int seededPick(long seed, int index, int bound) {
        long mixed = seed ^ ((long) index * 0x9E3779B97F4A7C15L);
        return new Random(mixed).nextInt(bound);
    }

    /**
     * Weighted counterpart to {@link #seededPick}. Returns a variant from
     * {@code pool} with probability proportional to its weight as reported by
     * {@code weights}. Same {@code (seed, index)} mixing as the uniform pick,
     * so swapping in a {@link CarriageWeights#EMPTY} / all-default map
     * reproduces the uniform distribution exactly.
     *
     * <p>If every variant in the pool has weight 0 the function falls back to
     * a uniform pick so the carriage placer never has to deal with a degenerate
     * empty pool. The fallback logs a warning once per server session via
     * {@link CarriagePlacer#warnAllZeroOnce}.</p>
     */
    /**
     * A seeded weighted draw from an arbitrary pool.
     *
     * <p>Public because the portal corridor's two kinds are drawn the same way, from the same
     * {@code templates/weights.json} numbers — see
     * {@code PortalCarriageSelection.corridorKindFor}. A second implementation there would let a
     * weight mean one thing for carriages and another for corridors.</p>
     */
    public static CarriageVariant weightedSeededPick(long seed, int index, List<CarriageVariant> pool, CarriageWeights weights) {
        return weightedSeededPick(seed, index, pool, weights, null);
    }

    private static CarriageVariant weightedSeededPick(long seed, int index, List<CarriageVariant> pool, CarriageWeights weights, GateContext gateCtx) {
        List<CarriageVariant> effective = gateFilter(pool, weights, gateCtx);
        int n = effective.size();
        int[] cumulative = new int[n];
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += weights.weightFor(effective.get(i).id());
            cumulative[i] = total;
        }
        long mixed = seed ^ ((long) index * 0x9E3779B97F4A7C15L);
        Random rng = new Random(mixed);
        if (total <= 0) {
            warnAllZeroOnce();
            return effective.get(rng.nextInt(n));
        }
        int r = rng.nextInt(total);
        for (int i = 0; i < n; i++) {
            if (r < cumulative[i]) return effective.get(i);
        }
        // Unreachable: r < total and cumulative[n-1] == total. Defensive tail.
        return effective.get(n - 1);
    }

    /**
     * Drop variants whose per-template gate excludes {@code gateCtx}'s Diff-Level / phase. A
     * {@code null} context (editor preview / tests) or a fully-default gate set leaves the pool
     * unchanged, so the pre-feature pick is reproduced bit-for-bit. If gating empties the pool it
     * relaxes to a <em>level-only</em> pool (same Diff-Level tier, any phase) so the carriage stays
     * themed to the correct stage instead of collapsing to all stages for a phase no stage covers;
     * only if that is also empty does it return the full ungated pool (the slot must never be left
     * unfillable). Each fallback tier is warned once per server session.
     */
    private static List<CarriageVariant> gateFilter(List<CarriageVariant> pool, CarriageWeights weights, GateContext gateCtx) {
        if (gateCtx == null) return pool;
        List<CarriageVariant> gated = new ArrayList<>(pool.size());
        for (CarriageVariant v : pool) {
            if (gateCtx.allows(weights.gateFor(v.id()))) gated.add(v);
        }
        if (!gated.isEmpty()) return gated;

        // Phase gate emptied the pool — relax to the level-appropriate stage (any phase) before
        // falling all the way back to the whole pool.
        List<CarriageVariant> levelOnly = new ArrayList<>(pool.size());
        for (CarriageVariant v : pool) {
            if (gateCtx.levelAllows(weights.gateFor(v.id()))) levelOnly.add(v);
        }
        if (!levelOnly.isEmpty()) {
            warnGateEmptyOnce();
            return levelOnly;
        }
        warnGateEmptyAllStagesOnce();
        // Last resort keeps the date gate: never an out-of-season carriage.
        return GateContext.withoutOutOfSeason(pool, v -> weights.gateFor(v.id()));
    }

    /** Throttle for the all-zero-weights fallback warning — one log line per server session. */
    private static volatile boolean ALL_ZERO_WARNED = false;

    private static void warnAllZeroOnce() {
        if (ALL_ZERO_WARNED) return;
        ALL_ZERO_WARNED = true;
        LOGGER.warn("[DungeonTrain] Every variant in the random pool has weight 0 — falling back to uniform pick. Check weights.json.");
    }

    /** Throttle for the gate-emptied-pool fallback warning — one log line per server session. */
    private static volatile boolean GATE_EMPTY_WARNED = false;

    private static void warnGateEmptyOnce() {
        if (GATE_EMPTY_WARNED) return;
        GATE_EMPTY_WARNED = true;
        LOGGER.warn("[DungeonTrain] A carriage variant pool was emptied by the phase gate — falling back to the level-appropriate (any-phase) pool. Check the stages' phase coverage for this Diff-Level.");
    }

    /** Throttle for the last-resort all-stages fallback warning — one log line per server session. */
    private static volatile boolean GATE_EMPTY_ALL_STAGES_WARNED = false;

    private static void warnGateEmptyAllStagesOnce() {
        if (GATE_EMPTY_ALL_STAGES_WARNED) return;
        GATE_EMPTY_ALL_STAGES_WARNED = true;
        LOGGER.warn("[DungeonTrain] A carriage variant pool was emptied by the level + phase gates with no level-appropriate fallback — falling back to the full ungated pool (all stages). Check the templates' level bands and phases.");
    }

    /**
     * Erase a carriage footprint — set every block in the
     * {@code length × height × width} region at {@code origin} to air. Used
     * by the rolling-window manager to remove stale carriages from the
     * trailing end of the train.
     */
    public static void eraseAt(ServerLevel level, BlockPos origin, CarriageDims dims) {
        BlockState air = Blocks.AIR.defaultBlockState();
        // Guarded: clearing a cell at a time fires neighbour updates, and a photo frame or painting
        // whose wall goes first would break and drop its items before its own cells are reached.
        CarriageStampGuard.run(() -> {
            for (int dx = 0; dx < dims.length(); dx++) {
                for (int dz = 0; dz < dims.width(); dz++) {
                    for (int dy = 0; dy < dims.height(); dy++) {
                        level.setBlock(origin.offset(dx, dy, dz), air, 3);
                    }
                }
            }
        });
    }

    /**
     * Stamp a carriage-sized {@link StructureTemplate} at {@code origin}, choosing the write path the
     * same way every other carriage stamp does.
     *
     * <p>Exists so the hallway portal ({@code games.brennan.dungeontrain.portal}) can put an authored
     * corridor into both a carriage and its static twin without duplicating the relit /
     * section-local decision, which belongs here next to the reasons for it.</p>
     *
     * @param relight {@code true} for blocks nothing will lift into a Sable sub-level (an editor plot,
     *                or a portal twin standing in the world); {@code false} on the spawn path
     */
    public static void stampTemplateAt(ServerLevel level, BlockPos origin, StructureTemplate template,
                                       boolean relight) {
        stampTemplate(level, origin, template, null, relight, /*decorBox*/ null, TemplateDecor.Rule.CARRIAGE);
    }

    /**
     * {@link #stampTemplateAt} with a {@link StructureProcessor} in front of the write, so a caller
     * can drop cells it must not touch. Used by the portal room to stamp copies around the twin
     * corridors rather than through them.
     *
     * @param decorRule which entities the template's decoration pass puts back —
     *                  {@link TemplateDecor.Rule#ROOM} for a dimensional carriage, whose boats are
     *                  kept because the room never moves
     */
    public static void stampTemplateAt(ServerLevel level, BlockPos origin, StructureTemplate template,
                                       StructureProcessor processor, boolean relight,
                                       TemplateDecor.Rule decorRule) {
        stampTemplate(level, origin, template, processor, relight, /*decorBox*/ null, decorRule);
    }

    /**
     * {@link #stampTemplateAt} that also bounds where the template's decoration may land.
     *
     * <p>Only the portal room's resize path needs it, and for the same reason it needs
     * {@code clipTo}: a template saved at one size being stamped into a smaller box has to be cut off
     * at the box's edge. That processor cuts the blocks; {@code decorBox} cuts the pictures, which
     * would otherwise be hung in the plot next door.</p>
     */
    public static void stampTemplateAt(ServerLevel level, BlockPos origin, StructureTemplate template,
                                       StructureProcessor processor, boolean relight,
                                       BoundingBox decorBox, TemplateDecor.Rule decorRule) {
        stampTemplate(level, origin, template, processor, relight, decorBox, decorRule);
    }

    /**
     * {@link #stampTemplateAt} that leaves the entities {@code spared} accepts standing. For a room copy
     * beside another one: a boat is wider than the block it stands on, so one moored at the seam
     * overlaps this copy although it is the neighbour's.
     *
     * @param decorBox where the decoration may land, or null for no bound
     */
    public static void stampTemplateAt(ServerLevel level, BlockPos origin, StructureTemplate template,
                                       StructureProcessor processor, boolean relight,
                                       BoundingBox decorBox, TemplateDecor.Rule decorRule,
                                       java.util.function.Predicate<net.minecraft.world.entity.Entity> spared) {
        stampTemplate(level, origin, template, processor, relight, decorBox, decorRule, Mirror.NONE, spared);
    }

    /**
     * {@link #stampTemplateAt} mirrored: {@code mirror} is applied to the blocks and their decor
     * alike. {@link Mirror#FRONT_BACK} negates local X, so a caller stamping a template of length
     * {@code n} mirrored lands it over {@code [origin.x - n + 1, origin.x]} — pass the far corner as
     * {@code origin} to keep it where the unmirrored copy would stand (the flatbed pads do the same).
     */
    public static void stampTemplateMirroredAt(ServerLevel level, BlockPos origin, StructureTemplate template,
                                               Mirror mirror, boolean relight, TemplateDecor.Rule decorRule) {
        stampTemplate(level, origin, template, null, relight, null, decorRule, mirror, entity -> false);
    }

    private static void stampTemplate(ServerLevel level, BlockPos origin, StructureTemplate template,
                                      StructureProcessor processor, boolean relight,
                                      BoundingBox decorBox, TemplateDecor.Rule decorRule) {
        stampTemplate(level, origin, template, processor, relight, decorBox, decorRule, Mirror.NONE, entity -> false);
    }

    private static void stampTemplate(ServerLevel level, BlockPos origin, StructureTemplate template,
                                      StructureProcessor processor, boolean relight,
                                      BoundingBox decorBox, TemplateDecor.Rule decorRule, Mirror mirror,
                                      java.util.function.Predicate<net.minecraft.world.entity.Entity> spared) {
        StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true).setMirror(mirror);
        if (processor != null) settings.addProcessor(processor);
        if (relight) {
            stampTemplateRelit(level, origin, template, settings);
        } else {
            stampTemplateSectionLocal(level, origin, template, settings);
        }
        // The template's hung decoration — item frames and paintings, which are entities and so are
        // not written by any block pass. {@code relight} is exactly the right condition: it already
        // means "these blocks stay where they are put" (an editor plot, a portal twin, a portal room),
        // and a picture may only be hung where its wall will still be. A carriage on the spawn path
        // (relight=false) is lifted into a Sable sub-level the same tick, so its decor would be left
        // standing on the track — that one spawns deferred, at shipyard coords, from
        // {@link #applyContentsEntitiesAt}.
        if (relight) {
            StructurePlaceSettings decorSettings = new StructurePlaceSettings().setMirror(mirror);
            if (decorBox != null) decorSettings.setBoundingBox(decorBox);
            TemplateDecor.replace(level, origin, template, decorSettings, /*mark*/ null, decorRule, spared);
        }
    }

    /**
     * Lighting-free equivalent of {@link StructureTemplate#placeInWorld}. It still
     * <em>calls</em> {@code placeInWorld} — so palette selection, rotation, mirror,
     * block-entity handling, and any {@link StructureProcessor}s already on
     * {@code settings} (e.g. {@link PartRegionFilterProcessor}) apply byte-for-byte
     * as before — but appends a {@link SectionLocalStampProcessor} which writes each
     * final cell with a section-local write and returns {@code null}, so
     * {@code placeInWorld}'s own per-block flag-3 {@code setBlock} (the light-engine
     * + neighbour cascade + Sable physics mixin) is skipped entirely.
     *
     * <p>Why: a spawning carriage's blocks are placed in the world only to be lifted
     * into a Sable sub-level the same tick (which re-airs the source cells), so all
     * of that world-side write cost is discarded — it was ~58 % of a spawn tick (the
     * {@code place} phase, 49–184 ms/group). The capture processor is added LAST so
     * it sees each cell's post-{@code PartRegionFilterProcessor} state; block-entity
     * cells keep the BE-creating {@link SilentBlockOps#setBlockSilent(ServerLevel, BlockPos, BlockState, CompoundTag)}
     * path so their NBT round-trips for Sable to move.</p>
     */
    static void stampTemplateSectionLocal(ServerLevel level, BlockPos stampPos,
                                          StructureTemplate template, StructurePlaceSettings settings) {
        // Stage placeholders first — the block must be its real self before anything reads it.
        settings.addProcessor(new StagePlaceholderProcessor());
        // Dungeon Train flags roll into their banners (play-side only, scope-gated).
        settings.addProcessor(new FlagPlaceholderProcessor(level));
        // Then any stray variant placeholder goes to air — play-side only (scope-gated).
        settings.addProcessor(new VariantPlaceholderAirProcessor());
        // Before the capture processor, which returns null for every cell and so ends the chain.
        settings.addProcessor(new BakedItemStatsProcessor(level));
        settings.addProcessor(new SectionLocalStampProcessor(level));
        // Flags are moot — the capture processor drops every cell, so placeInWorld
        // places nothing itself; it only drives the palette/geometry/processor chain.
        template.placeInWorld(level, stampPos, stampPos, settings, level.getRandom(), CarriageStampGuard.STAMP_FLAGS);
    }

    /**
     * Relighting counterpart of {@link #stampTemplateSectionLocal} — the pre-#645 write path.
     * Uses vanilla {@code placeInWorld} so every cell goes through {@code LevelChunk.setBlockState}:
     * the light engine {@code checkBlock}, client sync, shape updates and block-entity creation all
     * run as before the perf change.
     *
     * <p>Flags are {@link CarriageStampGuard#STAMP_FLAGS} — never {@code UPDATE_ALL}; the Fast
     * Paintings rationale lives on that constant.</p>
     *
     * <p>Use this wherever the stamped blocks are <b>not</b> subsequently relit by a Sable
     * {@code assemble}: the in-game editor plots (permanent overworld blocks) and the post-assemble
     * carriage contents pass (written directly into the Sable plot's chunk at shipyard coords, which
     * the section-local raw write bypasses — see {@code CarriageContentsPlacer.stampTemplateBlocks}).
     * In the editor this hits the vanilla level light engine; at shipyard coords Sable's
     * {@code LevelChunkMixin} redirects {@code getLightEngine()} to the plot's own engine.</p>
     */
    static void stampTemplateRelit(ServerLevel level, BlockPos stampPos,
                                   StructureTemplate template, StructurePlaceSettings settings) {
        // The portal room's own path. Vanilla loads each block entity from the processed tag here, so
        // this is where a template that was saved holding impossible gear gets it rolled again.
        settings.addProcessor(new StagePlaceholderProcessor());
        settings.addProcessor(new FlagPlaceholderProcessor(level));
        settings.addProcessor(new VariantPlaceholderAirProcessor());
        // Forced Air becomes air here; placeInWorld writes the air (the section-local twin writes it itself).
        settings.addProcessor(new ForcedAirProcessor());
        settings.addProcessor(new BakedItemStatsProcessor(level));
        template.placeInWorld(level, stampPos, stampPos, settings, level.getRandom(), CarriageStampGuard.STAMP_FLAGS);
    }

    public static Set<BlockPos> collectFootprint(ServerLevel level, BlockPos origin, CarriageDims dims) {
        Set<BlockPos> placed = new HashSet<>();
        for (int dx = 0; dx < dims.length(); dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (!level.getBlockState(pos).isAir()) {
                        placed.add(pos.immutable());
                    }
                }
            }
        }
        return placed;
    }

    /**
     * True when the NBT template's recorded size matches the provided dims
     * (X=length, Y=height, Z=width per the {@code StructureTemplate} ordering).
     * Used by {@link CarriageTemplateStore} to reject stale templates saved
     * for a different world's dims.
     */
    public static boolean sizeMatches(Vec3i templateSize, CarriageDims dims) {
        return templateSize.getX() == dims.length()
                && templateSize.getY() == dims.height()
                && templateSize.getZ() == dims.width();
    }

    private static Set<BlockPos> legacyPlaceAt(ServerLevel level, BlockPos origin, CarriageType type, CarriageDims dims,
                                               boolean relight) {
        Set<BlockPos> placed = new HashSet<>();
        int doorZ = dims.width() / 2;

        for (int dx = 0; dx < dims.length(); dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    BlockState state = stateAt(dx, dy, dz, doorZ, type, dims);
                    if (state == null) continue;
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (relight) {
                        // Editor plot (no Sable lift): relight through the light engine (flag 3).
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                    } else {
                        // Section-local: ephemeral, lifted into a Sable sub-level this tick.
                        SilentBlockOps.setBlockSectionLocal(level, pos, state);
                    }
                    placed.add(pos.immutable());
                }
            }
        }
        return placed;
    }

    /**
     * Decide what block (if any) sits at carriage-local offset {@code (dx,dy,dz)}
     * for a given type + dims. Returns {@code null} for air — makes the
     * iteration loops skip without placing.
     *
     * <p>Package-private so {@link games.brennan.dungeontrain.train.CarriagePlacerTest}
     * can pin the perimeter/door/window geometry at non-default dims
     * (e.g. 5×5×5).</p>
     */
    static BlockState stateAt(int dx, int dy, int dz, int doorZ, CarriageType type, CarriageDims dims) {
        if (type == CarriageType.FLATBED) {
            if (dy == 0) return BlockStates.FLOOR;
            return null;
        }

        if (dy == 0) return BlockStates.FLOOR;
        if (dy == dims.height() - 1) {
            return BlockStates.GLASS_CEILING;
        }

        boolean onPerimeter = (dx == 0 || dx == dims.length() - 1 || dz == 0 || dz == dims.width() - 1);
        if (!onPerimeter) return null;

        boolean isEndWall = (dx == 0 || dx == dims.length() - 1);
        boolean isDoorGap = isEndWall && dz == doorZ && (dy == 1 || dy == 2);
        if (isDoorGap) return null;

        if (type == CarriageType.WINDOWED && dy == 2 && !isEndWall) {
            return BlockStates.WINDOW;
        }

        return BlockStates.WALL;
    }
}
