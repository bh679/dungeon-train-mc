package games.brennan.dungeontrain.client.constellation;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.joml.Vector3f;

import java.util.List;

/**
 * One frame's crumbling rim ({@link ConstellationCrumble}), worked out once: which cells are night,
 * which of those lie on the picture, where every cell corner sits on the patch, and the crack's tear.
 * The frame's passes (sky, cloud tint, cloud stamp, a window block's sky) all draw from it, each at
 * its own strength, so the same cells are never worked out twice in a frame.
 *
 * <p>Cells are packed as {@code i, j} pairs. Render thread only.</p>
 *
 * @param frame     the frame this was worked out for ({@link ConstellationSky#newFrame})
 * @param crack     worked out with the crack playing (its tear and reveal), or without
 * @param n         cells run {@code -n .. n-1} each way
 * @param onPic     night cells on the picture
 * @param offPic    night cells drawn as plain night (past the picture, or under it while the crack opens)
 * @param px        corner {@code (i, j)}'s point on the patch, at {@link #corner}; likewise {@code py}, {@code pz}
 * @param picReveal how strongly the picture shows over the night (below 1 while the crack opens)
 * @param tear      the tear's line and spark spots, null with no crack (or no glow)
 * @param tearTime  the clock the sparks roll at ({@link ConstellationTearSpots#roll})
 * @param tearFlow  how the sparks move this frame
 * @param tearGlow  how strongly the tear glows, 0 with no crack
 */
record ConstellationCrumbleCells(long frame, float core, boolean crack, int n, int[] onPic, int[] offPic,
                                 float[] px, float[] py, float[] pz, float picReveal,
                                 ConstellationTearSpots tear, double tearTime, ConstellationCrack.Flow tearFlow,
                                 float tearGlow) {

    /**
     * Work out the rim for a middle of {@code core}.
     *
     * @param op         the crack while it plays, else null
     * @param sq         the picture's sky square ({@code SkyViewAccess.skySquare})
     * @param labelDiscs discs {@code {x, y, radius}} the rim stays solid under (class titles, perk names)
     */
    static ConstellationCrumbleCells workOut(long frame, float core, ConstellationCrack.Opening op,
                                             float[] sq, float gw, float gh, List<float[]> labelDiscs) {
        float cell = ConstellationCrumble.CELL;
        ConstellationCrumble.Shape shape = ConstellationCrumble.shape(core, ConstellationCrumble.clock());
        // Opening: only what the cracks have reached shows, and the picture comes in after them.
        float p = op == null ? 1f : op.progress();
        float[][][] branches = op == null ? null : op.branches();
        int seed = op == null ? 0 : op.seed();
        int n = (int) Math.ceil(Math.max(ConstellationCrumble.extent(core), op == null ? 0f : 2.3f) / cell);
        // Looked away from: the opening shrinks toward its middle, to a share of its full reach.
        float shrunk = op == null || op.size() >= 1f ? -1f
            : ConstellationGaze.shownReach(op.size(), ConstellationSky.starArea(), ConstellationCrumble.extent(core));
        // Which cells are night now: the tear's glow sits just outside them.
        boolean[][] nightCells = op == null ? null : new boolean[2 * n][2 * n];
        // Under a class title or perk name the patch stays solid: the rim crumbles round the words, never through them.
        boolean[][] labels = labelGrid(labelDiscs, n, cell);
        IntArrayList onPic = new IntArrayList(), offPic = new IntArrayList();
        for (int i = -n; i < n; i++) {
            for (int j = -n; j < n; j++) {
                float x0 = i * cell, y0 = j * cell;
                if (!night(i, j, labels[i + n][j + n], shape, shrunk, p, branches, seed)) continue;
                if (nightCells != null) nightCells[i + n][j + n] = true;
                boolean pic = ConstellationSky.onPicture(x0, y0, sq, gw, gh)
                    && ConstellationSky.onPicture(x0 + cell, y0 + cell, sq, gw, gh);
                (pic ? onPic : offPic).add(i);
                (pic ? onPic : offPic).add(j);
                // The picture fades in over night while the crack opens: night under it too.
                if (pic && op != null) {
                    offPic.add(i);
                    offPic.add(j);
                }
            }
        }
        int side = 2 * n + 1;
        float[] px = new float[side * side], py = new float[side * side], pz = new float[side * side];
        Vector3f at = new Vector3f();
        for (int i = -n; i <= n; i++) {
            for (int j = -n; j <= n; j++) {
                ConstellationGeometry.point(i * cell, j * cell, at);
                int k = (i + n) * side + (j + n);
                px[k] = at.x;
                py[k] = at.y;
                pz[k] = at.z;
            }
        }
        ConstellationTearSpots tear = null;
        double time = 0.0;
        float reveal = 1f, glow = 0f;
        if (op != null) {
            reveal = ConstellationCrack.reveal(p);
            glow = ConstellationCrack.glow(op.seconds());
            if (glow > 0f) {
                time = (System.nanoTime() % 3_600_000_000_000L) / 1.0e9;
                tear = ConstellationTearSpots.of(nightCells, n, cell, op.seed());
            }
        }
        return new ConstellationCrumbleCells(frame, core, op != null, n, onPic.toIntArray(), offPic.toIntArray(),
            px, py, pz, reveal, tear, time, ConstellationCrack.flow(), glow);
    }

    /**
     * Is cell {@code (i, j)} night this frame: on the crumble's shape (or under a label, {@code label}),
     * inside a shrunk opening ({@code shrunk} radii, below 0 when not shrunk), and opened by the crack
     * ({@code p} of the way, along {@code branches}, null with no crack)? Each test only drops a cell, so
     * their order changes nothing: the cheap ones go first, and the crack's own test, the costly one,
     * runs only on a cell that would be night without it ({@link ConstellationCrack#opens}).
     */
    static boolean night(int i, int j, boolean label, ConstellationCrumble.Shape shape, float shrunk,
                         float p, float[][][] branches, int seed) {
        if (!label && !ConstellationCrumble.on(i, j, shape)) return false;
        if (shrunk >= 0f && ConstellationCrack.pastShrunkEdge(i, j, shrunk, seed)) return false;
        return branches == null || p >= 1f || ConstellationCrack.opens(i, j, p, branches, seed);
    }

    /**
     * How far {@code (x, y)} (disc radii) is from the nearest night cell: 0 inside the tear, else the
     * distance to its edge. {@code Float.MAX_VALUE} with no night at all.
     */
    float distanceToNight(float x, float y) {
        float cell = ConstellationCrumble.CELL;
        float best = Float.MAX_VALUE;
        for (int[] cells : new int[][] {onPic, offPic}) {
            for (int k = 0; k + 1 < cells.length; k += 2) {
                float x0 = cells[k] * cell, y0 = cells[k + 1] * cell;
                float dx = Math.max(0f, Math.max(x0 - x, x - (x0 + cell)));
                float dy = Math.max(0f, Math.max(y0 - y, y - (y0 + cell)));
                float d = dx * dx + dy * dy;
                if (d < best) {
                    if (d == 0f) return 0f;
                    best = d;
                }
            }
        }
        return best == Float.MAX_VALUE ? best : (float) Math.sqrt(best);
    }

    /** Index of corner {@code (i, j)} in {@link #px}, {@link #py} and {@link #pz}. */
    int corner(int i, int j) {
        return (i + n) * (2 * n + 1) + (j + n);
    }

    /**
     * Which cells of the {@code 2n x 2n} grid have their centre inside any of {@code discs}: the same
     * test as {@link ConstellationSky#inAny} on each cell's centre, but each disc visits only the
     * cells under it.
     */
    static boolean[][] labelGrid(List<float[]> discs, int n, float cell) {
        boolean[][] out = new boolean[2 * n][2 * n];
        for (float[] d : discs) {
            int i0 = Math.max(-n, (int) Math.floor((d[0] - d[2]) / cell) - 1);
            int i1 = Math.min(n - 1, (int) Math.ceil((d[0] + d[2]) / cell) + 1);
            int j0 = Math.max(-n, (int) Math.floor((d[1] - d[2]) / cell) - 1);
            int j1 = Math.min(n - 1, (int) Math.ceil((d[1] + d[2]) / cell) + 1);
            for (int i = i0; i <= i1; i++) {
                float x = i * cell + cell / 2f;
                for (int j = j0; j <= j1; j++) {
                    if (out[i + n][j + n]) continue;
                    float y = j * cell + cell / 2f;
                    float dx = x - d[0], dy = y - d[1];
                    if (dx * dx + dy * dy <= d[2] * d[2]) out[i + n][j + n] = true;
                }
            }
        }
        return out;
    }
}
