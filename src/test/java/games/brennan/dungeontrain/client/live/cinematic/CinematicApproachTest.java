package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.client.live.cinematic.CinematicApproach.Cell;
import games.brennan.dungeontrain.client.live.cinematic.CinematicApproach.End;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CinematicApproachTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static double[] steady(double step) {
        double[] ticks = new double[CinematicApproach.WINDOW];
        Arrays.fill(ticks, step);
        return ticks;
    }

    @Test
    @DisplayName("Speed is the window's average in blocks a second, signed by direction")
    void speed() {
        assertEquals(4.0, CinematicApproach.speed(steady(0.2)), 1e-9);
        assertEquals(-4.0, CinematicApproach.speed(steady(-0.2)), 1e-9);
        double[] swaying = steady(0.1);
        for (int i = 0; i < swaying.length; i += 2) swaying[i] = -0.1;
        assertEquals(0.0, CinematicApproach.speed(swaying), 1e-9);
    }

    @Test
    @DisplayName("Looks four seconds ahead, twelve blocks at most, and nowhere below a block a second")
    void blocksAhead() {
        assertEquals(0, CinematicApproach.blocksAhead(0.99));
        assertEquals(4, CinematicApproach.blocksAhead(1.0));
        assertEquals(8, CinematicApproach.blocksAhead(-2.0));
        assertEquals(12, CinematicApproach.blocksAhead(5.6));
    }

    /** Rows of a room seen from above, nearest first; the player stands at the middle column. '#' stops them. */
    private static CinematicApproach.Passable room(String... rows) {
        return (ahead, across) -> {
            int column = rows[0].length() / 2 + across;
            return column >= 0 && column < rows[0].length() && rows[ahead].charAt(column) != '#';
        };
    }

    @Test
    @DisplayName("Goes straight on where it can, else sidesteps to the nearest gap")
    void sidesteps() {
        assertEquals(OptionalInt.of(0), CinematicApproach.nextLane(room(".......", "......."), 1, 0));
        assertEquals(OptionalInt.of(2), CinematicApproach.nextLane(room(".......", "#####.#"), 1, 0));
        assertEquals(OptionalInt.of(-1), CinematicApproach.nextLane(room(".......", "#..###."), 1, 0));
    }

    @Test
    @DisplayName("A gap behind something the player can't step past, or no gap at all, leads nowhere")
    void blocked() {
        assertEquals(OptionalInt.empty(), CinematicApproach.nextLane(room(".......", "#######"), 1, 0));
        assertEquals(OptionalInt.empty(), CinematicApproach.nextLane(room("....#..", "#####.#"), 1, 0));
    }

    private static final CinematicApproach.Passable ALWAYS = (ahead, across) -> true;

    /** Nothing but the listed rows is known to be bad. */
    private static CinematicApproach.Passable except(Integer... rows) {
        return (ahead, across) -> !List.of(rows).contains(ahead);
    }

    @Test
    @DisplayName("A clear way runs as far as the player gets")
    void clearWay() {
        CinematicApproach.Route route = CinematicApproach.route(ALWAYS, ALWAYS, ALWAYS, 4);
        assertEquals(End.REACH, route.end());
        assertEquals(List.of(new Cell(1, 0), new Cell(2, 0), new Cell(3, 0), new Cell(4, 0)), route.cells());
    }

    @Test
    @DisplayName("Steps to the side use up the same time as steps ahead")
    void detoursCount() {
        CinematicApproach.Passable zigzag = room(".......", ".......", "#####.#", ".......", ".......", ".......");
        CinematicApproach.Route route = CinematicApproach.route(zigzag, ALWAYS, ALWAYS, 5);
        assertEquals(End.REACH, route.end());
        assertEquals(List.of(new Cell(1, 0), new Cell(2, 2), new Cell(3, 2)), route.cells());
    }

    @Test
    @DisplayName("The way ends where nothing leads on")
    void blockedWay() {
        CinematicApproach.Route route = CinematicApproach.route(room(".......", ".......", "#######"), ALWAYS, ALWAYS, 6);
        assertEquals(End.BLOCKED, route.end());
        assertEquals(List.of(new Cell(1, 0)), route.cells());
    }

    @Test
    @DisplayName("Two blocks without a floor can be jumped, three can't")
    void holes() {
        assertEquals(End.REACH, CinematicApproach.route(ALWAYS, except(2, 3), ALWAYS, 6).end());
        assertEquals(End.HOLE, CinematicApproach.route(ALWAYS, except(2, 3, 4), ALWAYS, 6).end());
        assertEquals(End.REACH, CinematicApproach.route(ALWAYS, except(1, 2, 4, 5), ALWAYS, 6).end());
    }

    @Test
    @DisplayName("The way ends before a hostile mob gets near")
    void hostile() {
        CinematicApproach.Route route = CinematicApproach.route(ALWAYS, ALWAYS, (ahead, across) -> ahead < 3, 6);
        assertEquals(End.HOSTILE, route.end());
        assertEquals(2, route.cells().size());
    }

    @Test
    @DisplayName("Wooden doors and gates let the player through, a shut iron door doesn't")
    void doors() {
        assertTrue(CinematicApproach.letsThrough(Blocks.OAK_DOOR.defaultBlockState()));
        assertTrue(CinematicApproach.letsThrough(Blocks.OAK_FENCE_GATE.defaultBlockState()));
        assertFalse(CinematicApproach.letsThrough(Blocks.IRON_DOOR.defaultBlockState()));
        assertTrue(CinematicApproach.letsThrough(Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.OPEN, true)));
    }

    @Test
    @DisplayName("Fences and walls are too tall to jump, a whole block isn't")
    void tall() {
        assertTrue(CinematicApproach.tooTall(Blocks.OAK_FENCE.defaultBlockState()));
        assertTrue(CinematicApproach.tooTall(Blocks.COBBLESTONE_WALL.defaultBlockState()));
        assertFalse(CinematicApproach.tooTall(Blocks.STONE.defaultBlockState()));
        assertFalse(CinematicApproach.tooTall(Blocks.OAK_SLAB.defaultBlockState()));
        assertFalse(CinematicApproach.tooTall(Blocks.AIR.defaultBlockState()));
    }

    @Test
    @DisplayName("Lava, fire and cobwebs are not walked through")
    void hurts() {
        assertTrue(CinematicApproach.hurts(Blocks.LAVA.defaultBlockState()));
        assertTrue(CinematicApproach.hurts(Blocks.FIRE.defaultBlockState()));
        assertTrue(CinematicApproach.hurts(Blocks.COBWEB.defaultBlockState()));
        assertFalse(CinematicApproach.hurts(Blocks.WATER.defaultBlockState()));
        assertFalse(CinematicApproach.hurts(Blocks.AIR.defaultBlockState()));
    }
}
