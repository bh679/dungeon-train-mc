package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.BlockVariantPrefabStore;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.ContainerContentsPlacement;
import games.brennan.dungeontrain.editor.ContainerContentsStore;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.track.variant.TrackKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

import java.util.List;
import java.util.Random;

/**
 * The one block most chunk dimension rooms hide ({@link PortalChunkHidingSpots} says where).
 *
 * <p>Planned with the sample's decoration, on the sampler thread; placed on the server thread once
 * the room's terrain, frame and doorways are all down, so none of them can cover it. What it is comes
 * from the block variant prefab {@link #PREFAB}, weights and loot included, so it is edited like any
 * other. Every roll is fixed by the world seed, the pair and the sample's roll.</p>
 */
final class PortalChunkHidden {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The block variant prefab the hidden block is drawn from. */
    static final String PREFAB = "chunk_hidden";

    /** The share of rooms that hide one. */
    static final double CHANCE = 0.8;

    private static final long SALT = 0x4869646465424CL;

    /** Keep the spot and the choice off the stream that decided whether to hide anything at all. */
    private static final int SPOT_SALT = 1;
    private static final int PICK_SALT = 2;

    /** Cells kept clear around each doorway, which is dug inward and has to stay walkable. */
    private static final int DOOR_DEPTH = 3;
    private static final int DOOR_SIDE = 1;
    private static final int DOOR_RISE = 3;

    /** What one room hides: its own seed, and the spots to try in order. */
    record Plan(long seed, List<PortalChunkHidingSpots.Spot> spots) {}

    private PortalChunkHidden() {}

    /** The seed every roll about {@code pairKey}'s hidden block is made from. */
    static long seedFor(long worldSeed, int pairKey, int roll) {
        return mix(mix(worldSeed ^ SALT, pairKey), roll);
    }

    /** A new seed from {@code seed} and {@code salt} whose draws have nothing to do with the old one's. */
    private static long mix(long seed, int salt) {
        long h = seed + (salt + 1L) * 0x9E3779B97F4A7C15L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 31);
    }

    /** Whether the room rolled on {@code seed} hides a block at all. */
    static boolean hides(long seed) {
        return new Random(seed).nextDouble() < CHANCE;
    }

    /** {@code decorated} with what it hides, or as it is when it hides nothing. Sampler thread. */
    static PortalChunkSlice plan(PortalChunkSlice decorated, PortalChunkSlice ground, List<BoundingBox> structures,
                                 long worldSeed, int pairKey, int roll) {
        long seed = seedFor(worldSeed, pairKey, roll);
        if (!hides(seed)) return decorated;
        try {
            List<PortalChunkHidingSpots.Spot> spots =
                PortalChunkHidingSpots.find(decorated, ground, structures, new Random(mix(seed, SPOT_SALT)));
            return spots.isEmpty() ? decorated : decorated.withHidden(new Plan(seed, spots));
        } catch (RuntimeException e) {
            // A modded block whose shape needs a real world must not cost the room its decoration.
            LOGGER.warn("[DungeonTrain] Chunk dimension pair {} hides nothing: its spots could not be read",
                pairKey, e);
            return decorated;
        }
    }

    /** The choice {@code seed} draws from {@code states}. */
    static VariantState pick(List<VariantState> states, long seed) {
        return states.get(CarriageVariantBlocks.pickIndexWeighted(BlockPos.ZERO, mix(seed, PICK_SALT), 0, states));
    }

    /**
     * Hide {@code slice}'s block in the finished room, at its first spot that is still as sampled.
     *
     * @param origin the room's own corner
     * @param shift  how many rows the sample sits below the room's box ({@code copyShift})
     * @param doors  the floor cell of each doorway, at the room's end face
     */
    static void place(ServerLevel level, PortalChunkSlice slice, int pairKey, String roomName, BlockPos origin,
                      Vec3i size, int shift, PortalCorridorMask mask, List<BlockPos> doors) {
        Plan plan = slice.hidden();
        if (plan == null) return;
        List<VariantState> states = BlockVariantPrefabStore.load(PREFAB).orElse(List.of());
        if (states.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Block variant prefab '{}' is missing or empty; nothing hidden", PREFAB);
            return;
        }
        VariantState picked = pick(states, plan.seed());
        if (picked.isMob() || CarriageVariantBlocks.isEmptyPlaceholder(picked.state())) return;
        for (PortalChunkHidingSpots.Spot spot : plan.spots()) {
            int x = slice.xOf(spot.index());
            int y = slice.yOf(spot.index());
            int z = slice.zOf(spot.index());
            BlockPos pos = origin.offset(x, y - shift, z);
            if (y - shift < 1 || y - shift > size.getY() - 2) continue;
            if (mask.covers(pos) || nearDoor(pos, doors) || !asSampled(level, slice, x, y, z, pos)) continue;
            if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty()) continue;
            BlockState state = fitted(level, pos, picked.state(), plan.seed());
            ContainerContentsPlacement.place(level, pos, state, picked.blockEntityNbt(),
                ContainerContentsStore.trackPlotKey(TrackKind.PORTAL_ROOM, roomName), new BlockPos(x, y, z),
                plan.seed(), pairKey, picked.linkedLootPrefabId());
            LOGGER.debug("[DungeonTrain] Chunk dimension pair {} ('{}') hid {} ({}) at {} in {}", pairKey, roomName,
                state, picked.linkedLootPrefabId(), pos, spot.place());
            return;
        }
        LOGGER.debug("[DungeonTrain] Chunk dimension pair {} ('{}') hid nothing: none of {} spot(s) was left as sampled",
            pairKey, roomName, plan.spots().size());
    }

    /** Whether the cell, the one it opens onto and the one it stands on are what the sample had there. */
    private static boolean asSampled(ServerLevel level, PortalChunkSlice slice, int x, int y, int z, BlockPos pos) {
        return level.getBlockState(pos) == slice.at(x, y, z)
            && PortalChunkHidingSpots.isOpen(level.getBlockState(pos.above()))
            && level.getBlockState(pos.below()) == slice.at(x, y - 1, z);
    }

    static boolean nearDoor(BlockPos pos, List<BlockPos> doors) {
        for (BlockPos door : doors) {
            if (Math.abs(pos.getX() - door.getX()) <= DOOR_DEPTH && Math.abs(pos.getZ() - door.getZ()) <= DOOR_SIDE
                    && Math.abs(pos.getY() - door.getY()) <= DOOR_RISE) return true;
        }
        return false;
    }

    /** {@code state} turned to face an open side where it has a front, and waterlogged under water. */
    private static BlockState fitted(ServerLevel level, BlockPos pos, BlockState state, long seed) {
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction facing = Direction.from2DDataValue((int) Math.floorMod(seed, 4L));
            for (int turn = 0; turn < 4 && !PortalChunkHidingSpots.isOpen(level.getBlockState(pos.relative(facing))); turn++) {
                facing = facing.getClockWise();
            }
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED,
                level.getBlockState(pos).is(Blocks.WATER) || level.getBlockState(pos.above()).is(Blocks.WATER));
        }
        return state;
    }
}
