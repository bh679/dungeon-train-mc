package games.brennan.dungeontrain.tunnel;

import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.GrowthPass;
import games.brennan.dungeontrain.editor.MultiBlockVariants;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.editor.TunnelTemplateStore;
import games.brennan.dungeontrain.ship.ShipFilterProcessor;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.track.TrackStageResolution;
import games.brennan.dungeontrain.template.TemplateGroup;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.template.TemplateKind;
import games.brennan.dungeontrain.template.TemplateType;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.FallingBlockAnchor;
import games.brennan.dungeontrain.worldgen.NetherFade;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Tunnel blueprint — a 10×14×13 (X×Y×Z) box covering one lamp-spaced section
 * of the auto-generated stone-brick tunnel. Two variants: {@link TunnelVariant#SECTION}
 * (uninterrupted tunnel interior, stamped end-to-end along a run) and
 * {@link TunnelVariant#PORTAL} (same footprint, with a pyramid facade at
 * {@code x = 0}; mirrored on +X for exit portals).
 *
 * <p>{@link #placeSectionAt(ServerLevel, BlockPos)} and
 * {@link #placePortalAt(ServerLevel, BlockPos, boolean)} first try the
 * NBT-backed template from {@link TunnelTemplateStore}; on miss they fall
 * back to {@link LegacyTunnelPaint#paintSection} / {@link LegacyTunnelPaint#paintPortal}
 * so the pre-refactor geometry still shows up when the player hasn't saved a
 * custom template.</p>
 */
public final class TunnelPlacer {

    public enum TunnelVariant implements TemplateType {
        SECTION,
        PORTAL;

        @Override
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.TUNNEL;
        }
    }

    /** X extent — aligns with {@code LAMP_SPACING} so stamps are lamp-station-aligned. */
    public static final int LENGTH = 10;

    /**
     * Y extent — from tunnel {@code floorY = bedY} up to the arched apex at
     * {@code apexY = ceilingY + ARCH_TIERS + 1 = bedY + 13}, inclusive → 14 rows.
     */
    public static final int HEIGHT = 14;

    /** Z extent — {@code wallMaxZ - wallMinZ + 1 = 13}. */
    public static final int WIDTH = 13;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    /** Inside the Nether crossfade every tunnel is this group's Overworld look… */
    public static final TemplateGroup FADE_BASE_GROUP = TemplateGroup.of("stone");
    /** …dithering into this group's Nether look. */
    public static final TemplateGroup FADE_NETHER_GROUP = TemplateGroup.of("blackstone");
    /** …or, in a Deeper Dark pass, this group's sculk look. */
    public static final TemplateGroup FADE_DEEPER_DARK_GROUP = TemplateGroup.of("sculk");

    /** The group a crossfade's base look is built from: {@link #FADE_BASE_GROUP}, or the Nether's arriving from one. */
    public static TemplateGroup fadeBaseGroup(TrainPhase basePhase) {
        return basePhase == TrainPhase.NETHER ? FADE_NETHER_GROUP : FADE_BASE_GROUP;
    }

    private TunnelPlacer() {}

    /**
     * Editor-facing — stamp the named section variant at {@code origin}
     * (skips registry weight pick). Falls back to procedural paint if the
     * named template is missing. Sidecar applied with
     * {@code tileIndex = origin.getX()} for runtime determinism.
     */
    public static void placeSectionNamed(ServerLevel level, BlockPos origin, String name) {
        // No growth: this stamp draws the editor / builder plot, which is captured back into the template.
        placeSectionNamed(level, origin, name, level.getSeed(), origin.getX(), false);
    }

    /**
     * {@link #placeSectionNamed(ServerLevel, BlockPos, String)} with its block variants rolled on
     * {@code (worldSeed, tileIndex)} — Test the Carriage for tracks, whose re-roll has to reach them.
     */
    public static void placeSectionNamed(ServerLevel level, BlockPos origin, String name,
                                         long worldSeed, int tileIndex) {
        placeSectionNamed(level, origin, name, worldSeed, tileIndex, true);
    }

    private static void placeSectionNamed(ServerLevel level, BlockPos origin, String name,
                                          long worldSeed, int tileIndex, boolean grow) {
        Optional<StructureTemplate> stored = TunnelTemplateStore.getFor(level, TunnelVariant.SECTION, name);
        CarriageStampGuard.run(() -> {
            if (stored.isPresent()) {
                // Editor plots (grow=false) keep their Track Stage blocks so a save keeps them; the
                // test scene (grow=true) shows them as the stage at that spot would.
                games.brennan.dungeontrain.template.TrackStage stageId = grow ? stageAt(level, tileIndex) : null;
                stampTemplate(level, origin, stored.get(), false, grow, stageId);
                applyTunnelSidecar(level, origin, false, TrackKind.TUNNEL_SECTION, name, worldSeed, tileIndex, grow,
                    stageId);
                return;
            }
            TunnelGeometry tg = LegacyTunnelPaint.geometryForPlot(origin);
            LegacyTunnelPaint.paintSection(level, origin.getX(), tg);
        });
    }

    /**
     * Editor-facing — stamp the named portal variant at {@code origin}
     * (skips registry weight pick). See {@link #placeSectionNamed} for
     * rationale.
     */
    public static void placePortalNamed(ServerLevel level, BlockPos origin, boolean mirrorX, String name) {
        // No growth — see placeSectionNamed.
        placePortalNamed(level, origin, mirrorX, name, level.getSeed(), origin.getX(), false);
    }

    /** {@link #placePortalNamed(ServerLevel, BlockPos, boolean, String)} with its variants rolled on {@code (worldSeed, tileIndex)}. */
    public static void placePortalNamed(ServerLevel level, BlockPos origin, boolean mirrorX, String name,
                                        long worldSeed, int tileIndex) {
        placePortalNamed(level, origin, mirrorX, name, worldSeed, tileIndex, true);
    }

    private static void placePortalNamed(ServerLevel level, BlockPos origin, boolean mirrorX, String name,
                                         long worldSeed, int tileIndex, boolean grow) {
        Optional<StructureTemplate> stored = TunnelTemplateStore.getFor(level, TunnelVariant.PORTAL, name);
        CarriageStampGuard.run(() -> {
            if (stored.isPresent()) {
                BlockPos stampOrigin = mirrorX ? origin.offset(LENGTH - 1, 0, 0) : origin;
                games.brennan.dungeontrain.template.TrackStage stageId = grow ? stageAt(level, tileIndex) : null;
                stampTemplate(level, stampOrigin, stored.get(), mirrorX, grow, stageId);
                applyTunnelSidecar(level, origin, mirrorX, TrackKind.TUNNEL_PORTAL, name, worldSeed, tileIndex, grow,
                    stageId);
                return;
            }
            TunnelGeometry tg = LegacyTunnelPaint.geometryForPlot(origin);
            LegacyTunnelPaint.paintPortal(level, origin.getX(), tg, mirrorX);
        });
    }

    /**
     * Worldgen-time tunnel section stamp. Mirrors {@link #placeSectionAt}
     * but reads/writes through {@link WorldGenLevel}. Returns {@code true}
     * if an NBT-backed stamp was placed; {@code false} if no template was
     * available (caller falls back to {@link LegacyTunnelPaint#paintSection}
     * which already runs in the worldgen path).
     *
     * <p>Skips the {@link Shipyards} check (no ships exist at chunkgen) and
     * the {@link ShipFilterProcessor} (same reason). Uses
     * {@link Block#UPDATE_CLIENTS} as the placement flag — neighbour-update
     * cascades are unsafe within the worldgen 3×3 decoration window.</p>
     */
    public static boolean placeSectionAtWorldgen(WorldGenLevel level, ServerLevel serverLevel, BlockPos origin,
                                                 @Nullable TemplateGroup group) {
        return CarriageStampGuard.call(() -> placeTunnelWorldgen(level, serverLevel, origin,
            TunnelVariant.SECTION, TrackKind.TUNNEL_SECTION, false, group));
    }

    /**
     * Worldgen-time tunnel portal stamp. Mirrors {@link #placePortalAt} but
     * reads/writes through {@link WorldGenLevel}. See
     * {@link #placeSectionAtWorldgen} for the rationale on skipped runtime-
     * only post-processing (shipyard guard, sidecar SilentBlockOps).
     *
     * <p>{@code group} is the tunnel's rolled template group ({@link TunnelRunGroups}); null draws
     * from every template, as before groups existed.</p>
     */
    public static boolean placePortalAtWorldgen(WorldGenLevel level, ServerLevel serverLevel, BlockPos origin,
                                                boolean mirrorX, @Nullable TemplateGroup group) {
        return CarriageStampGuard.call(() -> placeTunnelWorldgen(level, serverLevel, origin,
            TunnelVariant.PORTAL, TrackKind.TUNNEL_PORTAL, mirrorX, group));
    }

    /**
     * Shared worldgen stamp for both tunnel variants. Outside the Nether crossfade this is the
     * classic single-variant stamp (hard {@link TrainPhase} pick). <b>Inside</b> the crossfade it
     * composites the Overworld and Nether-dark variants <em>per block</em>: it stamps the Overworld
     * variant in full, then overlays the Nether variant through a {@link NetherFadeMaskProcessor}
     * (and a fade-gated sidecar) so each cell takes the Nether block only where
     * {@link NetherFade#selectsNether} is true — turning the tunnel Nether in the same clumps the
     * surrounding terrain turns netherrack. Both the OW and Nether names are picked deterministically
     * from this tile's seed with a phase-forced {@link GateContext}, so the blend is reproducible.
     * The crossfade is always {@link #FADE_BASE_GROUP} into {@link #FADE_NETHER_GROUP}, whatever
     * {@code group} the tunnel rolled (each pick falls back to its whole gated pool if its group has
     * no member for that phase); outside it the pick honours {@code group}.
     */
    private static boolean placeTunnelWorldgen(WorldGenLevel level, ServerLevel serverLevel, BlockPos origin,
                                               TunnelVariant variant, TrackKind kind, boolean mirrorX,
                                               @Nullable TemplateGroup group) {
        long worldSeed = serverLevel.getSeed();
        int tileIndex = origin.getX();
        int diffIndex = diffIndexForTile(serverLevel, tileIndex);
        ServerLevel overworld = serverLevel.getServer().overworld();
        BlockPos stampOrigin = mirrorX ? origin.offset(LENGTH - 1, 0, 0) : origin;
        GateContext baseCtx = GateContext.atWorldX(serverLevel, tileIndex);

        // Outside the crossfade: classic single-variant stamp (hard phase).
        if (!NetherFade.intersectsCrossfade(overworld, origin.getX(), origin.getX() + LENGTH - 1)) {
            String name = TrackVariantRegistry.pickName(kind, worldSeed, tileIndex, baseCtx, group);
            Optional<StructureTemplate> stored = TunnelTemplateStore.getFor(serverLevel, variant, name);
            if (stored.isEmpty()) return false;
            games.brennan.dungeontrain.template.TrackStage stageId = TrackStageResolution.stageAt(baseCtx);
            eraseInteriorAirspaceWorldgen(level, origin);
            stampTemplateWorldgen(level, stampOrigin, stored.get(), mirrorX, null, stageId);
            applyTunnelSidecarWorldgen(level, origin, mirrorX, kind, name, worldSeed, tileIndex, diffIndex,
                null, 0L, stageId);
            return true;
        }

        // Inside the crossfade: Overworld base, then a per-block-masked Nether overlay.
        TrainPhase basePhase = NetherFade.basePhaseAt(overworld, origin.getX());
        GateContext owCtx = new GateContext(baseCtx.level(), basePhase);
        String owName = TrackVariantRegistry.pickName(kind, worldSeed, tileIndex, owCtx, fadeBaseGroup(basePhase));
        Optional<StructureTemplate> owTemplate = TunnelTemplateStore.getFor(serverLevel, variant, owName);
        if (owTemplate.isEmpty()) return false;
        games.brennan.dungeontrain.template.TrackStage owStage = TrackStageResolution.stageAt(owCtx);
        eraseInteriorAirspaceWorldgen(level, origin);
        stampTemplateWorldgen(level, stampOrigin, owTemplate.get(), mirrorX, null, owStage);
        applyTunnelSidecarWorldgen(level, origin, mirrorX, kind, owName, worldSeed, tileIndex, diffIndex,
            null, 0L, owStage);

        long genSeed = DungeonTrainWorldData.get(overworld).getGenerationSeed();
        TrainPhase fadePhase = NetherFade.fadePhaseAt(overworld, origin.getX());
        GateContext ntCtx = new GateContext(baseCtx.level(), fadePhase);
        String netherName = TrackVariantRegistry.pickName(kind, worldSeed, tileIndex, ntCtx,
            fadePhase == TrainPhase.DEEPER_DARK ? FADE_DEEPER_DARK_GROUP : FADE_NETHER_GROUP);
        Optional<StructureTemplate> netherTemplate = TunnelTemplateStore.getFor(serverLevel, variant, netherName);
        if (netherTemplate.isPresent()) {
            games.brennan.dungeontrain.template.TrackStage ntStage = TrackStageResolution.stageAt(ntCtx);
            stampTemplateWorldgen(level, stampOrigin, netherTemplate.get(), mirrorX,
                new NetherFadeMaskProcessor(overworld, genSeed), ntStage);
            applyTunnelSidecarWorldgen(level, origin, mirrorX, kind, netherName, worldSeed, tileIndex, diffIndex,
                overworld, genSeed, ntStage);
        }
        return true;
    }


    /**
     * Worldgen stamp of a tunnel template, its Track Stage blocks resolved for {@code stageId}, with
     * an optional extra {@link StructureProcessor} — used to overlay the Nether-dark variant through
     * a {@link NetherFadeMaskProcessor} so only the fade-selected cells of the second stamp land,
     * leaving the Overworld stamp beneath everywhere else. Re-anchoring the footprint is idempotent,
     * so the masked overlay can run it again harmlessly.
     */
    private static void stampTemplateWorldgen(WorldGenLevel level, BlockPos origin,
                                              StructureTemplate template, boolean mirrorX,
                                              @Nullable StructureProcessor extraProcessor,
                                              @Nullable games.brennan.dungeontrain.template.TrackStage stageId) {
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setIgnoreEntities(true)
            // Honour the template's dry (waterlogged=false) state — never inherit terrain
            // water into the stamped stairs/slabs/walls/trapdoors. The default
            // APPLY_WATERLOGGING re-floods any waterloggable block placed into a cell that
            // still holds water, which waterlogs tunnel stairs wherever a column's worldgen
            // water-drain hasn't landed yet (band edges / cross-chunk decoration-order
            // races). The Nether band must stay bone-dry, so ignore existing fluids.
            .setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
        // No ShipFilterProcessor — no ships at chunkgen.
        if (extraProcessor != null) settings.addProcessor(extraProcessor);
        settings.addProcessor(TrackStageResolution.processor(stageId));
        if (mirrorX) settings.setMirror(Mirror.FRONT_BACK);
        // Position-pure random: only consumed for container LootTableSeeds (see StampRandom) —
        // the shared level random made twin same-seed runs roll different chest loot.
        template.placeInWorld(level, origin, origin, settings,
            games.brennan.dungeontrain.worldgen.StampRandom.at(level.getSeed(), origin),
            CarriageStampGuard.STAMP_FLAGS);
        // The template's item frames and paintings, which no block pass writes. Under the same
        // settings as the blocks, so a mirrored tunnel takes its pictures across with it.
        TemplateDecor.replace(level, origin, template, settings, null);
        anchorAboveFootprintWorldgen(level, origin);
    }

    /**
     * Force-clear the walkable airspace volume inside the {@link #LENGTH}×{@link #HEIGHT}×{@link #WIDTH}
     * tunnel footprint before stamping the NBT template. Defends against
     * vanilla nether features (basalt pillars, deltas) that occasionally
     * leave blocks inside the corridor airspace because of decoration-order
     * races at the worldgen 3×3 chunk window — once a basalt block lands at
     * an AIR-cell position, the template's air cell stamps the same air on
     * top, but if some path through {@link StructureTemplate#placeInWorld}
     * silently skips the write the basalt persists. Same pattern as
     * {@link games.brennan.dungeontrain.train.CarriagePartPlacer}'s pre-erase.
     *
     * <p>Volume cleared: {@code floorY+1..ceilingY} (9 rows, walking
     * airspace only) × {@code airMinZ..airMaxZ} (11 cols, open interior) ×
     * 10 cols (full {@link #LENGTH}). Skips rail cells at
     * {@code (railY, railZMin|railZMax)} — they're already placed by
     * {@code TrackGenerator} and the template will re-stamp them anyway.</p>
     *
     * <p>A second pass clears the <b>arched-roof interior</b> ({@code ceilingY+1 .. ceilingY+ARCH_TIERS},
     * z narrowing one block per tier) but ONLY of leaked <em>underground material</em>. A densely
     * pre-filled corridor — the Nether-transition mountains fill the lane solid so {@code track_bed}
     * qualifies it as a tunnel — leaves bulk terrain inside the arch that {@code placeInWorld} doesn't
     * reliably overwrite, which read as stone inside the tunnel. The stone-brick arch shell / stair
     * smoothers / apex cap and any (sea-)lanterns are NOT underground material, so they survive untouched.</p>
     *
     * <p>Crucially does NOT touch:
     * <ul>
     *   <li>The floor row at {@code floorY} — template re-stamps stone-brick floor.</li>
     *   <li>The stone-brick arch shell + stair smoothers + apex cap — preserved by the underground-material filter on the arch pass.</li>
     *   <li>The corner wedges (at apex Y, z OUTSIDE {@code airMinZ..airMaxZ}) — intentional STRUCTURE_VOID cells so overworld terrain blends naturally with the arch corners. Both passes stay within {@code airMinZ..airMaxZ} (the arch pass insets further per tier), so the wedges and the mountain beside the arch are never touched.</li>
     * </ul></p>
     *
     * <p>Uses {@code origin} (canonical, unshifted) — the airspace geometry
     * is invariant under mirror, so callers don't need to pass mirror state.
     * Skips the {@link Shipyards} guard (no ships at chunkgen).</p>
     */
    private static void eraseInteriorAirspaceWorldgen(WorldGenLevel level, BlockPos origin) {
        TunnelGeometry tg = LegacyTunnelPaint.geometryForPlot(origin);
        int floorY = tg.floorY();
        int ceilingY = tg.ceilingY();
        int airMinZ = tg.airMinZ();
        int airMaxZ = tg.airMaxZ();
        int railY = tg.railY();
        int railZMin = tg.railZMin();
        int railZMax = tg.railZMax();
        int originX = origin.getX();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < LENGTH; dx++) {
            int worldX = originX + dx;
            // Flat interior (floorY+1 .. ceilingY): clear everything (rails excepted).
            for (int y = floorY + 1; y <= ceilingY; y++) {
                for (int z = airMinZ; z <= airMaxZ; z++) {
                    if (y == railY && (z == railZMin || z == railZMax)) continue;
                    pos.set(worldX, y, z);
                    if (level.getBlockState(pos).isAir()) continue;
                    level.setBlock(pos, AIR, Block.UPDATE_CLIENTS);
                }
            }
            // Arched-roof interior (ceilingY+1 .. ceilingY+ARCH_TIERS): clear ONLY leaked underground
            // material — a pre-filled corridor (the Nether-transition mountains) leaves bulk terrain the
            // template doesn't reliably carve. The stone-brick shell / apex / lanterns aren't underground
            // material so they survive; the per-tier inset keeps the clear inside the arch (never the
            // corner wedges or the mountain beside it).
            for (int tier = 1; tier <= LegacyTunnelPaint.ARCH_TIERS; tier++) {
                int y = ceilingY + tier;
                int zLo = airMinZ + (tier - 1);
                int zHi = airMaxZ - (tier - 1);
                for (int z = zLo; z <= zHi; z++) {
                    pos.set(worldX, y, z);
                    if (!TunnelPalette.isUndergroundMaterial(level.getBlockState(pos))) continue;
                    level.setBlock(pos, AIR, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /**
     * The <b>carriage-equivalent</b> position index for the tunnel tile at world-X
     * {@code tileIndex} — {@code floorDiv(worldX, carriageLength)}, the same mapping
     * {@link games.brennan.dungeontrain.difficulty.DifficultyProgression#levelAtWorldX}
     * applies before taking a tier.
     *
     * <p>Tunnels key their deterministic rolls on the raw world-X (so neighbouring tiles
     * stay distinct), but loot <em>stat scaling</em> is defined in carriage units. Feeding
     * the raw world-X to the difficulty tier inflated tunnel-chest stats by roughly the
     * carriage length; this converts to the frame the tier expects. Resolves the carriage
     * length exactly as {@link games.brennan.dungeontrain.template.GateContext#atWorldX}
     * does.</p>
     */
    private static int diffIndexForTile(ServerLevel serverLevel, int tileIndex) {
        int carriageLength = DungeonTrainWorldData.get(
            serverLevel.getServer().overworld()).dims().length();
        return Math.floorDiv(tileIndex, Math.max(1, carriageLength));
    }

    /**
     * Worldgen variant of {@link #applyTunnelSidecar}. Writes through
     * {@link WorldGenLevel#setBlock} with {@link Block#UPDATE_CLIENTS}; no
     * {@link Shipyards} guard (no ships at chunkgen). Container/BE cells are
     * routed through
     * {@link games.brennan.dungeontrain.editor.ContainerContentsPlacement#placeWorldgen}
     * which rolls any linked loot pool and stamps the block-entity NBT onto the
     * freshly-placed BE (so worldgen tunnel chests populate, matching runtime).
     */
    /**
     * Worldgen sidecar pass, Track Stage blocks resolved for {@code stageId}. When {@code fadeOverworld != null} each sidecar cell is written
     * only where {@link NetherFade#selectsNether} is true — the masked Nether-variant overlay, so a
     * Nether sidecar block lands exactly where the Nether base block did (and the Overworld sidecar
     * survives elsewhere). Keeps the base stamp and the sidecar overlay in lock-step per cell.
     */
    private static void applyTunnelSidecarWorldgen(
        WorldGenLevel level, BlockPos origin, boolean mirrorX,
        TrackKind kind, String name, long worldSeed, int tileIndex, int diffIndex,
        @Nullable ServerLevel fadeOverworld, long genSeed, @Nullable games.brennan.dungeontrain.template.TrackStage stageId
    ) {
        VariantDoc sidecar = TrackVariantBlocks.loadFor(
            kind, name, new Vec3i(LENGTH, HEIGHT, WIDTH));
        if (sidecar.isEmpty()) return;
        GrowthPass.Target growTarget = GrowthPass.worldgen(level);
        java.util.function.Predicate<BlockPos> within = GrowthPass.inside(origin, LENGTH, HEIGHT, WIDTH);
        try (GrowthPass.Scope grown = GrowthPass.open();
             games.brennan.dungeontrain.editor.ConnectPass.Scope connects = games.brennan.dungeontrain.editor.ConnectPass.open();
             games.brennan.dungeontrain.editor.VariantConditions.Scope conds = games.brennan.dungeontrain.editor.VariantConditions.open(games.brennan.dungeontrain.editor.VariantConditions.stamped(level,
                 local -> new BlockPos(mirrorX ? origin.getX() + LENGTH - 1 - local.getX() : origin.getX() + local.getX(),
                     origin.getY() + local.getY(), origin.getZ() + local.getZ()),
                 new Vec3i(LENGTH, HEIGHT, WIDTH)))) {
            for (var entry : sidecar.entries()) {
                int lx = entry.localPos().getX();
                int ly = entry.localPos().getY();
                int lz = entry.localPos().getZ();
                int wx = mirrorX ? (origin.getX() + LENGTH - 1 - lx) : (origin.getX() + lx);
                int wy = origin.getY() + ly;
                int wz = origin.getZ() + lz;
                // Masked overlay: only write cells the per-block fade selects as Nether; the Overworld
                // stamp/sidecar already filled the rest.
                if (fadeOverworld != null
                    && !NetherFade.selectsNether(genSeed, wx, wy, wz, NetherFade.rampAt(fadeOverworld, wx))) {
                    continue;
                }
                BlockPos wpos = new BlockPos(wx, wy, wz);
                games.brennan.dungeontrain.editor.VariantState picked =
                    sidecar.resolve(entry.localPos(), worldSeed, tileIndex);
                if (picked == null) continue;
                if (picked.isMob()) {
                    games.brennan.dungeontrain.track.TrackVariantMobs.warnDropped(
                        "tunnel", entry.localPos(), picked.entityId());
                    level.setBlock(wpos, AIR, Block.UPDATE_CLIENTS);
                    continue;
                }
                // A two-space cell (door / bed / tall plant) writes both of its spaces.
                for (MultiBlockVariants.Write w : MultiBlockVariants.expand(entry.states(), sidecar.spanAt(entry.localPos()), picked,
                        entry.localPos(), worldSeed, tileIndex, games.brennan.dungeontrain.editor.VariantState::state)) {
                    BlockPos wWorld = tunnelWorldPos(origin, w.localPos(), mirrorX);
                    if (w.isAir()) {
                        level.setBlock(wWorld, AIR, Block.UPDATE_CLIENTS);
                        continue;
                    }
                    // Roll loot + stamp BE NBT through the WorldGenLevel so tunnel
                    // chests generated at chunkgen populate (and signs/banners keep
                    // their authored NBT), matching the runtime sidecar path.
                    BlockState placedState = TrackStageResolution.resolve(mirroredPair(w.state(), mirrorX), stageId);
                    games.brennan.dungeontrain.editor.ContainerContentsPlacement.placeWorldgen(
                        level, wWorld, placedState, w.entry().blockEntityNbt(),
                        "tunnel:" + kind.id() + ":" + name, w.localPos(), worldSeed, tileIndex,
                        diffIndex, w.entry().linkedLootPrefabId());
                    games.brennan.dungeontrain.editor.ConnectPass.note(level, wWorld, w.entry(), placedState);
                    GrowthPass.note(growTarget, wWorld, w.entry(), placedState, w.localPos(), worldSeed, tileIndex, within);
                }
            }
        }
    }

    /** Zero-out the 10×14×13 footprint at {@code origin}. Used by the editor. */
    public static void eraseAt(ServerLevel level, BlockPos origin) {
        for (int dx = 0; dx < LENGTH; dx++) {
            for (int dy = 0; dy < HEIGHT; dy++) {
                for (int dz = 0; dz < WIDTH; dz++) {
                    level.setBlock(origin.offset(dx, dy, dz), AIR, 3);
                }
            }
        }
        anchorAboveFootprint(level, origin);
    }

    /** The track stage Track Stage blocks resolve in at tunnel tile {@code tileIndex} (world X). */
    @Nullable
    private static games.brennan.dungeontrain.template.TrackStage stageAt(ServerLevel level, int tileIndex) {
        return TrackStageResolution.stageAt(GateContext.atWorldX(level, tileIndex));
    }

    private static void stampTemplate(ServerLevel level, BlockPos origin,
                                      StructureTemplate template, boolean mirrorX,
                                      boolean resolveStage, @Nullable games.brennan.dungeontrain.template.TrackStage stageId) {
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setIgnoreEntities(true)
            // Skip positions owned by a managed ship so a tunnel stamp that
            // lands in the chunk the train is currently in doesn't wipe
            // out carriage voxels with the template's interior-air cells.
            .addProcessor(ShipFilterProcessor.INSTANCE)
            // Keep the tunnel dry — don't inherit terrain water into waterloggable
            // blocks (mirrors the worldgen path; see stampTemplateWorldgen).
            .setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
        if (mirrorX) settings.setMirror(Mirror.FRONT_BACK);
        if (resolveStage) settings.addProcessor(TrackStageResolution.processor(stageId));
        template.placeInWorld(level, origin, origin, settings, level.getRandom(), CarriageStampGuard.STAMP_FLAGS);
        TemplateDecor.replace(level, origin, template, settings, null);
        anchorAboveFootprint(level, origin);
    }

    /**
     * Sidecar post-pass for a stamped tunnel template. Reads the
     * {@link TrackVariantBlocks} sidecar for {@code (kind, name)}, walks each
     * flagged template-local position, computes the world position
     * (accounting for {@code Mirror.FRONT_BACK} on portal exits), and
     * overwrites with the deterministic per-block pick.
     *
     * <p>{@code origin} is always the canonical-side origin
     * ({@code (worldX, floorY, wallMinZ)}); the portal's {@code mirrorX}
     * stamp uses a shifted stampOrigin internally but world positions
     * computed here are relative to the canonical origin so the same
     * sidecar entry maps to the same visible block on either side.</p>
     */
    private static void applyTunnelSidecar(
        ServerLevel level, BlockPos origin, boolean mirrorX,
        TrackKind kind, String name, long worldSeed, int tileIndex, boolean grow, @Nullable games.brennan.dungeontrain.template.TrackStage stageId
    ) {
        VariantDoc sidecar = TrackVariantBlocks.loadFor(
            kind, name, new Vec3i(LENGTH, HEIGHT, WIDTH));
        if (sidecar.isEmpty()) return;
        int diffIndex = diffIndexForTile(level, tileIndex);
        java.util.function.Predicate<BlockPos> within = GrowthPass.inside(origin, LENGTH, HEIGHT, WIDTH)
            .and(pos -> !Shipyards.of(level).isInShip(pos));
        try (GrowthPass.Scope grown = GrowthPass.open();
             games.brennan.dungeontrain.editor.ConnectPass.Scope connects = games.brennan.dungeontrain.editor.ConnectPass.open();
             games.brennan.dungeontrain.editor.VariantConditions.Scope conds = games.brennan.dungeontrain.editor.VariantConditions.open(games.brennan.dungeontrain.editor.VariantConditions.stamped(level,
                 local -> new BlockPos(mirrorX ? origin.getX() + LENGTH - 1 - local.getX() : origin.getX() + local.getX(),
                     origin.getY() + local.getY(), origin.getZ() + local.getZ()),
                 new Vec3i(LENGTH, HEIGHT, WIDTH)))) {
            for (var entry : sidecar.entries()) {
                int lx = entry.localPos().getX();
                int ly = entry.localPos().getY();
                int lz = entry.localPos().getZ();
                // FRONT_BACK negates X around the stamp origin (= origin + (LENGTH-1, 0, 0)),
                // so for the mirrored side world X = (origin.x + LENGTH - 1) - lx.
                // For the non-mirrored side world coords = origin + local.
                int wx = mirrorX ? (origin.getX() + LENGTH - 1 - lx) : (origin.getX() + lx);
                int wy = origin.getY() + ly;
                int wz = origin.getZ() + lz;
                BlockPos wpos = new BlockPos(wx, wy, wz);
                if (Shipyards.of(level).isInShip(wpos)) continue;
                games.brennan.dungeontrain.editor.VariantState picked =
                    sidecar.resolve(entry.localPos(), worldSeed, tileIndex);
                if (picked == null) continue;
                if (picked.isMob()) {
                    games.brennan.dungeontrain.track.TrackVariantMobs.warnDropped(
                        "tunnel-sidecar", entry.localPos(), picked.entityId());
                    SilentBlockOps.setBlockSilent(level, wpos, AIR);
                    continue;
                }
                // A two-space cell (door / bed / tall plant) writes both of its spaces.
                for (MultiBlockVariants.Write w : MultiBlockVariants.expand(entry.states(), sidecar.spanAt(entry.localPos()), picked,
                        entry.localPos(), worldSeed, tileIndex, games.brennan.dungeontrain.editor.VariantState::state)) {
                    BlockPos wWorld = tunnelWorldPos(origin, w.localPos(), mirrorX);
                    if (!wWorld.equals(wpos) && Shipyards.of(level).isInShip(wWorld)) continue;
                    if (w.isAir()) {
                        SilentBlockOps.setBlockSilent(level, wWorld, AIR);
                        continue;
                    }
                    // Route through ContainerContentsPlacement so a loot-linked
                    // chest rolls its pool into the BE NBT (mirrors CarriagePartPlacer).
                    // Non-container blocks fall through to a plain silent set.
                    BlockState placedState = mirroredPair(w.state(), mirrorX);
                    if (grow) placedState = TrackStageResolution.resolve(placedState, stageId);
                    games.brennan.dungeontrain.editor.ContainerContentsPlacement.place(
                        level, wWorld, placedState, w.entry().blockEntityNbt(),
                        "tunnel:" + kind.id() + ":" + name, w.localPos(), worldSeed, tileIndex,
                        diffIndex, w.entry().linkedLootPrefabId());
                    if (grow) {
                        games.brennan.dungeontrain.editor.ConnectPass.note(level, wWorld, w.entry(), placedState);
                        GrowthPass.note(level, wWorld, w.entry(), placedState, w.localPos(), worldSeed, tileIndex, within);
                    }
                }
            }
        }
    }

    /** World position of a sidecar-local cell — {@code FRONT_BACK} negates X on the mirrored side. */
    private static BlockPos tunnelWorldPos(BlockPos origin, BlockPos local, boolean mirrorX) {
        int wx = mirrorX ? (origin.getX() + LENGTH - 1 - local.getX()) : (origin.getX() + local.getX());
        return new BlockPos(wx, origin.getY() + local.getY(), origin.getZ() + local.getZ());
    }

    /**
     * Tunnel sidecar picks are placed as authored, but a horizontal two-space block (a bed) must
     * turn with the mirrored X or its head lands behind its foot. Single blocks keep today's
     * behaviour.
     */
    private static BlockState mirroredPair(BlockState state, boolean mirrorX) {
        return mirrorX && games.brennan.dungeontrain.editor.MultiBlockFootprint.isMultiSpace(state)
            ? state.mirror(Mirror.FRONT_BACK) : state;
    }

    /**
     * Anchor any falling block sitting on the {@link #LENGTH}×{@link #WIDTH}
     * footprint immediately above the stamped template. Prevents sand /
     * gravel resting on the apex roof from falling into the tunnel via a
     * persisted {@link net.minecraft.world.level.block.FallingBlock}
     * scheduled tick. Defensive — the apex stone-brick cap usually covers
     * this, but the corner wedges and any custom template gaps benefit
     * from the guarantee.
     */
    private static void anchorAboveFootprint(ServerLevel level, BlockPos origin) {
        int anchorY = origin.getY() + HEIGHT;
        for (int dx = 0; dx < LENGTH; dx++) {
            for (int dz = 0; dz < WIDTH; dz++) {
                FallingBlockAnchor.anchorAt(
                    level, new BlockPos(origin.getX() + dx, anchorY, origin.getZ() + dz));
            }
        }
    }

    /** Worldgen variant of {@link #anchorAboveFootprint}. */
    private static void anchorAboveFootprintWorldgen(WorldGenLevel level, BlockPos origin) {
        int anchorY = origin.getY() + HEIGHT;
        for (int dx = 0; dx < LENGTH; dx++) {
            for (int dz = 0; dz < WIDTH; dz++) {
                FallingBlockAnchor.anchorAtWorldgen(
                    level, new BlockPos(origin.getX() + dx, anchorY, origin.getZ() + dz));
            }
        }
    }
}
