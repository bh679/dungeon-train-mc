package games.brennan.dungeontrain.mail;

import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailboxSpotFinderTest {

    /** An empty carriage shell: floor at y 0, walls round the edge, everything inside free. */
    private static final class Shell implements MailboxSpotFinder.Cells {
        final int length, width, carriages;
        final Set<String> blocked = new HashSet<>();

        Shell(int length, int width, int carriages) {
            this.length = length;
            this.width = width;
            this.carriages = carriages;
        }

        Shell block(int x, int y, int z) {
            blocked.add(x + "," + y + "," + z);
            return this;
        }

        @Override
        public boolean free(int x, int y, int z) {
            int dx = Math.floorMod(x, length);
            boolean inside = x >= 0 && x < length * carriages && dx > 0 && dx < length - 1
                && z > 0 && z < width - 1 && y >= 1;
            return inside && !blocked.contains(x + "," + y + "," + z);
        }

        @Override
        public boolean sturdy(int x, int y, int z) {
            return y == 0;
        }
    }

    @Test
    void goesJustInsideTheEntranceAgainstASideWallFacingIn() {
        Optional<MailboxSpotFinder.Spot> s = MailboxSpotFinder.find(new Shell(9, 7, 1), 9, 7, 1);
        assertTrue(s.isPresent());
        assertEquals(new MailboxSpotFinder.Spot(1, 1, 1, Direction.SOUTH), s.get());
    }

    @Test
    void neverOnTheDoorwayLine() {
        Optional<MailboxSpotFinder.Spot> s = MailboxSpotFinder.find(new Shell(9, 3, 1), 9, 3, 1);
        s.ifPresent(spot -> assertNotEquals(1, spot.z(), "width 3: z 1 is the doorway line"));
    }

    @Test
    void takenCellsAreSkipped() {
        Shell shell = new Shell(9, 7, 1).block(1, 1, 1);
        Optional<MailboxSpotFinder.Spot> s = MailboxSpotFinder.find(shell, 9, 7, 1);
        assertEquals(new MailboxSpotFinder.Spot(1, 1, 5, Direction.NORTH), s.orElseThrow(), "the far wall next");
    }

    @Test
    void aBlockedFaceMovesItAlong() {
        Shell shell = new Shell(9, 7, 1).block(1, 1, 2).block(1, 1, 4);
        assertEquals(2, MailboxSpotFinder.find(shell, 9, 7, 1).orElseThrow().x());
    }

    @Test
    void aFullFirstCarriageFallsThroughToTheNext() {
        Shell shell = new Shell(9, 7, 2);
        for (int x = 1; x <= 7; x++) for (int z = 1; z <= 5; z++) shell.block(x, 1, z);
        MailboxSpotFinder.Spot s = MailboxSpotFinder.find(shell, 9, 7, 2).orElseThrow();
        assertEquals(10, s.x(), "first interior column of the second carriage");
    }

    @Test
    void noRoomAnywhereFindsNothing() {
        Shell shell = new Shell(5, 5, 1);
        for (int x = 1; x <= 3; x++) for (int z = 1; z <= 3; z++) shell.block(x, 1, z);
        assertTrue(MailboxSpotFinder.find(shell, 5, 5, 1).isEmpty());
        assertTrue(MailboxSpotFinder.find(shell, 2, 5, 1).isEmpty(), "too small to hold one");
    }
}
