package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A live room's box in one world, and what the other world's numbers mean there. */
class PortalLiveFrameTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final Vec3i SIZE = new Vec3i(15, 7, 13);
    /** Two worlds whose rooms stand in different places, as they always will. */
    private static final PortalLiveFrame MINE = PortalLiveFrame.of(new BlockPos(1000, -40, 200), SIZE);
    private static final PortalLiveFrame THEIRS = PortalLiveFrame.of(new BlockPos(-52, 12, 7031), SIZE);

    @Test
    @DisplayName("A position goes to room-local and back unchanged")
    void localRoundTrip() {
        Vec3 world = new Vec3(1003.25, -39, 210.5);
        assertEquals(new Vec3(3.25, 1, 10.5), MINE.toLocal(world));
        assertEquals(world, MINE.toWorld(MINE.toLocal(world)));
        BlockPos cell = new BlockPos(1014, -34, 212);
        assertEquals(new BlockPos(14, 6, 12), MINE.toLocalCell(cell));
        assertEquals(cell, MINE.toWorldCell(MINE.toLocalCell(cell)));
    }

    @Test
    @DisplayName("What the other world sends lands turned about my room's centre")
    void remoteLands() {
        // They stand just inside their entry door; I see them just inside my exit door.
        Vec3 theirs = new Vec3(-52 + 0.5, 13, 7031 + 6.5);
        assertEquals(new Vec3(1000 + 14.5, -39, 200 + 6.5), MINE.remoteToWorld(THEIRS.toLocal(theirs)));
        assertEquals(new BlockPos(1014, -40, 212), MINE.remoteCellToWorld(new BlockPos(0, 0, 0)));
    }

    @Test
    @DisplayName("Sending there and back gives my own position again")
    void thereAndBack() {
        Vec3 mine = new Vec3(1004.75, -38.5, 203.125);
        Vec3 seenThere = THEIRS.remoteToWorld(MINE.toLocal(mine));
        assertEquals(mine, MINE.remoteToWorld(THEIRS.toLocal(seenThere)));
        BlockPos cell = new BlockPos(1002, -39, 211);
        BlockPos cellThere = THEIRS.remoteCellToWorld(MINE.toLocalCell(cell));
        assertEquals(cell, MINE.remoteCellToWorld(THEIRS.toLocalCell(cellThere)));
    }

    @Test
    @DisplayName("My entry door is the other world's exit door, cell for cell")
    void entryDoorIsTheirExitDoor() {
        List<BlockPos> mine = PortalRoomDoorCells.forRoom(MINE.origin(), SIZE);
        List<BlockPos> theirs = PortalRoomDoorCells.forRoom(THEIRS.origin(), SIZE);
        int perDoor = PortalRoomDoorCells.CELLS_PER_DOOR;
        assertEquals(PortalRoomDoorCells.CELLS_PER_ROOM, mine.size());
        for (int i = 0; i < perDoor; i++) {
            // Their entry cells, sent as their room-local, are my exit cells; and the other way.
            assertEquals(mine.get(perDoor + i), MINE.remoteCellToWorld(THEIRS.toLocalCell(theirs.get(i))));
            assertEquals(mine.get(i), MINE.remoteCellToWorld(THEIRS.toLocalCell(theirs.get(perDoor + i))));
        }
    }

    @Test
    @DisplayName("Doors moved off centre still meet when they are moved opposite ways")
    void offsetDoorsMeet() {
        List<BlockPos> mine = PortalRoomDoorCells.forRoom(MINE.origin(), SIZE, 2, 0, -2, 0);
        List<BlockPos> theirs = PortalRoomDoorCells.forRoom(THEIRS.origin(), SIZE, 2, 0, -2, 0);
        for (int i = 0; i < PortalRoomDoorCells.CELLS_PER_DOOR; i++) {
            assertEquals(mine.get(PortalRoomDoorCells.CELLS_PER_DOOR + i),
                MINE.remoteCellToWorld(THEIRS.toLocalCell(theirs.get(i))));
        }
    }

    @Test
    @DisplayName("The frame is read off a stamped pair's room box")
    void readsTheStructure() {
        CarriageDims dims = CarriageDims.DEFAULT;
        PortalStructure structure = new PortalStructure(new BlockPos(64, -50, 32), "meeting", SIZE);
        PortalCarriageLayout layout = new PortalCarriageLayout(
            PortalCorridorSize.corridorLength(dims, structure.kind()), dims.height(), dims.width());
        PortalLiveFrame frame = PortalLiveFrame.of(structure, dims, layout);
        assertEquals(structure.roomOrigin(dims, layout), frame.origin());
        assertEquals(new PortalLiveTurn(15, 13), frame.turn());
        // With equal hallways either side, the room's centre is the whole structure's centre.
        Vec3 centre = frame.toWorld(new Vec3(7.5, 0, 6.5));
        assertEquals(structure.origin().getX() + structure.spanX(dims) / 2.0, centre.x);
        assertEquals(structure.origin().getZ() + layout.doorZ() + 0.5, centre.z);
    }

    @Test
    @DisplayName("Yaw and velocity from the other world are turned")
    void yawAndVelocity() {
        assertEquals(-90f, PortalLiveFrame.remoteYaw(90f));
        assertEquals(new Vec3(-0.3, 0.42, 0.1), PortalLiveFrame.remoteVelocity(new Vec3(0.3, 0.42, -0.1)));
    }

    @Test
    @DisplayName("Block states turn half a circle, and back again")
    void statesTurn() {
        BlockState stairs = Blocks.SPRUCE_STAIRS.defaultBlockState()
            .setValue(StairBlock.FACING, Direction.NORTH).setValue(StairBlock.SHAPE, StairsShape.INNER_LEFT);
        assertEquals(stairs.setValue(StairBlock.FACING, Direction.SOUTH), PortalLiveFrame.turnState(stairs));

        BlockState door = Blocks.OAK_DOOR.defaultBlockState()
            .setValue(DoorBlock.FACING, Direction.EAST).setValue(DoorBlock.HINGE, DoorHingeSide.LEFT);
        assertEquals(door.setValue(DoorBlock.FACING, Direction.WEST), PortalLiveFrame.turnState(door));

        BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.WEST);
        assertEquals(torch.setValue(WallTorchBlock.FACING, Direction.EAST), PortalLiveFrame.turnState(torch));

        // A log lies along an axis, and an axis reads the same from both ends.
        BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        assertEquals(log, PortalLiveFrame.turnState(log));
        assertEquals(Blocks.STONE_BRICKS.defaultBlockState(),
            PortalLiveFrame.turnState(Blocks.STONE_BRICKS.defaultBlockState()));

        for (BlockState state : List.of(stairs, door, torch, log)) {
            assertEquals(state, PortalLiveFrame.turnState(PortalLiveFrame.turnState(state)));
        }
    }
}
