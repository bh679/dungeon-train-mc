package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.BuildingTimeEvents.Situation;
import games.brennan.dungeontrain.event.BuildingTimeEvents.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which counter a player's seconds feed — the one decision in {@link BuildingTimeEvents} that can be
 * wrong without anything failing, since a mis-attributed tick still lands on a real counter.
 */
class BuildingTimeEventsTest {

    private enum World { BUILDER, EDITOR, ORDINARY }

    private static Target target(World world, boolean nearFrame, boolean testing, boolean menuOpen,
                                 boolean present) {
        return BuildingTimeEvents.targetFor(new Situation(world == World.BUILDER, world == World.EDITOR,
            nearFrame, testing, menuOpen, present));
    }

    @Test
    @DisplayName("at a frame counts in every world, on that world's counter")
    void atAFrame() {
        assertEquals(Target.BUILDER, target(World.BUILDER, true, false, false, true));
        assertEquals(Target.EDITOR, target(World.EDITOR, true, false, false, true));
        assertEquals(Target.EDITOR, target(World.ORDINARY, true, false, false, true));
    }

    @Test
    @DisplayName("testing a build counts away from any frame")
    void testing() {
        assertEquals(Target.EDITOR, target(World.EDITOR, false, true, false, true));
        assertEquals(Target.EDITOR, target(World.ORDINARY, false, true, false, true));
    }

    @Test
    @DisplayName("the X menu counts anywhere in a building world, never in an ordinary one")
    void menu() {
        assertEquals(Target.BUILDER, target(World.BUILDER, false, false, true, true));
        assertEquals(Target.EDITOR, target(World.EDITOR, false, false, true, true));
        assertEquals(Target.NONE, target(World.ORDINARY, false, false, true, true));
    }

    @Test
    @DisplayName("just being in a building world is not building")
    void elsewhereDoesNotCount() {
        for (World world : World.values()) {
            assertEquals(Target.NONE, target(world, false, false, false, true), world.name());
        }
    }

    @Test
    @DisplayName("a paused or AFK player is not building, wherever they are")
    void awayNeverCounts() {
        for (World world : World.values()) {
            assertEquals(Target.NONE, target(world, true, true, true, false), world.name());
        }
    }

    @Test
    @DisplayName("the menu state follows what the client last said")
    void menuState() {
        UUID player = UUID.randomUUID();
        assertFalse(BuildingTimeEvents.isMenuOpen(player));
        BuildingTimeEvents.setMenuOpen(player, true);
        assertTrue(BuildingTimeEvents.isMenuOpen(player));
        BuildingTimeEvents.setMenuOpen(player, false);
        assertFalse(BuildingTimeEvents.isMenuOpen(player));
    }
}
