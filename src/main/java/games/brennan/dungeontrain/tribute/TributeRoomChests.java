package games.brennan.dungeontrain.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.portal.tribute.TributeRoomCamera;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitService;
import games.brennan.dungeontrain.portal.tribute.TributeRooms;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Makes sure a tribute room has its Dungeon Chest and its Tribute Chest, each time the room stands, as
 * {@code TributeTvButton} does the TV's button: a player's saved room is a copy from whenever it was
 * saved, so one from before either chest was in the template has to be given it here.
 *
 * <p>A chest already in the room, wherever it is, stays. A missing one goes in its place, the cell the
 * bundled template has it in, and a block already there is moved, with what it holds, to the nearest spot
 * that suits it ({@link TributeRoomSpot}, {@link TributeRoomBlockMove}). Rooms are stamped unrotated at
 * their origin, so template positions map one to one.</p>
 *
 * <p>The Dungeon Chest is only added where perks are on: elsewhere it doesn't open, and an Ender Chest
 * stands in for it ({@code block.dungeonchest.DungeonChestPerks}).</p>
 */
public final class TributeRoomChests {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** The arriving player's body: half its width, and its height. */
    private static final double HALF_WIDTH = 0.3;
    private static final double HEIGHT = 1.8;

    private final ServerLevel level;
    private final BoundingBox room;
    /** Each chest's place, and the state it stands there in. */
    private final Map<Block, Home> homes = new HashMap<>();

    private record Home(BlockPos pos, BlockState state) {}

    private TributeRoomChests(ServerLevel level, BoundingBox room, CarriageDims dims) {
        this.level = level;
        this.room = room;
        BlockPos origin = new BlockPos(room.minX(), room.minY(), room.minZ());
        PortalRoomTemplateStore.get(level, TributeRooms.TEMPLATE, dims).ifPresent(template -> {
            for (Block chest : List.of(ModBlocks.DUNGEON_CHEST.get(), ModBlocks.TRIBUTE_CHEST.get())) {
                template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), chest).stream().findFirst()
                    .ifPresent(info -> homes.put(chest, new Home(origin.offset(info.pos()), info.state())));
            }
        });
    }

    public static void ensure(ServerLevel level, BoundingBox room, CarriageDims dims) {
        TributeRoomChests chests = new TributeRoomChests(level, room, dims);
        Block dungeon = ModBlocks.DUNGEON_CHEST.get();
        Block tribute = ModBlocks.TRIBUTE_CHEST.get();
        if (!PerksGate.isOn()) {
            chests.ensure(tribute);
            return;
        }
        // One chest standing in the missing one's place goes to its own place, not just anywhere: take it
        // out and it is simply missing too. Neither holds anything itself.
        chests.vacate(dungeon, tribute);
        chests.vacate(tribute, dungeon);
        chests.ensure(dungeon);
        chests.ensure(tribute);
    }

    /** Take {@code other} out of the place of {@code chest} when the room has no {@code chest}. */
    private void vacate(Block chest, Block other) {
        Home home = homes.get(chest);
        if (home == null || !homes.containsKey(other) || !level.getBlockState(home.pos()).is(other) || has(chest)) return;
        level.removeBlockEntity(home.pos());
        level.setBlock(home.pos(), Blocks.AIR.defaultBlockState(), TributeRoomBlockMove.FLAGS);
    }

    private boolean has(Block chest) {
        return BlockPos.betweenClosedStream(room).anyMatch(pos -> level.getBlockState(pos).is(chest));
    }

    private void ensure(Block chest) {
        if (has(chest)) return;
        Home home = homes.get(chest);
        if (home == null) home = anywhere(chest); // an edited template without one
        if (home == null || !clear(home.pos())) {
            LOGGER.warn("[DungeonTrain] tribute room: no room for {} in {}", chest, room);
            return;
        }
        level.setBlock(home.pos(), home.state(), TributeRoomBlockMove.FLAGS);
        LOGGER.info("[DungeonTrain] tribute room: added {} at {}", chest, home.pos());
    }

    @Nullable
    private Home anywhere(Block chest) {
        BlockPos centre = new BlockPos(room.getCenter().getX(), room.minY() + 1, room.getCenter().getZ());
        return TributeRoomSpot.find(room, cells(chest.defaultBlockState()), centre, TributeRoomSpot.SINGLE)
            .map(pos -> new Home(pos, chest.defaultBlockState())).orElse(null);
    }

    /** Empty {@code pos} for a chest, moving what is there. False when there is nowhere for it to go. */
    private boolean clear(BlockPos pos) {
        BlockState there = level.getBlockState(pos);
        // Water moved would only run somewhere else; the chest takes its cell.
        if (there.isAir() || there.getBlock() instanceof LiquidBlock) return true;
        TributeRoomBlockMove move = TributeRoomBlockMove.of(level, pos);
        Optional<BlockPos> to = TributeRoomSpot.find(room, cells(move.state()), pos, move.shape());
        if (to.isEmpty()) return false;
        move.to(level, to.get());
        LOGGER.info("[DungeonTrain] tribute room: moved {} from {} to {}", there.getBlock(), pos, to.get());
        return true;
    }

    /** The room as {@code state}, looking for somewhere to go, sees it. */
    private TributeRoomSpot.Cells cells(BlockState state) {
        Set<BlockPos> places = new HashSet<>();
        Set<BlockPos> fronts = new HashSet<>();
        for (Home home : homes.values()) {
            places.add(home.pos());
            // At the chest and over it: the way to open one whose front is already built up.
            BlockPos front = home.pos().relative(home.state().getValue(BlockStateProperties.HORIZONTAL_FACING));
            fronts.addAll(List.of(front, front.above(), home.pos().above()));
        }
        AABB arrival = arrivalBody(TributeRoomVisitService.arrivalPose(level, room));
        return new TributeRoomSpot.Cells(
            pos -> level.getBlockState(pos).isAir(),
            pos -> level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP),
            pos -> state.canSurvive(level, pos),
            pos -> places.contains(pos) || arrival != null && arrival.intersects(new AABB(pos)),
            fronts::contains);
    }

    @Nullable
    private static AABB arrivalBody(@Nullable TributeRoomCamera.Pose pose) {
        return pose == null ? null : new AABB(pose.x() - HALF_WIDTH, pose.y(), pose.z() - HALF_WIDTH,
            pose.x() + HALF_WIDTH, pose.y() + HEIGHT, pose.z() + HALF_WIDTH);
    }
}
