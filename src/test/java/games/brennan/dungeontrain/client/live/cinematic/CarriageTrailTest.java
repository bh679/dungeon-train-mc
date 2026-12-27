package games.brennan.dungeontrain.client.live.cinematic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarriageTrailTest {

    @Test
    @DisplayName("Walking forward, no carriage counts as passed until the player turns back")
    void forwardOnly() {
        CarriageTrail trail = new CarriageTrail();
        for (int i = 0; i <= 3; i++) {
            trail.visit(i);
            assertFalse(trail.passed(i), "carriage " + i + " is the furthest reached");
        }
    }

    @Test
    @DisplayName("Back one carriage from the furthest reached is a passed carriage")
    void backOne() {
        CarriageTrail trail = new CarriageTrail();
        for (int i = 0; i <= 3; i++) trail.visit(i);
        trail.visit(2);
        assertTrue(trail.passed(2));
        assertTrue(trail.passed(1));
    }

    @Test
    @DisplayName("Neither end of what was visited counts as passed, in either direction")
    void endsAreNotPassed() {
        CarriageTrail trail = new CarriageTrail();
        for (int i = 0; i >= -4; i--) trail.visit(i);
        trail.visit(2);
        assertFalse(trail.passed(2));
        assertFalse(trail.passed(-4));
        assertTrue(trail.passed(0));
        assertTrue(trail.passed(-3));
    }

    @Test
    @DisplayName("A new life starts with nothing passed")
    void reset() {
        CarriageTrail trail = new CarriageTrail();
        for (int i = 0; i <= 5; i++) trail.visit(i);
        trail.reset();
        assertFalse(trail.passed(3));
        trail.visit(3);
        assertFalse(trail.passed(3));
    }
}
