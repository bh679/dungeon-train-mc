package games.brennan.dungeontrain.editor;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.item.VariantClipboardItem;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Buttons, levers and grindstones on every surface ({@link AttachFacing}): up = floor, down = roof,
 * a side = the wall behind. Files and clipboards from before surfaces were offered keep their look.
 */
final class AttachFacingTest {

    private static final long SEED = 0xC0FFEE_1234L;
    private static final Block[] KINDS = {Blocks.STONE_BUTTON, Blocks.LEVER, Blocks.GRINDSTONE};

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static BlockState pose(Block block, AttachFace face, Direction facing) {
        return block.defaultBlockState()
            .setValue(BlockStateProperties.ATTACH_FACE, face)
            .setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    private static BlockState lever(AttachFace face, Direction facing) {
        return pose(Blocks.LEVER, face, facing);
    }

    private static VariantState row(BlockState state, VariantRotation rot) {
        return VariantState.of(state).withRotation(rot);
    }

    private static BlockState apply(BlockState state, VariantRotation rot, BlockPos pos) {
        return RotationApplier.apply(state, rot, pos, SEED, 7, 0);
    }

    private static VariantState parse(String json) {
        return CarriageVariantBlocks.parseVariantElement(JsonParser.parseString(json),
            BuiltInRegistries.BLOCK.asLookup(), "test", BlockPos.ZERO);
    }

    private static String write(VariantState s) {
        StringBuilder sb = new StringBuilder();
        CarriageVariantBlocks.appendCellJson(sb, List.of(s), 0);
        return sb.toString();
    }

    @Test
    @DisplayName("LOCK puts each kind on all six surfaces, whatever surface it was placed on")
    void lockReachesEverySurface() {
        for (Block kind : KINDS) {
            for (AttachFace from : AttachFace.values()) {
                BlockState base = pose(kind, from, Direction.EAST);
                assertEquals(VariantRotation.ALL_DIRS_MASK, RotationApplier.validDirMask(base));
                assertEquals(pose(kind, AttachFace.FLOOR, Direction.EAST),
                    apply(base, VariantRotation.lock(Direction.UP), BlockPos.ZERO));
                assertEquals(pose(kind, AttachFace.CEILING, Direction.EAST),
                    apply(base, VariantRotation.lock(Direction.DOWN), BlockPos.ZERO));
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    assertEquals(pose(kind, AttachFace.WALL, d),
                        apply(base, VariantRotation.lock(d), BlockPos.ZERO));
                }
            }
        }
    }

    @Test
    @DisplayName("OPTIONS reaches every ticked surface, no other, and repeats for the same cell")
    void optionsRollsOnlyTicked() {
        BlockState base = lever(AttachFace.FLOOR, Direction.WEST);
        for (int mask : new int[] {VariantRotation.ALL_DIRS_MASK,
            VariantRotation.maskOf(Direction.UP) | VariantRotation.maskOf(Direction.NORTH)}) {
            int seen = 0;
            for (int x = 0; x < 200; x++) {
                BlockPos pos = new BlockPos(x, 2, -x);
                BlockState out = apply(base, VariantRotation.options(mask), pos);
                assertEquals(out, apply(base, VariantRotation.options(mask), pos));
                seen |= 1 << RotationApplier.slotOf(out);
            }
            assertEquals(mask, seen);
        }
    }

    @Test
    @DisplayName("RANDOM keeps the placed surface, in the world and in the editor preview")
    void randomKeepsPlaced() {
        for (AttachFace face : AttachFace.values()) {
            BlockState base = lever(face, Direction.SOUTH);
            for (int i = 0; i < 12; i++) {
                assertEquals(base, apply(base, VariantRotation.NONE, new BlockPos(i, 0, 0)));
                assertEquals(base, VariantEditorPreviewTicker.computePreviewState(VariantState.of(base), i));
            }
        }
    }

    @Test
    @DisplayName("the preview cycles through every ticked surface")
    void previewCyclesOptions() {
        VariantState all = row(lever(AttachFace.WALL, Direction.SOUTH),
            VariantRotation.options(VariantRotation.ALL_DIRS_MASK));
        Set<BlockState> seen = new HashSet<>();
        for (int i = 0; i < 6; i++) seen.add(VariantEditorPreviewTicker.computePreviewState(all, i));
        assertEquals(6, seen.size());
    }

    @Test
    @DisplayName("lockToCurrent locks the surface, and applying it changes nothing")
    void lockToCurrentRoundTrips() {
        for (BlockState s : Blocks.LEVER.getStateDefinition().getPossibleStates()) {
            assertEquals(s, apply(s, RotationApplier.lockToCurrent(s), BlockPos.ZERO));
        }
    }

    @Test
    @DisplayName("save and reload keeps surfaces; a plain wall row keeps the older \"dirs\" shape")
    void jsonRoundTrip() {
        List<VariantState> rows = List.of(
            row(lever(AttachFace.FLOOR, Direction.WEST), VariantRotation.lock(Direction.UP)),
            row(lever(AttachFace.FLOOR, Direction.WEST), VariantRotation.lock(Direction.NORTH)),
            row(lever(AttachFace.WALL, Direction.WEST), VariantRotation.lock(Direction.DOWN)),
            row(lever(AttachFace.WALL, Direction.WEST), VariantRotation.options(VariantRotation.ALL_DIRS_MASK)));
        for (VariantState s : rows) {
            String json = write(s);
            assertTrue(json.contains("\"attach\""), json);
            VariantState back = parse(JsonParser.parseString(json).isJsonArray()
                ? JsonParser.parseString(json).getAsJsonArray().get(0).toString() : json);
            assertEquals(s.state(), back.state());
            assertEquals(s.rotation(), back.rotation());
        }
        assertTrue(write(row(lever(AttachFace.WALL, Direction.WEST), VariantRotation.lock(Direction.EAST)))
            .contains("\"dirs\": [\"east\"]"));
    }

    @Test
    @DisplayName("an older floor lever locked to a side stays on the floor, lying that way")
    void legacyJson() {
        VariantState floor = parse("{\"state\": \"minecraft:lever[face=floor,facing=north,powered=false]\","
            + " \"rotation\": {\"mode\": \"lock\", \"dirs\": [\"west\"]}}");
        assertEquals(lever(AttachFace.FLOOR, Direction.WEST),
            apply(floor.state(), floor.rotation(), BlockPos.ZERO));

        VariantState wall = parse("{\"state\": \"minecraft:lever[face=wall,facing=north,powered=false]\","
            + " \"rotation\": {\"mode\": \"lock\", \"dirs\": [\"up\"]}}");
        assertEquals(lever(AttachFace.WALL, Direction.NORTH),
            apply(wall.state(), wall.rotation(), BlockPos.ZERO), "up never moved a wall lever");
    }

    @Test
    @DisplayName("clipboards keep surfaces; one made before them pastes as it looked")
    void clipboard() {
        VariantState s = row(lever(AttachFace.FLOOR, Direction.WEST), VariantRotation.lock(Direction.NORTH));
        CompoundTag tag = VariantClipboardItem.encodeStates(List.of(s), 0, null);
        VariantState back = VariantClipboardItem.decodeStates(tag).get(0);
        assertEquals(s.state(), back.state());
        assertEquals(s.rotation(), back.rotation());

        tag.getList(VariantClipboardItem.NBT_ROOT_KEY, Tag.TAG_COMPOUND).getCompound(0).remove("rs");
        VariantState old = VariantClipboardItem.decodeStates(tag).get(0);
        assertEquals(lever(AttachFace.FLOOR, Direction.NORTH), apply(old.state(), old.rotation(), BlockPos.ZERO));
    }

    @Test
    @DisplayName("mirror, flip and turn move the mask the way they move the block")
    void transformsMatchState() {
        for (Block kind : KINDS) {
            for (Direction d : Direction.values()) {
                BlockState s = AttachFacing.pointing(kind.defaultBlockState(), d);
                VariantRotation lock = VariantRotation.lock(d);
                for (int axes = 1; axes < 8; axes++) {
                    boolean x = (axes & 1) != 0, y = (axes & 2) != 0, z = (axes & 4) != 0;
                    assertEquals(RotationApplier.lockToCurrent(EditorMirror.reflect(s, x, y, z)),
                        EditorMirror.reflectRotation(lock, s, x, y, z), kind + " " + d + " axes " + axes);
                }
                for (Rotation r : Rotation.values()) {
                    assertEquals(VariantRotation.lock(r.rotate(d)), RotationApplier.lockToCurrent(s.rotate(r)));
                }
            }
        }
    }

    @Test
    @DisplayName("an added button copies a lever's surface, but only the way stairs face")
    void addedRow() {
        BlockState button = pose(Blocks.STONE_BUTTON, AttachFace.FLOOR, Direction.NORTH);
        VariantState wallLever = VariantState.of(lever(AttachFace.WALL, Direction.EAST));
        VariantState stairs = VariantState.of(Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        VariantState log = VariantState.of(Blocks.OAK_LOG.defaultBlockState());

        assertEquals(pose(Blocks.STONE_BUTTON, AttachFace.WALL, Direction.EAST),
            RotationApplier.orientToPredecessors(button, List.of(wallLever)).state());
        RotationApplier.OrientedState o = RotationApplier.orientToPredecessors(button, List.of(stairs, log));
        assertEquals(pose(Blocks.STONE_BUTTON, AttachFace.FLOOR, Direction.WEST), o.state());
        assertEquals(VariantRotation.lock(Direction.UP), o.rotation());

        VariantState free = VariantRowOrientation.orientToCell(VariantState.of(button), List.of(stairs));
        assertEquals(pose(Blocks.STONE_BUTTON, AttachFace.FLOOR, Direction.WEST),
            apply(free.state(), free.rotation(), BlockPos.ZERO));
    }

    @Test
    @DisplayName("a log added after a floor lever lies the lever's way, not on end")
    void logAfterFloorLever() {
        VariantState floor = row(lever(AttachFace.FLOOR, Direction.EAST), VariantRotation.lock(Direction.UP));
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        assertEquals(Direction.Axis.X, RotationApplier.orientToPredecessors(log, List.of(floor))
            .state().getValue(BlockStateProperties.AXIS));
        assertEquals(VariantRotation.lock(Direction.EAST),
            VariantRowOrientation.orientToCell(VariantState.of(log), List.of(floor)).rotation());
    }

    @Test
    @DisplayName("Rot Free: a cell keeps which way its floor lever lies through another cell's edits")
    void rotFreeKeepsYaw() {
        VariantRotation up = VariantRotation.lock(Direction.UP);
        VariantState mine = row(lever(AttachFace.FLOOR, Direction.WEST), up);
        VariantState theirs = row(lever(AttachFace.FLOOR, Direction.NORTH), up);
        VariantState planks = VariantState.of(Blocks.OAK_PLANKS.defaultBlockState());

        assertEquals(mine.state(), VariantRowOrientation.keepOwnOrientation(
            List.of(mine), List.of(theirs.withWeight(4))).get(0).state());
        assertEquals(mine.state(), VariantRowOrientation.keepOwnOrientation(
            List.of(mine), List.of(planks, theirs)).get(1).state());
    }

    @Test
    @DisplayName("a group pinned to a side by stairs leaves its floor lever on the floor; a wall lever pin moves it")
    void groupPins() {
        VariantRotation north = VariantRotation.lock(Direction.NORTH);
        VariantState floor = row(lever(AttachFace.FLOOR, Direction.EAST), VariantRotation.lock(Direction.UP));
        VariantState stairs = VariantState.of(Blocks.OAK_STAIRS.defaultBlockState());

        VariantState byStairs = VariantState.ofGroupRef(1, List.of(floor, stairs), north);
        assertFalse(AttachFacing.isAttach(byStairs.state()));
        VariantState out = GroupRefFacing.apply(byStairs, floor);
        assertEquals(lever(AttachFace.FLOOR, Direction.NORTH), apply(out.state(), out.rotation(), BlockPos.ZERO));

        VariantState byLever = VariantState.ofGroupRef(1, List.of(floor), north);
        out = GroupRefFacing.apply(byLever, floor);
        assertEquals(lever(AttachFace.WALL, Direction.NORTH), apply(out.state(), out.rotation(), BlockPos.ZERO));
    }
}
