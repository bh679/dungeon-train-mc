package games.brennan.dungeontrain.client.live.cinematic;

import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import games.brennan.dungeontrain.client.snapshot.CarriageOcclusion;
import games.brennan.dungeontrain.client.snapshot.SnapshotCamera;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.wind.TrainExposure;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/**
 * Where can an outside camera stand and see the player on the train?
 *
 * <p>Three kinds of place qualify, each with its own camera distances: a whole flatbed (no walls
 * along it, so the camera pulls far back), a roof or coupling pad, and the inside of a carriage
 * beside an open wall (close, and only from the open side). The carriage's own blocks decide, read
 * from its plot as {@link TrainExposure} does, so nothing has to be sent by the server. The train
 * runs along the carriage's local X and its walls are across local Z.</p>
 *
 * <p>A place only says a camera could see the player. {@link #find} then tries each distance on each
 * open side against the terrain, and {@link CinematicShotCamera} checks the carriages themselves
 * every few frames while the shot runs.</p>
 */
public final class CinematicShotFinder {

    /** What kind of visible spot the player is standing in. */
    public enum Place {
        NONE,
        /** Inside a carriage, one side wall open. */
        OPEN_WALL,
        /** On a roof or a coupling pad. */
        ROOF_OR_PAD,
        /** On a flatbed with nothing standing along it. */
        FLATBED
    }

    /** A camera spot, in the carriage's own frame so it rides with the train. */
    public record Plan(Place place, ClientSubLevel carriage, Vector3d cameraLocal, Vector3d anchorLocal,
                       int side, double distance, boolean wide) {}

    /** What the block scan found around the player. */
    record Scan(Place place, boolean leftOpen, boolean rightOpen) {
        static final Scan NONE = new Scan(Place.NONE, false, false);
    }

    /** Somewhere on the train a shot could frame: where the player stands, or where they are heading. */
    record Spot(ClientSubLevel carriage, Vector3d feet, Scan scan) {}

    private static final double[] FLATBED_DISTANCES = {18, 14, 10};
    private static final double[] ROOF_DISTANCES = {10, 7};
    private static final double[] OPEN_WALL_DISTANCES = {7, 5};
    /**
     * Far shots, furthest first: the train in its landscape. Each far shot starts at one of these,
     * picked at random, and steps down the list when the land is in the way.
     */
    private static final double[] WIDE_FLATBED_DISTANCES = {45, 35, 25};
    private static final double[] WIDE_ROOF_DISTANCES = {45, 35, 25};
    private static final double[] WIDE_OPEN_WALL_DISTANCES = {25, 18};

    /** A camera with less clear air than this between it and the player is no shot. */
    static final double MIN_CLEAR = 4.0;
    /** Terrain may shorten a distance to this share of what was asked before the next one is tried. */
    private static final double KEEP_SHARE = 0.75;
    /** A shot starts only with this much of the way ahead clear, so it lasts (6 s at train speed). */
    static final double START_AHEAD = 12.0;
    /** Before a start, the view to the player is tried from this many blocks apart along that way. */
    private static final double START_AHEAD_STEP = 4.0;
    /** A running shot is cut only when land is this close in front of the camera (1 s at train speed). */
    static final double CUT_AHEAD = 2.0;

    /** How far across the carriage a wall is looked for, as {@code TrainExposure.WALL_SCAN}. */
    private static final int WALL_SCAN = 8;
    /** Chest and eye height: a low railing does not hide the player, a wall does. */
    private static final double[] SIDE_ROWS = {1.0, 1.7};
    /** A flatbed is clear this far along the train each way from the player, sampled every other block. */
    private static final int ALONG_REACH = 6;
    private static final int ALONG_STEP = 2;
    private static final int DECK_SCAN = 6;

    private CinematicShotFinder() {}

    /** Dev probe only: above zero, every wide shot is tried at exactly this distance. */
    static volatile double probeWideDistance;

    static double[] distancesFor(Place place, boolean wide) {
        if (!wide) return distancesFor(place);
        if (probeWideDistance > 0 && place != Place.NONE) return new double[] {probeWideDistance};
        return switch (place) {
            case FLATBED -> WIDE_FLATBED_DISTANCES;
            case ROOF_OR_PAD -> WIDE_ROOF_DISTANCES;
            case OPEN_WALL -> WIDE_OPEN_WALL_DISTANCES;
            case NONE -> new double[0];
        };
    }

    /** The far distances from entry {@code pick} down: the random start, then the nearer fallbacks. */
    static double[] wideFrom(Place place, int pick) {
        double[] all = distancesFor(place, true);
        if (all.length == 0) return all;
        return java.util.Arrays.copyOfRange(all, Math.floorMod(pick, all.length), all.length);
    }

    static double[] distancesFor(Place place) {
        return switch (place) {
            case FLATBED -> FLATBED_DISTANCES;
            case ROOF_OR_PAD -> ROOF_DISTANCES;
            case OPEN_WALL -> OPEN_WALL_DISTANCES;
            case NONE -> new double[0];
        };
    }

    /**
     * The kind of place, from what the blocks say.
     *
     * @param onTrain    standing over the carriage's deck
     * @param covered    between both walls or under a roof ({@code TrainExposure.Result.UNDER_COVER})
     * @param leftOpen   no wall on the local -Z side at chest and eye height
     * @param rightOpen  the same on the +Z side
     * @param clearAlong both sides stay open, over a deck, along the train from here
     * @param roomBelow  there is a room under the deck (so this is a roof, not a flatbed)
     */
    static Place place(boolean onTrain, boolean covered, boolean leftOpen, boolean rightOpen,
                       boolean clearAlong, boolean roomBelow) {
        if (!onTrain || (!leftOpen && !rightOpen)) return Place.NONE;
        if (covered) return Place.OPEN_WALL;
        if (clearAlong && leftOpen && rightOpen && !roomBelow) return Place.FLATBED;
        return Place.ROOF_OR_PAD;
    }

    /** The carriage under the player, or null. Tick time. */
    @Nullable
    static ClientSubLevel carriageUnder(ClientLevel level, LocalPlayer player) {
        SubLevel sub = TrainExposure.subLevelUnder(level, player);
        return sub instanceof ClientSubLevel client && !client.isRemoved() ? client : null;
    }

    /** Tick time: what kind of place the player is in on {@code carriage}. */
    static Scan scan(ClientSubLevel carriage, LocalPlayer player) {
        return scan(carriage, player, feetLocal(carriage, player));
    }

    /** {@link #scan(ClientSubLevel, LocalPlayer)} as if the player stood at {@code feet}, in the carriage's frame. */
    static Scan scan(ClientSubLevel carriage, LocalPlayer player, Vector3d feet) {
        LevelPlot plot = carriage.getPlot();
        if (plot == null) return Scan.NONE;
        TrainExposure.Result cover =
            TrainExposure.classifyCover(plot, feet, player.getBbWidth() / 2.0, player.getEyeHeight());
        if (cover == TrainExposure.Result.NOT_ON_TRAIN) return Scan.NONE;
        // Tunnels, bridges and overhangs: no room for a camera, and nothing to see.
        Vec3 eyes = toWorld(carriage, new Vector3d(feet.x, feet.y + player.getEyeHeight(), feet.z));
        if (TrainExposure.underTerrain(player.level(), eyes.x, eyes.y, eyes.z)) return Scan.NONE;
        boolean left = sideOpen(plot, feet.x, feet.y, feet.z, -1);
        boolean right = sideOpen(plot, feet.x, feet.y, feet.z, 1);
        boolean covered = cover == TrainExposure.Result.UNDER_COVER;
        boolean along = !covered && clearAlong(plot, feet);
        boolean room = !covered && roomBelow(plot, feet);
        return new Scan(place(true, covered, left, right, along, room), left, right);
    }

    /**
     * Tick time: a camera spot with clear air to the player, or null. {@code preferSide} (-1 or 1) is
     * tried first where both sides are open, so shots alternate sides. {@code wide} asks for the far
     * distances only: the caller falls back to a close shot when the land allows none.
     */
    @Nullable
    public static Plan find(ClientLevel level, LocalPlayer player, int preferSide, boolean wide) {
        ClientSubLevel carriage = carriageUnder(level, player);
        if (carriage == null) return null;
        Vector3d here = feetLocal(carriage, player);
        return find(level, player, new Spot(carriage, here, scan(carriage, player, here)), preferSide, wide, false);
    }

    /**
     * Tick time: a camera spot with clear air to {@code spot}, whether or not the player is there yet; or null.
     * {@code pastCarriages} also asks that no carriage block stands between, which the camera itself only
     * finds out once the shot runs.
     */
    @Nullable
    static Plan find(ClientLevel level, LocalPlayer player, Spot spot, int preferSide, boolean wide,
                     boolean pastCarriages) {
        ClientSubLevel carriage = spot.carriage();
        Scan scan = spot.scan();
        if (scan.place() == Place.NONE) return null;
        Vector3d feet = spot.feet();
        Vec3 chest = toWorld(carriage, new Vector3d(feet.x, feet.y + player.getBbHeight() * 0.6, feet.z));

        int first = preferSide >= 0 ? 1 : -1;
        double[] distances = wide
                ? wideFrom(scan.place(), ThreadLocalRandom.current().nextInt(8))
                : distancesFor(scan.place());
        for (int side : new int[] {first, -first}) {
            if (side < 0 ? !scan.leftOpen() : !scan.rightOpen()) continue;
            for (double distance : distances) {
                Vector3d wantLocal = cameraLocal(scan.place(), feet, side, distance, wide);
                Vec3 want = toWorld(carriage, wantLocal);
                Vec3 clear = SnapshotCamera.clipTowardOpenAir(level, player, chest, want);
                double reach = clear.distanceTo(chest);
                if (reach < Math.max(MIN_CLEAR, distance * KEEP_SHARE)) continue;
                if (!wayAheadClear(level, player, carriage, chest, clear)) continue;
                Vector3d cameraLocal = toLocal(carriage, clear);
                if (pastCarriages && !carriagesClear(level, player, carriage, feet, cameraLocal)) continue;
                return new Plan(scan.place(), carriage, cameraLocal, new Vector3d(feet), side, reach, wide);
            }
        }
        return null;
    }

    /** Tick time: no land about to reach the camera. It rides with the train, so the land comes at it. */
    static boolean cameraClear(ClientLevel level, LocalPlayer player, ClientSubLevel carriage, Vector3d cameraLocal) {
        Vec3 camera = toWorld(carriage, cameraLocal);
        return unblocked(level, player, camera, camera.add(forward(carriage).scale(CUT_AHEAD)));
    }

    /** Tick time: no land between the camera and someone standing at {@code feet} right now. */
    static boolean sightClear(ClientLevel level, LocalPlayer player, ClientSubLevel carriage, Vector3d feet,
                              Vector3d cameraLocal) {
        Vec3 chest = toWorld(carriage, new Vector3d(feet.x, feet.y + player.getBbHeight() * 0.6, feet.z));
        return unblocked(level, player, chest, toWorld(carriage, cameraLocal));
    }

    /** Tick time: no carriage block between the camera and someone standing at {@code feet}. */
    static boolean carriagesClear(ClientLevel level, LocalPlayer player, ClientSubLevel carriage, Vector3d feet,
                                  Vector3d cameraLocal) {
        Vec3 at = toWorld(carriage, feet);
        return !CarriageOcclusion.blocked(
            CarriageOcclusion.gatherNearby(level, at, CinematicShotCamera.OCCLUSION_RADIUS, 1.0f),
            toWorld(carriage, cameraLocal),
            at.add(0, player.getBbHeight() * 0.6, 0),
            at.add(0, player.getEyeHeight() * 0.85, 0));
    }

    /** Where the train will carry them over the next seconds: room for the camera, and the player in view. */
    private static boolean wayAheadClear(ClientLevel level, LocalPlayer player, ClientSubLevel carriage,
                                         Vec3 chest, Vec3 camera) {
        Vec3 forward = forward(carriage);
        if (!unblocked(level, player, camera, camera.add(forward.scale(START_AHEAD)))) return false;
        for (double ahead = START_AHEAD_STEP; ahead <= START_AHEAD; ahead += START_AHEAD_STEP) {
            Vec3 on = forward.scale(ahead);
            if (!unblocked(level, player, chest.add(on), camera.add(on))) return false;
        }
        return true;
    }

    /** The train's own forward: local +X turned into the world. */
    private static Vec3 forward(ClientSubLevel carriage) {
        Vector3d origin = carriage.logicalPose().transformPosition(new Vector3d(0, 0, 0));
        Vector3d ahead = carriage.logicalPose().transformPosition(new Vector3d(1, 0, 0));
        return new Vec3(ahead.x - origin.x, ahead.y - origin.y, ahead.z - origin.z).normalize();
    }

    private static boolean unblocked(ClientLevel level, LocalPlayer player, Vec3 from, Vec3 to) {
        return SnapshotCamera.clipTowardOpenAir(level, player, from, to).distanceToSqr(to) < 1.0e-4;
    }

    /**
     * Where the camera goes for a place: out to the side, a little behind the player along the train
     * and above them. Beside an open wall it stays near eye level, to see in under the roof.
     */
    static Vector3d cameraLocal(Place place, Vector3d feet, int side, double distance, boolean wide) {
        if (!wide) return cameraLocal(place, feet, side, distance);
        // Wide: higher and further behind along the train, so several carriages are in frame.
        if (place == Place.OPEN_WALL) {
            return new Vector3d(feet.x - distance * 0.4, feet.y + 2.0, feet.z + side * distance);
        }
        return new Vector3d(feet.x - distance * 0.5, feet.y + 3.0 + distance * 0.25, feet.z + side * distance);
    }

    static Vector3d cameraLocal(Place place, Vector3d feet, int side, double distance) {
        if (place == Place.OPEN_WALL) {
            return new Vector3d(feet.x - distance * 0.2, feet.y + 1.4, feet.z + side * distance);
        }
        return new Vector3d(feet.x - distance * 0.35, feet.y + 2.0 + distance * 0.15, feet.z + side * distance);
    }

    static Vector3d feetLocal(SubLevel carriage, LocalPlayer player) {
        return carriage.logicalPose().transformPositionInverse(
            new Vector3d(player.getX(), player.getY() + 0.05, player.getZ()));
    }

    static Vec3 toWorld(SubLevel carriage, Vector3d local) {
        Vector3d w = carriage.logicalPose().transformPosition(new Vector3d(local));
        return new Vec3(w.x, w.y, w.z);
    }

    static Vector3d toLocal(SubLevel carriage, Vec3 world) {
        return carriage.logicalPose().transformPositionInverse(new Vector3d(world.x, world.y, world.z));
    }

    /** No wall towards {@code side} at chest and eye height. */
    private static boolean sideOpen(LevelPlot plot, double x, double y, double z, int side) {
        for (double rise : SIDE_ROWS) {
            for (int step = 1; step <= WALL_SCAN; step++) {
                if (solid(plot, BlockPos.containing(x, y + rise, z + side * step))) return false;
            }
        }
        return true;
    }

    /** Along the train from the player: a deck underfoot and both sides open, at nearly every sample. */
    private static boolean clearAlong(LevelPlot plot, Vector3d feet) {
        int samples = 0;
        int clear = 0;
        for (int dx = -ALONG_REACH; dx <= ALONG_REACH; dx += ALONG_STEP) {
            double x = feet.x + dx;
            if (!deckUnder(plot, x, feet.y, feet.z)) continue; // past the end of the carriage
            samples++;
            if (sideOpen(plot, x, feet.y, feet.z, -1) && sideOpen(plot, x, feet.y, feet.z, 1)
                && !solid(plot, BlockPos.containing(x, feet.y + 1.7, feet.z))) {
                clear++;
            }
        }
        return samples >= 3 && clear == samples;
    }

    static boolean deckUnder(LevelPlot plot, double x, double y, double z) {
        BlockPos column = BlockPos.containing(x, y, z);
        for (int dy = 0; dy <= 3; dy++) {
            if (solid(plot, column.below(dy))) return true;
        }
        return false;
    }

    /** Under the deck the player stands on: two or more blocks of air, then a floor. A roof, not a flatbed. */
    private static boolean roomBelow(LevelPlot plot, Vector3d feet) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(feet.x, feet.y, feet.z).mutable();
        int dy = 0;
        while (dy <= 3 && !solid(plot, pos)) { pos.move(0, -1, 0); dy++; }
        if (!solid(plot, pos)) return false;
        while (dy <= DECK_SCAN && solid(plot, pos)) { pos.move(0, -1, 0); dy++; }
        int air = 0;
        while (dy <= DECK_SCAN + 4 && !solid(plot, pos)) { pos.move(0, -1, 0); dy++; air++; }
        return air >= 2 && solid(plot, pos);
    }

    private static boolean solid(LevelPlot plot, BlockPos local) {
        BlockState s = CarriageDeck.blockInPlot(plot, local);
        return !s.isAir() && s.blocksMotion();
    }
}
