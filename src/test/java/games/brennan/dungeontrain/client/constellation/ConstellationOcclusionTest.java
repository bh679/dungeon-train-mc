package games.brennan.dungeontrain.client.constellation;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationOcclusionTest {

    @Test
    void walksEveryCellAlongAnAxis() {
        List<int[]> cells = ConstellationOcclusion.cells(new Vec3(0.5, 0.5, 0.5), new Vec3(0.5, 4.5, 0.5));
        assertEquals(5, cells.size());
        assertArrayEquals(new int[] {0, 4, 0}, cells.get(4));
    }

    @Test
    void diagonalStepsOneFaceAtATime() {
        List<int[]> cells = ConstellationOcclusion.cells(new Vec3(0.5, 0.5, 0.5), new Vec3(3.5, 3.2, 0.5));
        for (int i = 1; i < cells.size(); i++) {
            int[] a = cells.get(i - 1), b = cells.get(i);
            int moved = Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
            assertEquals(1, moved, "each step crosses exactly one face");
        }
        assertArrayEquals(new int[] {3, 3, 0}, cells.get(cells.size() - 1));
    }

    @Test
    void negativeDirectionsWork() {
        List<int[]> cells = ConstellationOcclusion.cells(new Vec3(0.5, 0.5, 0.5), new Vec3(-2.5, 0.5, -1.5));
        assertArrayEquals(new int[] {-3, 0, -2}, cells.get(cells.size() - 1));
    }

    @Test
    void aWalkStopsWhereTheVisitorSaysSo() {
        List<int[]> seen = new java.util.ArrayList<>();
        ConstellationOcclusion.walk(new Vec3(0.5, 0.5, 0.5), new Vec3(0.5, 9.5, 0.5), c -> {
            seen.add(c.clone());
            return c[1] < 3;
        });
        assertEquals(4, seen.size(), "the stopping cell is visited, nothing past it");
        assertArrayEquals(new int[] {0, 3, 0}, seen.get(3));
    }

    @Test
    void aRayWalksUpToTheFirstSolidThenAlongItsSkinOnly() {
        // A solid slab, y 2..4, everywhere; the column x=0 is open above y 4.
        ConstellationOcclusion.Cells cells = (x, y, z) -> y >= 2 && y <= 4;
        boolean[] inSolid = {false};
        assertTrue(ConstellationOcclusion.goesOn(false, new int[] {0, 0, 0}, cells, inSolid), "open air: on");
        assertTrue(ConstellationOcclusion.goesOn(false, new int[] {0, 1, 0}, cells, inSolid));
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 2, 0}, cells, inSolid), "first solid: on");
        assertTrue(inSolid[0]);
        assertFalse(ConstellationOcclusion.goesOn(true, new int[] {0, 3, 0}, cells, inSolid), "buried: stop");
    }

    @Test
    void aRayStopsWhenItComesOutOfTheSolid() {
        ConstellationOcclusion.Cells cells = (x, y, z) -> y == 2;
        boolean[] inSolid = {false};
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 2, 0}, cells, inSolid));
        assertFalse(ConstellationOcclusion.goesOn(false, new int[] {0, 3, 0}, cells, inSolid), "out the far side: stop");
    }

    @Test
    void aRayFollowsTheSkinAlongAWall() {
        // A wall at z 4..9, open in front (z < 4): its front layer is skin, behind it buried.
        ConstellationOcclusion.Cells cells = (x, y, z) -> z >= 4 && z <= 9;
        boolean[] inSolid = {false};
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 5, 4}, cells, inSolid));
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 6, 4}, cells, inSolid), "front layer: on");
        assertFalse(ConstellationOcclusion.goesOn(true, new int[] {0, 6, 5}, cells, inSolid), "behind it: stop");
    }

    @Test
    void cellsThePlayerIsInsideAreKnown() {
        net.minecraft.world.phys.AABB body = new net.minecraft.world.phys.AABB(0.2, 64, 0.2, 0.8, 65.8, 0.8);
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationOcclusion.inside(body, new int[] {0, 64, 0}));
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationOcclusion.inside(body, new int[] {0, 65, 0})); // head
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationOcclusion.inside(body, new int[] {0, 66, 0}));
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationOcclusion.inside(body, new int[] {1, 64, 0}));
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationOcclusion.inside(null, new int[] {0, 64, 0}));
    }

    // --- The fast paths hide exactly what the plain walk hid ---------------------------------------

    /** A random world in a 40-cell cube at {@code (ox, oy, oz)}: solids, glass, shells, noise. */
    private static final class Synthetic implements ConstellationOcclusion.Grid {
        static final int N = 40;
        final int[][][] cells = new int[N][N][N];
        final int ox, oy, oz;
        /** Outside the cube: unloaded (a plot) or air (the world). */
        final boolean plot;

        Synthetic(java.util.Random r, int ox, int oy, int oz, boolean plot) {
            this.ox = ox; this.oy = oy; this.oz = oz; this.plot = plot;
            int solid = ConstellationOcclusion.BLOCKS | ConstellationOcclusion.OPAQUE;
            for (int i = 0; i < 6 + r.nextInt(10); i++) { // boxes: solid, glass or a hollow shell
                int x0 = r.nextInt(N), y0 = r.nextInt(N), z0 = r.nextInt(N);
                int x1 = Math.min(N - 1, x0 + r.nextInt(12)), y1 = Math.min(N - 1, y0 + r.nextInt(12));
                int z1 = Math.min(N - 1, z0 + r.nextInt(12));
                int kind = r.nextInt(3);
                for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
                    boolean shell = x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1;
                    if (kind == 0) cells[x][y][z] = solid;
                    else if (kind == 1) cells[x][y][z] = ConstellationOcclusion.BLOCKS;
                    else if (shell) cells[x][y][z] = solid;
                }
            }
            for (int i = 0; i < 300; i++) { // noise: slabs, leaves, single stones, holes
                int v = switch (r.nextInt(3)) {
                    case 0 -> solid;
                    case 1 -> ConstellationOcclusion.BLOCKS;
                    default -> 0;
                };
                cells[r.nextInt(N)][r.nextInt(N)][r.nextInt(N)] = v;
            }
        }

        @Override
        public int flags(int x, int y, int z) {
            int lx = x - ox, ly = y - oy, lz = z - oz;
            if (lx < 0 || ly < 0 || lz < 0 || lx >= N || ly >= N || lz >= N) {
                return plot ? ConstellationOcclusion.UNLOADED : 0;
            }
            return cells[lx][ly][lz];
        }

        /** The tightest box round every non-air cell, or null. */
        int[] tightBounds() {
            int[] b = null;
            for (int x = 0; x < N; x++) for (int y = 0; y < N; y++) for (int z = 0; z < N; z++) {
                if (cells[x][y][z] == 0) continue;
                int wx = x + ox, wy = y + oy, wz = z + oz;
                b = b == null ? new int[] {wx, wy, wz, wx, wy, wz} : new int[] {Math.min(b[0], wx), Math.min(b[1], wy),
                    Math.min(b[2], wz), Math.max(b[3], wx), Math.max(b[4], wy), Math.max(b[5], wz)};
            }
            return b;
        }

        /** The same, widened to whole 16-cell sections, as the plot grid builds it. */
        int[] sectionBounds() {
            int[] b = tightBounds();
            return b == null ? null : new int[] {b[0] & ~15, b[1] & ~15, b[2] & ~15, b[3] | 15, b[4] | 15, b[5] | 15};
        }
    }

    /** The walk as it was before the fast paths (#3028's rule), cell by cell, for comparison. */
    private static List<Long> plainWalk(Vec3 from, Vec3 to, net.minecraft.world.phys.AABB body,
                                        ConstellationOcclusion.Grid grid) {
        List<Long> out = new java.util.ArrayList<>();
        boolean[] inSolid = {false};
        ConstellationOcclusion.walk(from, to, pos -> {
            int f = grid.flags(pos[0], pos[1], pos[2]);
            if (f == ConstellationOcclusion.UNLOADED) return true;
            if (ConstellationOcclusion.inside(body, pos)) return true;
            if ((f & ConstellationOcclusion.BLOCKS) != 0) out.add(net.minecraft.core.BlockPos.asLong(pos[0], pos[1], pos[2]));
            return ConstellationOcclusion.goesOn((f & ConstellationOcclusion.OPAQUE) != 0, pos, grid, inSolid);
        });
        return out;
    }

    private static List<Long> fastWalk(Vec3 from, Vec3 to, net.minecraft.world.phys.AABB body,
                                       ConstellationOcclusion.Grid grid, int[] bounds) {
        List<Long> out = new java.util.ArrayList<>();
        ConstellationOcclusion.cast(from, to, body, grid, bounds, out::add);
        return out;
    }

    /** A ray start: anywhere round the cube, sometimes on a cell edge or corner exactly. */
    private static Vec3 randomPoint(java.util.Random r, Synthetic w) {
        double span = Synthetic.N + 30;
        double x = w.ox - 15 + r.nextDouble() * span, y = w.oy - 15 + r.nextDouble() * span;
        double z = w.oz - 15 + r.nextDouble() * span;
        switch (r.nextInt(4)) {
            case 0 -> { x = Math.floor(x); y = Math.floor(y); }
            case 1 -> { x = Math.floor(x) + 0.5; z = Math.floor(z) + 0.5; }
            default -> { }
        }
        return new Vec3(x, y, z);
    }

    private static Vec3 randomEnd(java.util.Random r, Vec3 from) {
        double dx, dy, dz;
        switch (r.nextInt(6)) {
            case 0 -> { dx = 0; dy = r.nextBoolean() ? 1 : -1; dz = 0; } // axis-aligned
            case 1 -> { dx = 1; dy = 1; dz = r.nextBoolean() ? 1 : 0; } // exact diagonals: corner ties
            default -> { dx = r.nextGaussian(); dy = r.nextGaussian(); dz = r.nextGaussian(); }
        }
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0e-9) { dx = 1; len = 1; }
        double reach = ConstellationOcclusion.REACH;
        return from.add(dx / len * reach, dy / len * reach, dz / len * reach);
    }

    private static net.minecraft.world.phys.AABB randomBody(java.util.Random r, Vec3 eye) {
        if (r.nextInt(3) == 0) return null;
        return new net.minecraft.world.phys.AABB(eye.x - 0.3, eye.y - 1.62, eye.z - 0.3, eye.x + 0.3, eye.y + 0.18,
            eye.z + 0.3);
    }

    @Test
    void theWorldPassHidesTheSameBlocks() {
        java.util.Random r = new java.util.Random(3028);
        int rays = 0, hits = 0;
        for (int world = 0; world < 40; world++) {
            Synthetic w = new Synthetic(r, r.nextInt(64) - 32, r.nextInt(64) - 32, r.nextInt(64) - 32, false);
            for (int i = 0; i < 400; i++) {
                Vec3 from = randomPoint(r, w);
                Vec3 to = randomEnd(r, from);
                net.minecraft.world.phys.AABB body = randomBody(r, from);
                List<Long> plain = plainWalk(from, to, body, w);
                assertEquals(plain, fastWalk(from, to, body, w, null), "world ray " + from + " -> " + to);
                rays++;
                hits += plain.size();
            }
        }
        assertTrue(hits > rays / 10, "the worlds are busy enough to hide something: " + hits + " over " + rays);
    }

    @Test
    void aCarriagesBoundsSkipAndStopHideTheSameBlocks() {
        java.util.Random r = new java.util.Random(3052);
        int rays = 0, hits = 0, skipped = 0;
        for (int world = 0; world < 40; world++) {
            Synthetic w = new Synthetic(r, r.nextInt(64) - 32, r.nextInt(64) - 32, r.nextInt(64) - 32, true);
            for (int[] bounds : new int[][] {w.tightBounds(), w.sectionBounds()}) {
                for (int i = 0; i < 400; i++) {
                    Vec3 from = randomPoint(r, w);
                    Vec3 to = randomEnd(r, from);
                    net.minecraft.world.phys.AABB body = randomBody(r, from);
                    List<Long> plain = plainWalk(from, to, body, w);
                    assertEquals(plain, fastWalk(from, to, body, w, bounds), "carriage ray " + from + " -> " + to);
                    rays++;
                    hits += plain.size();
                    if (!ConstellationOcclusion.touches(from, to, bounds)) skipped++;
                }
            }
        }
        assertTrue(hits > rays / 10, "busy enough: " + hits + " over " + rays);
        assertTrue(skipped > rays / 10, "and plenty of rays skipped: " + skipped + " of " + rays);
    }

    @Test
    void raysGrazingTheBoundsFacesAndCornersHideTheSameBlocks() {
        // One solid column at the bounds' corner; rays skim each face and corner of it exactly.
        ConstellationOcclusion.Grid grid = (x, y, z) -> x == 4 && z == 4 && y >= 0 && y <= 6
            ? ConstellationOcclusion.BLOCKS | ConstellationOcclusion.OPAQUE
            : (Math.abs(x) < 20 && Math.abs(z) < 20 ? 0 : ConstellationOcclusion.UNLOADED);
        int[] bounds = {4, 0, 4, 4, 6, 4};
        for (double x : new double[] {3.0, 4.0, 5.0, 3.999999, 5.000001}) {
            for (double z : new double[] {3.0, 4.0, 5.0, 4.5}) {
                Vec3[][] segments = {
                    {new Vec3(x, -10, z), new Vec3(x, 30, z)},
                    {new Vec3(x - 10, 3, z - 10), new Vec3(x + 10, 3, z + 10)},
                    {new Vec3(x - 10, -7, z), new Vec3(x + 10, 13, z)},
                    {new Vec3(-20, 3.5, z), new Vec3(20, 3.5, z)},
                };
                for (Vec3[] s : segments) {
                    assertEquals(plainWalk(s[0], s[1], null, grid), fastWalk(s[0], s[1], null, grid, bounds),
                        s[0] + " -> " + s[1]);
                }
            }
        }
    }

    @Test
    void aRayMissingTheBoundsIsNotWalked() {
        int[] bounds = {0, 0, 0, 3, 3, 3};
        assertFalse(ConstellationOcclusion.touches(new Vec3(10, 10, 10), new Vec3(10, 74, 10), bounds));
        assertTrue(ConstellationOcclusion.touches(new Vec3(1, 1, 1), new Vec3(1, 65, 1), bounds), "starts inside");
        assertTrue(ConstellationOcclusion.touches(new Vec3(-30, 2, 2), new Vec3(30, 2, 2), bounds), "passes through");
        assertTrue(ConstellationOcclusion.touches(new Vec3(4.5, -5, 2), new Vec3(4.5, 5, 2), bounds), "within the margin");
    }

    @Test
    void aWorldCeilingSkipsAndStopsHidingTheSameBlocks() {
        // The world's bounds: the whole reach across, from the floor of the world to the top of the
        // highest section holding a block.
        java.util.Random r = new java.util.Random(2026);
        for (int world = 0; world < 30; world++) {
            Synthetic w = new Synthetic(r, r.nextInt(64) - 32, r.nextInt(64) - 32, r.nextInt(64) - 32, false);
            int[] s = w.sectionBounds();
            int[] bounds = {-1000, -64, -1000, 1000, s[4], 1000};
            for (int i = 0; i < 400; i++) {
                Vec3 from = randomPoint(r, w);
                Vec3 to = randomEnd(r, from);
                net.minecraft.world.phys.AABB body = randomBody(r, from);
                assertEquals(plainWalk(from, to, body, w), fastWalk(from, to, body, w, bounds),
                    "world ray " + from + " -> " + to);
            }
        }
    }

    @Test
    void aRefreshsSlicesCastEveryDirectionOnce() {
        for (int n : new int[] {0, 1, 2, 3, 7, 2275}) {
            int next = 0;
            for (int i = 0; i < ConstellationOcclusion.INTERVAL_TICKS; i++) {
                int[] range = ConstellationOcclusion.sliceOf(n, i, ConstellationOcclusion.INTERVAL_TICKS);
                assertEquals(next, range[0], "slices meet");
                assertTrue(range[1] >= range[0]);
                next = range[1];
            }
            assertEquals(n, next, "and end at the last direction");
        }
    }
}
