package games.brennan.dungeontrain.client.live.cinematic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CinematicApproachTest {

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
}
