package games.brennan.dungeontrain.track;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.PaintingTransformProcessor;
import games.brennan.dungeontrain.editor.GrowthPass;
import games.brennan.dungeontrain.editor.PillarTemplateStore;
import games.brennan.dungeontrain.editor.RotationApplier;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.worldgen.StampRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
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
 * <p><b>Anchor contract</b> — the same for both stair types and for every size an author picks:</p>
 * <ul>
 *   <li><b>Z:</b> template-local {@code z = 0} is the <em>near</em> face, flush with the staircase's own
 *       corridor-side face; the platform grows away from the corridor. On the {@code -Z} side the
 *       template is mirrored so {@code z = 0} still faces the line.</li>
 *   <li><b>X:</b> centred on the stair column; an even length puts its extra block on {@code +X}.</li>
 *   <li><b>Y:</b> row 0 is the deck floor, {@code bedY + 2} — the staircase's landing row.</li>
 * </ul>
 *
 * <p>The platform is stamped <b>before</b> the staircase, so the stair column always wins its own
 * 3×3 and the platform frames it.</p>
 */
public final class StairsPlatformStamp {

    private static final Logger LOGGER = LogUtils.getLogger();

    private StairsPlatformStamp() {}

    /**
     * World box of a platform of {@code size} for a staircase centred on {@code centerX}, whose
     * corridor-side face is at {@code nearFaceZ}, floor at {@code floorY}, on the {@code -Z} side when
     * {@code flipped}. Pure — what the stamp, the usage index and the tests all read.
     */
    public static BoundingBox box(int centerX, int nearFaceZ, int floorY, Vec3i size, boolean flipped) {
        int minX = centerX - (size.getX() - 1) / 2;
        int maxX = minX + size.getX() - 1;
        int farZ = flipped ? nearFaceZ - (size.getZ() - 1) : nearFaceZ + (size.getZ() - 1);
        return new BoundingBox(minX, floorY, Math.min(nearFaceZ, farZ),
            maxX, floorY + size.getY() - 1, Math.max(nearFaceZ, farZ));
    }

    /** World Z of template-local {@code lz}: away from the near face, whichever side the platform is on. */
    static int worldZ(int nearFaceZ, int lz, boolean flipped) {
        return flipped ? nearFaceZ - lz : nearFaceZ + lz;
    }

    /**
     * Stamp the platform named {@code name}, optionally carving its box to air first (the down-stairs
     * case, where it sits in rock and the tunnel wall). Returns the box it filled, or empty when there
     * is no template — the staircase still stands without one.
     */
    public static Optional<BoundingBox> stamp(
        WorldGenLevel level, ServerLevel serverLevel, String name,
        int centerX, int nearFaceZ, int floorY, boolean flipped, boolean carve,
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
        BoundingBox box = box(centerX, nearFaceZ, floorY, size, flipped);
        if (carve) carve(level, box, flipped ? box.minZ() : box.maxZ());

        // Mirror.LEFT_RIGHT negates local Z about the stamp origin, so on the -Z side the origin is the
        // near face itself and local z runs towards -Z — the same trick the entrance and stairs use.
        BlockPos stampOrigin = new BlockPos(box.minX(), floorY, nearFaceZ);
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setIgnoreEntities(true)
            .setBoundingBox(box)
            // Dry like the stairs — don't inherit terrain water into waterloggable blocks.
            .setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING);
        if (flipped) {
            settings.setMirror(Mirror.LEFT_RIGHT);
            settings.addProcessor(PaintingTransformProcessor.horizontal());
        }
        template.placeInWorld(level, stampOrigin, stampOrigin, settings,
            StampRandom.at(level.getSeed(), stampOrigin), CarriageStampGuard.STAMP_FLAGS);
        TemplateDecor.replace(level, stampOrigin, template, settings, null);
        applySidecar(level, name, size, box, nearFaceZ, floorY, flipped, worldSeed, centerX);
        LOGGER.debug("[stairs.platform] centerX={} placed '{}' size={} flipped={} carve={}",
            centerX, name, size, flipped, carve);
        return Optional.of(box);
    }

    /**
     * Clear the platform's box to air, all but its outermost row ({@code farZ}): the rock (or the
     * tunnel wall, at the default depth) stays as the alcove's back wall, so a platform never opens
     * the tunnel onto bare rock faces it does not dress itself.
     */
    private static void carve(WorldGenLevel level, BoundingBox box, int farZ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    if (z == farZ) continue;
                    level.setBlock(pos.set(x, y, z), air, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /** The per-block variant picks, at the platform's own size — same pass as the stairs' and entrance's. */
    private static void applySidecar(
        WorldGenLevel level, String name, Vec3i size, BoundingBox box,
        int nearFaceZ, int floorY, boolean flipped, long worldSeed, int centerX
    ) {
        VariantDoc sidecar = TrackVariantBlocks.loadFor(TrackKind.ADJUNCT_STAIRS_PLATFORM, name, size);
        if (sidecar.isEmpty()) return;
        GrowthPass.Target growTarget = GrowthPass.worldgen(level);
        try (GrowthPass.Scope grown = GrowthPass.open()) {
            for (var entry : sidecar.entries()) {
                BlockPos local = entry.localPos();
                BlockPos wpos = new BlockPos(box.minX() + local.getX(), floorY + local.getY(),
                    worldZ(nearFaceZ, local.getZ(), flipped));
                VariantState picked = sidecar.resolve(local, worldSeed, centerX);
                if (picked == null) continue;
                if (picked.isMob()) {
                    TrackVariantMobs.warnDropped("stairs_platform", local, picked.entityId());
                    level.setBlock(wpos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    continue;
                }
                BlockState rotated = RotationApplier.apply(picked.state(), picked, local, worldSeed, centerX,
                    sidecar.lockIdAt(local), sidecar.rotationLockIdAt(local));
                level.setBlock(wpos, rotated, Block.UPDATE_CLIENTS);
                GrowthPass.note(growTarget, wpos, picked, rotated, local, worldSeed, centerX, box::isInside);
            }
        }
    }
}
