package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.train.engine.EngineSpot;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailboxSpotFinderTest {

    /**
     * A carriage shell: floor (y 0), roof (y h-1), end walls (dx 0, l-1) and side walls (z 0, w-1) all
     * of one grade; the room inside is air. Cells can be overridden.
     */
    private static final class Shell implements MailboxSpotFinder.Cells {
        final int l, w, h, carriages, shellGrade;
        final Map<String, Integer> grades = new HashMap<>();

        Shell(int l, int w, int h, int carriages, int shellGrade) {
            this.l = l;
            this.w = w;
            this.h = h;
            this.carriages = carriages;
            this.shellGrade = shellGrade;
        }

        Shell set(int x, int y, int z, int grade) {
            grades.put(x + "," + y + "," + z, grade);
            return this;
        }

        boolean inside(int x, int y, int z) {
            int dx = Math.floorMod(x, l);
            return dx > 0 && dx < l - 1 && y > 0 && y < h - 1 && z > 0 && z < w - 1;
        }

        @Override
        public int grade(int x, int y, int z) {
            Integer g = grades.get(x + "," + y + "," + z);
            if (g != null) return g;
            return inside(x, y, z) ? EngineSpot.NONE : shellGrade;
        }

        @Override
        public boolean air(int x, int y, int z) {
            return inside(x, y, z) && !grades.containsKey(x + "," + y + "," + z);
        }
    }

    private static final int L = 9, W = 7, H = 5;

    @Test
    void takesTheSideWallBlockNearestTheEntranceOneRowUpFacingIn() {
        MailboxSpotFinder.Spot s = MailboxSpotFinder.find(new Shell(L, W, H, 1, EngineSpot.PRIMARY), L, W, H, 1)
            .orElseThrow();
        assertEquals(new MailboxSpotFinder.Spot(1, 2, 0, Direction.SOUTH), s);
    }

    @Test
    void fallsBackToTheRowAboveTheFloorWhenRowTwoIsNotSolid() {
        Shell shell = new Shell(L, W, H, 1, EngineSpot.PRIMARY);
        for (int x = 1; x <= L - 2; x++) {
            shell.set(x, 2, 0, EngineSpot.NONE);
            shell.set(x, 2, W - 1, EngineSpot.NONE);
        }
        assertEquals(new MailboxSpotFinder.Spot(1, 1, 0, Direction.SOUTH),
            MailboxSpotFinder.find(shell, L, W, H, 1).orElseThrow());
    }

    @Test
    void neverTheFloorRoofOrEndWalls() {
        // only the floor, roof and end walls are masonry; the side walls are glass (NONE)
        Shell shell = new Shell(L, W, H, 1, EngineSpot.NONE);
        for (int x = 0; x < L; x++) for (int z = 0; z < W; z++) {
            shell.set(x, 0, z, EngineSpot.PRIMARY);
            shell.set(x, H - 1, z, EngineSpot.PRIMARY);
        }
        for (int y = 0; y < H; y++) for (int z = 0; z < W; z++) {
            shell.set(0, y, z, EngineSpot.PRIMARY);
            shell.set(L - 1, y, z, EngineSpot.PRIMARY);
        }
        assertTrue(MailboxSpotFinder.find(shell, L, W, H, 1).isEmpty());
    }

    @Test
    void theSlotMustFaceAir() {
        Shell shell = new Shell(L, W, H, 1, EngineSpot.PRIMARY);
        // fill the air in front of every low near-wall block except at x 4 with a non-replaceable block
        for (int x = 1; x <= L - 2; x++) {
            for (int y = 1; y <= H - 2; y++) {
                if (x != 4) {
                    shell.set(x, y, 1, EngineSpot.NONE);
                    shell.set(x, y, W - 2, EngineSpot.NONE);
                }
            }
        }
        MailboxSpotFinder.Spot s = MailboxSpotFinder.find(shell, L, W, H, 1).orElseThrow();
        assertEquals(4, s.x());
        assertEquals(Direction.SOUTH, s.facing());
    }

    @Test
    void neverFacesAOneBlockGap() {
        // bars one block in front of every low near-side wall block: the near wall faces a gap
        Shell shell = new Shell(L, W, H, 1, EngineSpot.PRIMARY);
        for (int x = 1; x <= L - 2; x++) for (int y = 1; y <= H - 2; y++) shell.set(x, y, 2, EngineSpot.NONE);
        MailboxSpotFinder.Spot s = MailboxSpotFinder.find(shell, L, W, H, 1).orElseThrow();
        assertEquals(W - 1, s.z(), "the far wall, which faces the open room");
        assertEquals(Direction.NORTH, s.facing());
    }

    @Test
    void masonryBeforeWood() {
        Shell shell = new Shell(L, W, H, 1, EngineSpot.SECONDARY).set(6, 3, W - 1, EngineSpot.PRIMARY);
        assertEquals(new MailboxSpotFinder.Spot(6, 3, W - 1, Direction.NORTH),
            MailboxSpotFinder.find(shell, L, W, H, 1).orElseThrow());
    }

    @Test
    void anInteriorBlockFacesTheAirBesideIt() {
        // no usable side walls; one stone block standing in the room
        Shell shell = new Shell(L, W, H, 1, EngineSpot.NONE).set(4, 1, 3, EngineSpot.PRIMARY);
        MailboxSpotFinder.Spot s = MailboxSpotFinder.find(shell, L, W, H, 1).orElseThrow();
        assertEquals(4, s.x());
        assertEquals(3, s.z());
        assertEquals(Direction.SOUTH, s.facing());
    }

    @Test
    void nothingReplaceableFindsNothing() {
        assertTrue(MailboxSpotFinder.find(new Shell(L, W, H, 2, EngineSpot.NONE), L, W, H, 2).isEmpty());
        assertTrue(MailboxSpotFinder.find(new Shell(L, W, H, 1, EngineSpot.PRIMARY), L, W, 2, 1).isEmpty(),
            "too low to hold one");
    }
}
