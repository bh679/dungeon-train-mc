package games.brennan.dungeontrain.portal;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.StairsShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A room snapshot turned half a circle: cells, block states, block entities and entities. */
class PortalRoomTurnTest {

    private static final int L = 9;
    private static final int H = 6;
    private static final int W = 8;

    private static HolderGetter<Block> blocks;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        blocks = BuiltInRegistries.BLOCK.asLookup();
    }

    // ---- building snapshots ----

    private static CompoundTag snapshot(ListTag cells, ListTag ents) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", 2);
        tag.putInt("l", L);
        tag.putInt("h", H);
        tag.putInt("w", W);
        tag.put("cells", cells);
        if (ents != null) tag.put("ents", ents);
        return tag;
    }

    private static CompoundTag cell(int x, int y, int z, CompoundTag state, CompoundTag blockEntity) {
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{x, y, z}));
        cell.put("s", state);
        if (blockEntity != null) cell.put("b", blockEntity);
        return cell;
    }

    private static CompoundTag cell(int x, int y, int z, BlockState state) {
        return cell(x, y, z, NbtUtils.writeBlockState(state), null);
    }

    private static ListTag list(Tag... tags) {
        ListTag list = new ListTag();
        for (Tag tag : tags) list.add(tag);
        return list;
    }

    private static CompoundTag turn(CompoundTag snapshot) {
        return PortalRoomTurn.turn(snapshot, blocks);
    }

    private static BlockState turnedState(BlockState state) {
        CompoundTag out = turn(snapshot(list(cell(1, 1, 1, state)), null));
        return NbtUtils.readBlockState(blocks, out.getList("cells", Tag.TAG_COMPOUND).getCompound(0).getCompound("s"));
    }

    private static CompoundTag entity(String id, double x, double y, double z, float yaw, CompoundTag data) {
        CompoundTag entry = new CompoundTag();
        entry.putString("id", id);
        entry.put("p", list(DoubleTag.valueOf(x), DoubleTag.valueOf(y), DoubleTag.valueOf(z)));
        entry.putFloat("y", yaw);
        data.putString("id", id);
        if (!data.contains("Rotation")) data.put("Rotation", list(FloatTag.valueOf(yaw), FloatTag.valueOf(0f)));
        entry.put("n", data);
        return entry;
    }

    private static CompoundTag firstEntity(CompoundTag snapshot) {
        return snapshot.getList("ents", Tag.TAG_COMPOUND).getCompound(0);
    }

    // ---- cells ----

    @Test
    @DisplayName("A cell lands at the far corner's mirror of where it stood, its height kept")
    void cellsMove() {
        CompoundTag out = turn(snapshot(list(cell(0, 0, 0, Blocks.STONE.defaultBlockState()),
            cell(2, 4, 5, Blocks.DIRT.defaultBlockState())), null));
        ListTag cells = out.getList("cells", Tag.TAG_COMPOUND);
        assertEquals(List.of(L - 1, 0, W - 1), toList(cells.getCompound(0).getIntArray("p")));
        assertEquals(List.of(L - 3, 4, W - 6), toList(cells.getCompound(1).getIntArray("p")));
        assertEquals(L, out.getInt("l"));
        assertEquals(H, out.getInt("h"));
        assertEquals(W, out.getInt("w"));
    }

    private static List<Integer> toList(int[] p) {
        List<Integer> out = new ArrayList<>();
        for (int v : p) out.add(v);
        return out;
    }

    @Test
    @DisplayName("The snapshot handed in is not changed")
    void inputUntouched() {
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        CompoundTag in = snapshot(
            list(cell(1, 1, 1, NbtUtils.writeBlockState(Blocks.CHEST.defaultBlockState()), chest),
                cell(3, 1, 2, Blocks.OAK_STAIRS.defaultBlockState())),
            list(entity("minecraft:zombie", 2.5, 1, 3.5, 40f, new CompoundTag())));
        CompoundTag before = in.copy();
        CompoundTag out = turn(in);
        assertEquals(before, in);
        assertFalse(out == in);
    }

    // ---- block states ----

    @Test
    @DisplayName("Every block state turns as the game turns it, and turning twice gives it back")
    void everyVanillaState() {
        int facing = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            // Block paintings do not turn themselves; they are re-laid, and have their own test.
            if (PortalRoomTurn.PAINTING_BLOCKS.contains(BuiltInRegistries.BLOCK.getKey(block).toString())) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                BlockState once = turnedState(state);
                assertEquals(state.rotate(Rotation.CLOCKWISE_180), once, () -> "turn of " + state);
                assertEquals(state, turnedState(once), () -> "two turns of " + state);
                if (once != state) facing++;
            }
        }
        assertTrue(facing > 5000, "only " + facing + " states changed: the turn is not reaching facings");
    }

    @Test
    @DisplayName("Stairs, doors and beds face the other way and keep their shape, hinge and half")
    void stairsDoorsBeds() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.SHAPE, StairsShape.INNER_LEFT);
        assertEquals(stairs.setValue(StairBlock.FACING, Direction.WEST), turnedState(stairs));

        for (DoubleBlockHalf half : DoubleBlockHalf.values()) {
            BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT).setValue(DoorBlock.HALF, half)
                .setValue(DoorBlock.OPEN, true);
            assertEquals(door.setValue(DoorBlock.FACING, Direction.SOUTH), turnedState(door));
        }

        for (BedPart part : BedPart.values()) {
            BlockState bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST)
                .setValue(BedBlock.PART, part);
            assertEquals(bed.setValue(BedBlock.FACING, Direction.WEST), turnedState(bed));
        }
    }

    @Test
    @DisplayName("A double chest's halves swap places and stay one chest")
    void doubleChest() {
        // Facing north, the left half is the one to the east.
        BlockState left = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
            .setValue(ChestBlock.TYPE, ChestType.LEFT);
        BlockState right = left.setValue(ChestBlock.TYPE, ChestType.RIGHT);
        CompoundTag out = turn(snapshot(list(cell(4, 1, 2, left), cell(3, 1, 2, right)), null));
        ListTag cells = out.getList("cells", Tag.TAG_COMPOUND);
        // The left half is now to the west, which is where a south-facing chest's left half is.
        assertEquals(List.of(L - 5, 1, W - 3), toList(cells.getCompound(0).getIntArray("p")));
        assertEquals(left.setValue(ChestBlock.FACING, Direction.SOUTH),
            NbtUtils.readBlockState(blocks, cells.getCompound(0).getCompound("s")));
        assertEquals(List.of(L - 4, 1, W - 3), toList(cells.getCompound(1).getIntArray("p")));
        assertEquals(right.setValue(ChestBlock.FACING, Direction.SOUTH),
            NbtUtils.readBlockState(blocks, cells.getCompound(1).getCompound("s")));
    }

    @Test
    @DisplayName("Signs, banners and heads turn eight sixteenths; wall ones face the other way")
    void signsBannersHeads() {
        for (Block block : List.of(Blocks.OAK_SIGN, Blocks.WHITE_BANNER, Blocks.SKELETON_SKULL)) {
            BlockState state = block.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 3);
            assertEquals(state.setValue(BlockStateProperties.ROTATION_16, 11), turnedState(state));
        }
        BlockState ceiling = Blocks.OAK_HANGING_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 14);
        assertEquals(ceiling.setValue(BlockStateProperties.ROTATION_16, 6), turnedState(ceiling));
        for (Block block : List.of(Blocks.OAK_WALL_SIGN, Blocks.OAK_WALL_HANGING_SIGN, Blocks.WHITE_WALL_BANNER,
                Blocks.SKELETON_WALL_SKULL)) {
            BlockState state = block.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
            assertEquals(state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), turnedState(state));
        }
    }

    @Test
    @DisplayName("Pistons, rails and redstone parts turn")
    void pistonsRailsRedstone() {
        for (Block block : List.of(Blocks.PISTON, Blocks.STICKY_PISTON, Blocks.PISTON_HEAD, Blocks.MOVING_PISTON,
                Blocks.OBSERVER, Blocks.DISPENSER, Blocks.DROPPER)) {
            BlockState state = block.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH);
            assertEquals(state.setValue(BlockStateProperties.FACING, Direction.SOUTH), turnedState(state));
            BlockState up = state.setValue(BlockStateProperties.FACING, Direction.UP);
            assertEquals(up, turnedState(up));
        }
        for (Block block : List.of(Blocks.REPEATER, Blocks.COMPARATOR, Blocks.LEVER, Blocks.STONE_BUTTON,
                Blocks.REDSTONE_WALL_TORCH, Blocks.TRIPWIRE_HOOK)) {
            BlockState state = block.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
            assertEquals(state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), turnedState(state));
        }
        BlockState hopper = Blocks.HOPPER.defaultBlockState()
            .setValue(BlockStateProperties.FACING_HOPPER, Direction.WEST);
        assertEquals(hopper.setValue(BlockStateProperties.FACING_HOPPER, Direction.EAST), turnedState(hopper));

        BlockState curve = Blocks.RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE, RailShape.SOUTH_EAST);
        assertEquals(curve.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.NORTH_WEST), turnedState(curve));
        BlockState slope = Blocks.POWERED_RAIL.defaultBlockState()
            .setValue(BlockStateProperties.RAIL_SHAPE_STRAIGHT, RailShape.ASCENDING_EAST);
        assertEquals(slope.setValue(BlockStateProperties.RAIL_SHAPE_STRAIGHT, RailShape.ASCENDING_WEST),
            turnedState(slope));

        BlockState wire = Blocks.REDSTONE_WIRE.defaultBlockState()
            .setValue(BlockStateProperties.NORTH_REDSTONE,
                net.minecraft.world.level.block.state.properties.RedstoneSide.UP)
            .setValue(BlockStateProperties.EAST_REDSTONE,
                net.minecraft.world.level.block.state.properties.RedstoneSide.SIDE);
        BlockState turnedWire = turnedState(wire);
        assertEquals(net.minecraft.world.level.block.state.properties.RedstoneSide.UP,
            turnedWire.getValue(BlockStateProperties.SOUTH_REDSTONE));
        assertEquals(net.minecraft.world.level.block.state.properties.RedstoneSide.SIDE,
            turnedWire.getValue(BlockStateProperties.WEST_REDSTONE));
    }

    @Test
    @DisplayName("A block this game does not know keeps its state exactly")
    void unknownBlockKept() {
        CompoundTag state = new CompoundTag();
        state.putString("Name", "somemod:lamp");
        CompoundTag properties = new CompoundTag();
        properties.putString("facing", "north");
        state.put("Properties", properties);
        CompoundTag out = turn(snapshot(list(cell(1, 1, 1, state.copy(), null)), null));
        assertEquals(state, out.getList("cells", Tag.TAG_COMPOUND).getCompound(0).getCompound("s"));
    }

    // ---- block entities ----

    @Test
    @DisplayName("A block entity moves with its block and keeps its data")
    void blockEntityMoves() {
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.putString("LootTable", "minecraft:chests/simple_dungeon");
        CompoundTag out = turn(snapshot(list(
            cell(1, 1, 1, NbtUtils.writeBlockState(Blocks.CHEST.defaultBlockState()), chest.copy())), null));
        CompoundTag cell = out.getList("cells", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(List.of(L - 2, 1, W - 2), toList(cell.getIntArray("p")));
        assertEquals(chest, cell.getCompound("b"));
    }

    @Test
    @DisplayName("A piston mid-push has its direction and the block it carries turned")
    void movingPiston() {
        CompoundTag moving = new CompoundTag();
        moving.putString("id", "minecraft:piston");
        moving.put("blockState", NbtUtils.writeBlockState(
            Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH)));
        moving.putInt("facing", Direction.EAST.get3DDataValue());
        moving.putBoolean("extending", true);
        moving.putFloat("progress", 0.5f);
        CompoundTag in = snapshot(list(
            cell(2, 1, 2, NbtUtils.writeBlockState(Blocks.MOVING_PISTON.defaultBlockState()), moving)), null);
        CompoundTag once = turn(in);
        CompoundTag data = once.getList("cells", Tag.TAG_COMPOUND).getCompound(0).getCompound("b");
        assertEquals(Direction.WEST.get3DDataValue(), data.getInt("facing"));
        assertEquals(Direction.SOUTH, NbtUtils.readBlockState(blocks, data.getCompound("blockState"))
            .getValue(StairBlock.FACING));
        assertEquals(0.5f, data.getFloat("progress"));
        assertEquals(in, turn(once));
    }

    // ---- block paintings ----

    private static CompoundTag paintingCell(int x, int y, int z, String facing, int xOffset, int yOffset,
                                            boolean master) {
        CompoundTag state = new CompoundTag();
        state.putString("Name", "fastpaintings:painting");
        CompoundTag properties = new CompoundTag();
        properties.putString("facing", facing);
        properties.putString("x_offset", Integer.toString(xOffset));
        properties.putString("y_offset", Integer.toString(yOffset));
        state.put("Properties", properties);
        CompoundTag data = null;
        if (master) {
            data = new CompoundTag();
            data.putString("variant", "minecraft:wanderer");
        }
        return cell(x, y, z, state, data);
    }

    @Test
    @DisplayName("A block painting hangs on the wall now behind it, with one cell still holding the picture")
    void blockPainting() {
        // Two wide, two tall, on a wall across X.
        CompoundTag in = snapshot(list(
            paintingCell(3, 3, 1, "south", 0, 0, true), paintingCell(4, 3, 1, "south", 1, 0, false),
            paintingCell(3, 2, 1, "south", 0, 1, false), paintingCell(4, 2, 1, "south", 1, 1, false)), null);
        CompoundTag once = turn(in);
        ListTag cells = once.getList("cells", Tag.TAG_COMPOUND);
        // What Fast Paintings itself asks of every cell: the cell holding the picture is the one
        // y_offset up and x_offset along the facing's clockwise side (its getMasterPos).
        int[] master = null;
        for (int i = 0; i < cells.size(); i++) {
            CompoundTag cell = cells.getCompound(i);
            if (!cell.contains("b")) continue;
            master = cell.getIntArray("p");
            assertEquals("minecraft:wanderer", cell.getCompound("b").getString("variant"));
        }
        assertEquals(List.of(L - 4, 3, W - 2), toList(master));
        for (int i = 0; i < cells.size(); i++) {
            CompoundTag cell = cells.getCompound(i);
            CompoundTag properties = cell.getCompound("s").getCompound("Properties");
            assertEquals("north", properties.getString("facing"));
            Direction along = Direction.NORTH.getClockWise();
            int x = Integer.parseInt(properties.getString("x_offset"));
            int y = Integer.parseInt(properties.getString("y_offset"));
            int[] p = cell.getIntArray("p");
            assertEquals(toList(master), List.of(p[0] + along.getStepX() * x, p[1] + y, p[2] + along.getStepZ() * x));
        }
        assertEquals(in, turn(once));
        // And it agrees with the layout a mirrored stamp is re-laid by.
        List<games.brennan.dungeontrain.compat.PaintingBlockLayout.Cell> moved = new ArrayList<>();
        ListTag was = in.getList("cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < was.size(); i++) {
            CompoundTag properties = was.getCompound(i).getCompound("s").getCompound("Properties");
            int[] p = cells.getCompound(i).getIntArray("p");
            moved.add(new games.brennan.dungeontrain.compat.PaintingBlockLayout.Cell(
                new net.minecraft.core.BlockPos(p[0], p[1], p[2]), Direction.SOUTH,
                Integer.parseInt(properties.getString("x_offset")), Integer.parseInt(properties.getString("y_offset")),
                was.getCompound(i).contains("b") ? "picture" : null));
        }
        List<games.brennan.dungeontrain.compat.PaintingBlockLayout.Cell> relaid =
            games.brennan.dungeontrain.compat.PaintingBlockLayout.relayout(moved,
                net.minecraft.world.level.block.Mirror.NONE, Rotation.CLOCKWISE_180, false);
        for (int i = 0; i < relaid.size(); i++) {
            CompoundTag properties = cells.getCompound(i).getCompound("s").getCompound("Properties");
            assertEquals(relaid.get(i).facing().getSerializedName(), properties.getString("facing"));
            assertEquals(relaid.get(i).xOffset(), Integer.parseInt(properties.getString("x_offset")));
            assertEquals(relaid.get(i).yOffset(), Integer.parseInt(properties.getString("y_offset")));
            assertEquals(relaid.get(i).master(), cells.getCompound(i).contains("b"));
        }
    }

    // ---- entities ----

    @Test
    @DisplayName("An entity crosses the room and faces the other way")
    void entityMovesAndTurns() {
        CompoundTag in = snapshot(new ListTag(),
            list(entity("minecraft:armor_stand", 2.5, 1.0, 3.25, 30f, new CompoundTag())));
        CompoundTag out = firstEntity(turn(in));
        ListTag p = out.getList("p", Tag.TAG_DOUBLE);
        assertEquals(L - 2.5, p.getDouble(0));
        assertEquals(1.0, p.getDouble(1));
        assertEquals(W - 3.25, p.getDouble(2));
        assertEquals(-150f, out.getFloat("y"));
        assertEquals(-150f, out.getCompound("n").getList("Rotation", Tag.TAG_FLOAT).getFloat(0));
        assertEquals(in, turn(turn(in)));
    }

    @Test
    @DisplayName("An item frame on a wall hangs on the opposite wall; one lying flat turns what it shows")
    void itemFrames() {
        for (Direction wall : Direction.Plane.HORIZONTAL) {
            CompoundTag data = new CompoundTag();
            data.putByte("Facing", (byte) wall.get3DDataValue());
            data.putByte("ItemRotation", (byte) 3);
            CompoundTag in = snapshot(new ListTag(), list(entity("minecraft:item_frame", 1.5, 2.5, 1.03125, 0f, data)));
            CompoundTag out = firstEntity(turn(in)).getCompound("n");
            assertEquals(wall.getOpposite().get3DDataValue(), out.getByte("Facing"));
            assertEquals(3, out.getByte("ItemRotation"));
            assertEquals(in, turn(turn(in)));
        }
        for (Direction flat : List.of(Direction.UP, Direction.DOWN)) {
            CompoundTag data = new CompoundTag();
            data.putByte("Facing", (byte) flat.get3DDataValue());
            data.putByte("ItemRotation", (byte) 1);
            CompoundTag item = new CompoundTag();
            item.putString("id", "minecraft:compass");
            data.put("Item", item);
            CompoundTag in = snapshot(new ListTag(),
                list(entity("minecraft:glow_item_frame", 1.5, 1.03125, 1.5, 0f, data)));
            CompoundTag out = firstEntity(turn(in)).getCompound("n");
            assertEquals(flat.get3DDataValue(), out.getByte("Facing"));
            assertEquals(5, out.getByte("ItemRotation"));
            assertEquals(in, turn(turn(in)));
        }
    }

    @Test
    @DisplayName("A map lying flat turns two of its four steps")
    void flatMap() {
        for (int steps = 0; steps < 8; steps++) {
            int once = PortalRoomTurnEntities.turnShown(steps, true);
            assertEquals((steps + 2) % 4, once % 4);
            assertEquals(steps, PortalRoomTurnEntities.turnShown(once, true));
            assertEquals(steps, PortalRoomTurnEntities.turnShown(PortalRoomTurnEntities.turnShown(steps, false), false));
        }
    }

    @Test
    @DisplayName("A painting and a shulker keep hold of the face now behind them")
    void paintingAndShulker() {
        for (Direction wall : Direction.Plane.HORIZONTAL) {
            CompoundTag painting = new CompoundTag();
            painting.putByte("facing", (byte) wall.get2DDataValue());
            CompoundTag in = snapshot(new ListTag(), list(entity("minecraft:painting", 2, 2, 1.03125, 0f, painting)));
            assertEquals(wall.getOpposite().get2DDataValue(), firstEntity(turn(in)).getCompound("n").getByte("facing"));
            assertEquals(in, turn(turn(in)));

            CompoundTag shulker = new CompoundTag();
            shulker.putByte("AttachFace", (byte) wall.get3DDataValue());
            CompoundTag held = snapshot(new ListTag(), list(entity("minecraft:shulker", 2.5, 2, 1.5, 0f, shulker)));
            assertEquals(wall.getOpposite().get3DDataValue(),
                firstEntity(turn(held)).getCompound("n").getByte("AttachFace"));
        }
        CompoundTag floor = new CompoundTag();
        floor.putByte("AttachFace", (byte) Direction.DOWN.get3DDataValue());
        CompoundTag in = snapshot(new ListTag(), list(entity("minecraft:shulker", 2.5, 1, 1.5, 0f, floor)));
        assertEquals(Direction.DOWN.get3DDataValue(), firstEntity(turn(in)).getCompound("n").getByte("AttachFace"));
    }

    @Test
    @DisplayName("A boat keeps its riders, turned with it")
    void boatWithRiders() {
        CompoundTag rider = new CompoundTag();
        rider.putString("id", "minecraft:villager");
        rider.put("Rotation", list(FloatTag.valueOf(90f), FloatTag.valueOf(10f)));
        CompoundTag framed = new CompoundTag();
        framed.putString("id", "minecraft:item_frame");
        framed.putByte("Facing", (byte) Direction.EAST.get3DDataValue());
        CompoundTag boat = new CompoundTag();
        boat.put("Passengers", list(rider, framed));
        CompoundTag in = snapshot(new ListTag(), list(entity("minecraft:oak_boat", 4.5, 1, 4.5, 90f, boat)));
        ListTag riders = firstEntity(turn(in)).getCompound("n").getList("Passengers", Tag.TAG_COMPOUND);
        assertEquals(2, riders.size());
        assertEquals(-90f, riders.getCompound(0).getList("Rotation", Tag.TAG_FLOAT).getFloat(0));
        assertEquals(10f, riders.getCompound(0).getList("Rotation", Tag.TAG_FLOAT).getFloat(1));
        assertEquals(Direction.WEST.get3DDataValue(), riders.getCompound(1).getByte("Facing"));
        assertEquals(in, turn(turn(in)));
    }
}
