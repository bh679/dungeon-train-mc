package games.brennan.dungeontrain.track;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.PaintingTransformProcessor;
import games.brennan.dungeontrain.editor.BlockVariantPlot;
import games.brennan.dungeontrain.editor.ContainerContentsPlacement;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.editor.GrowthPass;
import games.brennan.dungeontrain.editor.PillarTemplateStore;
import games.brennan.dungeontrain.editor.RotationApplier;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.tunnel.TunnelPlacer;
import games.brennan.dungeontrain.worldgen.StampRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.util.Optional;

/**
 * The platform at the track end of a staircase ({@link PillarAdjunct#STAIRS_PLATFORM}): the deck-level
 * top of a pillar staircase and the tunnel-level bottom of a down-stairs shaft.
 *
 * <p><b>Anchor contract</b> — the same for both stair types and for every size an author picks. One
 * <b>bedrock</b> block in the template marks the stairs' <em>centre top</em> cell: the middle of the
 * 3×3 stair column, on the deck row ({@code bedY + 2}). Worldgen puts that cell on the real stairs'
 * centre top and lays the rest of the template out around it, so where the platform sits relative to
 * the stairs is the author's choice. The marker itself is never placed. A template with no bedrock
 * anchors as the default does: centred on X (an even length leans {@code +X}), row 0 on the deck, and
 * local {@code z = 1}, so local {@code z = 0} is the corridor-side face.</p>
 *
 * <p>Template-local {@code +Z} always runs away from the line; on the {@code -Z} side the template is
 * mirrored so it still does. The platform is stamped <b>before</b> the staircase, so the stair column
 * always wins its own 3×3 and the platform frames it.</p>
 */
public final class StairsPlatformStamp {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The block an author places to mark the stairs' centre top. Also the editor's cage block. */
    public static final net.minecraft.world.level.block.Block MARKER = Blocks.BEDROCK;

    private StairsPlatformStamp() {}

    /** The anchor a template with no marker gets: centred on X, on the deck row, one in from the line. */
    public static BlockPos defaultAnchor(Vec3i size) {
        return new BlockPos((size.getX() - 1) / 2, 0, Math.min(1, size.getZ() - 1));
    }

    /** Template-local position of the template's bedrock marker, or {@link #defaultAnchor} without one. */
    public static BlockPos anchorOf(StructureTemplate template) {
        java.util.List<StructureTemplate.StructureBlockInfo> marks =
            template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), MARKER);
        return marks.isEmpty() ? defaultAnchor(template.getSize()) : marks.get(0).pos();
    }

    /**
     * World box of a platform of {@code size} whose template-local {@code anchor} lands on the stairs'
     * centre top at ({@code centerX}, {@code deckY}, {@code stairsCentreZ}), on the {@code -Z} side when
     * {@code flipped}. Pure — what the stamp, the usage index and the tests all read.
     */
    public static BoundingBox box(int centerX, int stairsCentreZ, int deckY, Vec3i size, BlockPos anchor,
                                  boolean flipped) {
        int minX = centerX - anchor.getX();
        int minY = deckY - anchor.getY();
        int z0 = worldZ(stairsCentreZ, anchor, 0, flipped);
        int z1 = worldZ(stairsCentreZ, anchor, size.getZ() - 1, flipped);
        return new BoundingBox(minX, minY, Math.min(z0, z1),
            minX + size.getX() - 1, minY + size.getY() - 1, Math.max(z0, z1));
    }

    /** World Z of template-local {@code lz}: away from the line, whichever side the platform is on. */
    static int worldZ(int stairsCentreZ, BlockPos anchor, int lz, boolean flipped) {
        int fromAnchor = lz - anchor.getZ();
        return flipped ? stairsCentreZ - fromAnchor : stairsCentreZ + fromAnchor;
    }

    /**
     * The part of {@code box} a platform may write: never inside the line's corridor (the train's path,
     * {@code corridorMinZ..corridorMaxZ}), and only inside {@code region} when one is given (a chunk's
     * own columns, for the cross-chunk repair). Null when nothing is left.
     */
    @javax.annotation.Nullable
    public static BoundingBox writable(BoundingBox box, int corridorMinZ, int corridorMaxZ, boolean flipped,
                                       @javax.annotation.Nullable BoundingBox region) {
        int minZ = box.minZ();
        int maxZ = box.maxZ();
        if (flipped) maxZ = Math.min(maxZ, corridorMinZ - 1);
        else minZ = Math.max(minZ, corridorMaxZ + 1);
        int minX = box.minX(), maxX = box.maxX(), minY = box.minY(), maxY = box.maxY();
        if (region != null) {
            minX = Math.max(minX, region.minX()); maxX = Math.min(maxX, region.maxX());
            minY = Math.max(minY, region.minY()); maxY = Math.min(maxY, region.maxY());
            minZ = Math.max(minZ, region.minZ()); maxZ = Math.min(maxZ, region.maxZ());
        }
        if (minX > maxX || minY > maxY || minZ > maxZ) return null;
        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Stamp the platform named {@code name}, optionally carving its box to air first (the down-stairs
     * case, where it sits in rock and the tunnel wall). Writes are kept out of the corridor
     * ({@link #writable}) and, when {@code region} is given, to that box. Returns the platform's whole
     * box, or empty when there is no template — the staircase still stands without one.
     */
    public static Optional<BoundingBox> stamp(
        WorldGenLevel level, ServerLevel serverLevel, String name,
        int centerX, int stairsCentreZ, int deckY, boolean flipped, boolean carve,
        int corridorMinZ, int corridorMaxZ, @javax.annotation.Nullable BoundingBox region,
        long worldSeed
    ) {
        Optional<StructureTemplate> templateOpt =
            PillarTemplateStore.getAdjunctFor(serverLevel, PillarAdjunct.STAIRS_PLATFORM, name);
        if (templateOpt.isEmpty()) {
            LOGGER.debug("[stairs.platform] centerX={} no template '{}' — staircase stands without one", centerX, name);
            return Optional.empty();
        }
        StructureTemplate template = templateOpt.get();
        Vec3i size = template.getSize();
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) {
            // The "nothing" variant (0×0×0): its weight is the chance a staircase gets no platform.
            return Optional.empty();
        }
        BlockPos anchor = anchorOf(template);
        BoundingBox box = box(centerX, stairsCentreZ, deckY, size, anchor, flipped);
        BoundingBox write = writable(box, corridorMinZ, corridorMaxZ, flipped, region);
        if (write == null) return Optional.of(box);
        // Never dig below the deck row: under a down-stairs platform is the tunnel's own floor.
        if (carve) carve(level, write, deckY, worldZ(stairsCentreZ, anchor, size.getZ() - 1, flipped));
        // The track band its Track Stage blocks resolve in: the staircase's own spot, as for the stairs.
        games.brennan.dungeontrain.template.TrackStage stage = TrackStageResolution.stageAt(
            games.brennan.dungeontrain.template.GateContext.atWorldX(serverLevel, centerX));

        // The world position of template-local (0, 0, 0). Mirror.LEFT_RIGHT negates local Z about the
        // stamp origin, so on the -Z side local z still runs away from the line — the same trick the
        // entrance and stairs use.
        BlockPos stampOrigin = new BlockPos(box.minX(), box.minY(), worldZ(stairsCentreZ, anchor, 0, flipped));
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setIgnoreEntities(true)
            .setBoundingBox(write)
            // The anchor marker is authoring data, never a block in the world.
            .addProcessor(new net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor(
                java.util.List.of(MARKER)))
            // Dry like the stairs — don't inherit terrain water into waterloggable blocks.
            .setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING)
            .addProcessor(TrackStageResolution.processor(stage));
        if (flipped) {
            settings.setMirror(Mirror.LEFT_RIGHT);
            settings.addProcessor(PaintingTransformProcessor.horizontal());
        }
        template.placeInWorld(level, stampOrigin, stampOrigin, settings,
            StampRandom.at(level.getSeed(), stampOrigin), CarriageStampGuard.STAMP_FLAGS);
        TemplateDecor.replace(level, stampOrigin, template, settings, null);
        // The Diff-Level at this spot: mob cells honour their difficulty bands, as carriage cells do.
        int tier = games.brennan.dungeontrain.template.GateContext.atWorldX(serverLevel, centerX).level();
        applySidecar(level, serverLevel, name, size, box, write, stairsCentreZ, anchor, flipped, worldSeed, centerX,
            stage, tier);
        LOGGER.debug("[stairs.platform] centerX={} placed '{}' size={} anchor={} flipped={} carve={} box=[{} {} {} .. {} {} {}]",
            centerX, name, size, anchor.toShortString(), flipped, carve,
            box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
        return Optional.of(box);
    }

    /**
     * The stairs chunk's stamp: everything the chunk may write (one chunk either side of it) now, and
     * the rest filed with {@link StairsPlatformPending} for the chunks it lands in. Returns the
     * platform's whole box, or empty for no platform (no template, or the "nothing" variant).
     */
    public static Optional<BoundingBox> stampFromStairsChunk(
        WorldGenLevel level, ServerLevel serverLevel, String name,
        int centerX, int stairsCentreZ, int deckY, boolean flipped, boolean carve,
        int corridorMinZ, int corridorMaxZ, ChunkPos stairsChunk, long worldSeed
    ) {
        BoundingBox window = new BoundingBox(stairsChunk.getMinBlockX() - 16, level.getMinBuildHeight(),
            stairsChunk.getMinBlockZ() - 16, stairsChunk.getMaxBlockX() + 16, level.getMaxBuildHeight() - 1,
            stairsChunk.getMaxBlockZ() + 16);
        Optional<BoundingBox> box = stamp(level, serverLevel, name, centerX, stairsCentreZ, deckY, flipped, carve,
            corridorMinZ, corridorMaxZ, window, worldSeed);
        if (box.isEmpty()) return box;
        BoundingBox all = writable(box.get(), corridorMinZ, corridorMaxZ, flipped, null);
        if (all == null) return box;
        java.util.List<Long> beyond = chunksBeyond(all, stairsChunk);
        StairsPlatformPending.file(serverLevel, new StairsPlatformPending.Job(name, centerX, stairsCentreZ, deckY,
            flipped, carve, corridorMinZ, corridorMaxZ), beyond);
        return box;
    }

    /** Chunks {@code box} covers that are more than one chunk from {@code stairsChunk}. */
    static java.util.List<Long> chunksBeyond(BoundingBox box, ChunkPos stairsChunk) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                if (Math.abs(cx - stairsChunk.x) <= 1 && Math.abs(cz - stairsChunk.z) <= 1) continue;
                out.add(ChunkPos.asLong(cx, cz));
            }
        }
        return out;
    }

    /**
     * Clear the platform's box to air, all but its outermost row ({@code farZ}): the rock (or the
     * tunnel wall, at the default depth) stays as the alcove's back wall, so a platform never opens
     * the tunnel onto bare rock faces it does not dress itself.
     */
    private static void carve(WorldGenLevel level, BoundingBox box, int floorY, int farZ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = Math.max(box.minY(), floorY); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    if (z == farZ) continue;
                    level.setBlock(pos.set(x, y, z), air, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /** The per-block variant picks, at the platform's own size — same pass as the stairs' and entrance's. */
    private static void applySidecar(
        WorldGenLevel level, ServerLevel serverLevel, String name, Vec3i size, BoundingBox box, BoundingBox write,
        int stairsCentreZ, BlockPos anchor, boolean flipped, long worldSeed, int centerX,
        games.brennan.dungeontrain.template.TrackStage stage, int tier
    ) {
        VariantDoc sidecar = TrackVariantBlocks.loadFor(TrackKind.ADJUNCT_STAIRS_PLATFORM, name, size);
        String plotKey = BlockVariantPlot.trackKey(TrackKind.ADJUNCT_STAIRS_PLATFORM, name);
        // Loot stats scale in carriage units, as a tunnel chest's at this spot does.
        int diffIndex = TunnelPlacer.diffIndexForTile(serverLevel, centerX);
        java.util.Set<BlockPos> variantCells = new java.util.HashSet<>();
        for (var entry : sidecar.entries()) variantCells.add(entry.localPos());
        if (!sidecar.isEmpty()) {
            placeVariants(level, serverLevel, name, size, box, write, stairsCentreZ, anchor, flipped, worldSeed,
                centerX, stage, tier, sidecar, plotKey, diffIndex);
        }
        rollBakedContainers(level, box, write, stairsCentreZ, anchor, flipped, worldSeed, centerX, plotKey,
            diffIndex, variantCells);
    }

    /** Lay the picked variants; containers among them roll their loot like a tunnel's. */
    private static void placeVariants(
        WorldGenLevel level, ServerLevel serverLevel, String name, Vec3i size, BoundingBox box, BoundingBox write,
        int stairsCentreZ, BlockPos anchor, boolean flipped, long worldSeed, int centerX,
        games.brennan.dungeontrain.template.TrackStage stage, int tier, VariantDoc sidecar, String plotKey,
        int diffIndex
    ) {
        GrowthPass.Target growTarget = GrowthPass.worldgen(level);
        try (GrowthPass.Scope grown = GrowthPass.open();
             games.brennan.dungeontrain.editor.ConnectPass.Scope connects =
                 games.brennan.dungeontrain.editor.ConnectPass.open()) {
            for (var entry : sidecar.entries()) {
                BlockPos local = entry.localPos();
                BlockPos wpos = new BlockPos(box.minX() + local.getX(), box.minY() + local.getY(),
                    worldZ(stairsCentreZ, anchor, local.getZ(), flipped));
                if (!write.isInside(wpos)) continue;
                VariantState picked = sidecar.resolve(local, worldSeed, centerX, tier);
                if (picked == null) {
                    // Every candidate was an out-of-band mob: the cell is left empty.
                    if (sidecar.resolve(local, worldSeed, centerX) != null) {
                        level.setBlock(wpos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                    continue;
                }
                if (picked.isMob()) {
                    // The cell is air; the mob joins once the chunk is live (worldgen can't add it here).
                    level.setBlock(wpos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    StairsPlatformMobs.queue(serverLevel, wpos, new StairsPlatformMobs.Entry(name,
                        local.getX(), local.getY(), local.getZ(), size.getX(), size.getY(), size.getZ(),
                        centerX, tier, worldSeed, StairsPlatformMobs.inTestScene()));
                    continue;
                }
                BlockState rotated = TrackStageResolution.resolve(
                    RotationApplier.apply(picked.state(), picked, local, worldSeed, centerX,
                        sidecar.lockIdAt(local), sidecar.rotationLockIdAt(local)), stage);
                // Rolls a container's pool (authored, linked prefab or block default) and keeps a
                // sign's or banner's authored NBT; any other block is a plain write.
                ContainerContentsPlacement.placeWorldgen(level, wpos, rotated, picked.blockEntityNbt(), plotKey,
                    local, worldSeed, centerX, diffIndex, picked.linkedLootPrefabId());
                // Fence / wall / pane rows join (Auto) or keep their picked arms (Lock) once all are in.
                games.brennan.dungeontrain.editor.ConnectPass.note(level, wpos, picked, rotated);
                GrowthPass.note(growTarget, wpos, picked, rotated, local, worldSeed, centerX, write::isInside);
            }
        }
    }

    /**
     * Containers the template bakes in with no variant over them: roll each still-empty one from the
     * plot's store pool, else its block default, the way a carriage's content pass does.
     */
    private static void rollBakedContainers(
        WorldGenLevel level, BoundingBox box, BoundingBox write, int stairsCentreZ, BlockPos anchor,
        boolean flipped, long worldSeed, int centerX, String plotKey, int diffIndex, java.util.Set<BlockPos> skip
    ) {
        BlockPos.MutableBlockPos wpos = new BlockPos.MutableBlockPos();
        for (int x = write.minX(); x <= write.maxX(); x++) {
            for (int y = write.minY(); y <= write.maxY(); y++) {
                for (int z = write.minZ(); z <= write.maxZ(); z++) {
                    BlockState state = level.getBlockState(wpos.set(x, y, z));
                    if (!state.hasBlockEntity() || !ContainerContentsRoller.isContainerState(state)) continue;
                    int fromCentre = z - stairsCentreZ;
                    BlockPos local = new BlockPos(x - box.minX(), y - box.minY(),
                        anchor.getZ() + (flipped ? -fromCentre : fromCentre));
                    if (skip.contains(local)) continue;
                    BlockEntity be = level.getBlockEntity(wpos);
                    if (be == null) continue;
                    CompoundTag base = be.saveWithFullMetadata(level.registryAccess());
                    if (base.contains("Items") || base.contains("LootTable")) continue;
                    CompoundTag rolled = ContainerContentsPlacement.rollForPlacement(level, state, base, plotKey,
                        local, worldSeed, centerX, diffIndex, null, null);
                    if (rolled == null || rolled == base) continue;
                    be.loadWithComponents(rolled, level.registryAccess());
                    be.setChanged();
                }
            }
        }
    }
}
