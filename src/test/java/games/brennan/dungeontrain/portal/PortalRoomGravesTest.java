package games.brennan.dungeontrain.portal;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Gravestones setting of a dimensional room, and which deaths each of its copies names. */
class PortalRoomGravesTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final PortalRoomSettings REPEATING =
        new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC);

    @Test
    @DisplayName("Parsing is total, and the button steps Off, On and back")
    void parseAndNext() {
        assertSame(PortalRoomGraves.OFF, PortalRoomGraves.parse(null));
        assertSame(PortalRoomGraves.OFF, PortalRoomGraves.parse("tombs"));
        assertSame(PortalRoomGraves.ON, PortalRoomGraves.parse(" On "));
        assertSame(PortalRoomGraves.ON, PortalRoomGraves.OFF.next());
        assertSame(PortalRoomGraves.OFF, PortalRoomGraves.ON.next());
    }

    @Test
    @DisplayName("A room with graves keeps them through its tag, along with every other setting")
    void tagRoundTrips() {
        PortalRoomSettings graves = REPEATING.nextGraves().withSky(PortalRoomSky.values()[1])
            .withEntrance(PortalRoomEntrance.ONE_WAY);
        assertTrue(graves.marksGraves());
        assertEquals(18, graves.toTag().split("/").length);
        assertEquals(graves, PortalRoomSettings.parse(graves.toTag()));
        assertTrue(graves.nextFog().nextCopies().withBooks(PortalRoomBooks.DEFAULT).marksGraves());
    }

    @Test
    @DisplayName("Rooms without graves write the tag they always wrote")
    void offWritesNothing() {
        assertEquals("endless_repetition/dynamic",
            PortalRoomSettings.parse("endless_repetition/dynamic").withGraves(PortalRoomGraves.OFF).toTag());
        assertFalse(PortalRoomSettings.parse("endless_repetition/dynamic").marksGraves());
    }

    @Test
    @DisplayName("Only an Endless Repetition room marks graves, whatever it was last set to")
    void onlyRepetition() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings s = REPEATING.nextGraves().withMode(mode);
            assertEquals(mode == PortalRoomMode.ENDLESS_REPETITION, s.marksGraves(), mode.id());
            assertEquals(s.marksGraves(), s.toTag().endsWith("/on") && s.toTag().split("/").length == 18, mode.id());
        }
    }

    @Test
    @DisplayName("The longest tag a graveyard can write fits the editor status packet")
    void longestTagFits() {
        PortalRoomSettings s = REPEATING.withGraves(PortalRoomGraves.ON)
            .withExits(new PortalRoomExits(PortalRoomExits.Kind.RANDOM, PortalRoomExits.MAX_EVERY, PortalRoomExits.MOVE_ALWAYS))
            .withDoorOffset(new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(PortalRoomLayout.MAX_HEIGHT))
            .withExitDoorOffset(new PortalRoomDoorOffset(PortalRoomLayout.MAX_WIDTH - 1))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(PortalRoomLayout.MAX_HEIGHT - 1))
            .withFog(PortalRoomFog.OFF).withDrift(PortalRoomDrift.OFF).withEntrance(PortalRoomEntrance.ONE_WAY);
        for (PortalRoomBooks.Kind kind : PortalRoomBooks.Kind.values()) {
            String tag = s.withBooks(new PortalRoomBooks(kind, PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_WEIGHT,
                PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_BOOK_BOUND, PortalRoomBooks.MAX_BOOK_BOUND)).toTag();
            assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX, tag);
        }
    }

    @Test
    @DisplayName("Graves take the next deaths in the order they are built, and keep them when built again")
    void orderIsStable() {
        GraveOrder<String> order = new GraveOrder<>(List.of("a", "b", "c", "d"));
        PortalRoomTiling.Tile base = PortalRoomTiling.Tile.BASE;
        PortalRoomTiling.Tile far = new PortalRoomTiling.Tile(1, 0);
        BlockPos left = new BlockPos(1, 1, 3);
        BlockPos right = new BlockPos(5, 1, 3);
        BlockPos hidden = new BlockPos(3, 1, 3);
        assertEquals("a", order.at(base, left));
        assertEquals("b", order.at(base, right));
        assertEquals("c", order.at(far, left));
        assertEquals("d", order.at(base, hidden), "a sign a doorway hid the first time takes its own death");
        assertEquals("b", order.at(base, right), "and moves nobody else's");
        assertEquals("a", order.at(far, right), "after the last death it starts again");
    }

    @Test
    @DisplayName("a head belongs to the grave closest to it, and to the first of two just as close")
    void headTakesNearestGrave() {
        BlockPos head = new BlockPos(4, 1, 12);
        BlockPos behind = new BlockPos(3, 1, 12);
        BlockPos above = new BlockPos(3, 2, 12);
        assertEquals(behind, PortalRoomGravestones.nearest(head, List.of(above, new BlockPos(3, 1, 8), behind)));
        BlockPos left = new BlockPos(4, 1, 10);
        assertEquals(left, PortalRoomGravestones.nearest(head, List.of(left, new BlockPos(4, 1, 14))));
    }

    @Test
    @DisplayName("a graveyard shows ten heads over all its copies, and the same ten when built again")
    void headsAreLimited() {
        GraveHeads heads = new GraveHeads();
        BlockPos spot = new BlockPos(4, 1, 12);
        for (int x = 0; x < 10; x++) assertTrue(heads.keep(new PortalRoomTiling.Tile(x, 0), spot));
        assertFalse(heads.keep(new PortalRoomTiling.Tile(10, 0), spot));
        assertTrue(heads.keep(new PortalRoomTiling.Tile(3, 0), spot));
        assertFalse(heads.keep(new PortalRoomTiling.Tile(3, 0), spot.above()));
    }

    @Test
    @DisplayName("heads in a copy put back as it was left count towards the ten")
    void restoredHeadsCount() {
        GraveHeads heads = new GraveHeads();
        BlockPos spot = new BlockPos(4, 1, 12);
        heads.count(new PortalRoomTiling.Tile(50, 0), spot);
        for (int x = 0; x < 9; x++) assertTrue(heads.keep(new PortalRoomTiling.Tile(x, 0), spot));
        assertFalse(heads.keep(new PortalRoomTiling.Tile(9, 0), spot));
    }

    @Test
    @DisplayName("a wall sign hangs on the block behind it, a standing sign on the one below")
    void signSupport() {
        BlockPos pos = new BlockPos(10, 1, 5);
        BlockState wall = Blocks.SPRUCE_WALL_SIGN.defaultBlockState();
        assertEquals(new BlockPos(11, 1, 5), PortalRoomGravestones.support(wall.setValue(WallSignBlock.FACING, Direction.WEST), pos));
        assertEquals(new BlockPos(9, 1, 5), PortalRoomGravestones.support(wall.setValue(WallSignBlock.FACING, Direction.EAST), pos));
        assertEquals(new BlockPos(10, 0, 5), PortalRoomGravestones.support(Blocks.SPRUCE_SIGN.defaultBlockState(), pos));
    }

    @Test
    @DisplayName("a sign on the copy's edge leans on the next copy, which may not be there yet")
    void supportOutsideTheCopy() {
        BlockPos first = BlockPos.ZERO;
        BlockPos last = new BlockPos(11, 5, 13);
        BlockState west = Blocks.SPRUCE_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.WEST);
        assertTrue(PortalRoomGravestones.inside(PortalRoomGravestones.support(west, new BlockPos(10, 1, 5)), first, last));
        assertFalse(PortalRoomGravestones.inside(PortalRoomGravestones.support(west, new BlockPos(11, 1, 5)), first, last));
    }
}
