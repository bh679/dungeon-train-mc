package games.brennan.dungeontrain.client.live.cinematic;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import games.brennan.dungeontrain.client.live.cinematic.CinematicShotFinder.Place;
import games.brennan.dungeontrain.client.live.cinematic.CinematicShotFinder.Scan;
import games.brennan.dungeontrain.client.live.cinematic.CinematicShotFinder.Spot;
import games.brennan.dungeontrain.ship.CarriageDeck;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import javax.annotation.Nullable;

/**
 * Where is the player walking, and can they be seen from outside once they get there?
 *
 * <p>Carriages join end to end, so only walking along the train counts: its local X. The way ahead is
 * followed block by block, sidestepping to the nearest gap as a player would to reach a door, on into the
 * next carriage. Ladders and jumps to a roof are not predicted.</p>
 */
public final class CinematicApproach {

    /** Walking is judged over this many ticks (half a second), so a stumble or the train's sway evens out. */
    static final int WINDOW = 10;
    /** Slower than this along the train is not heading anywhere (blocks a second). */
    static final double MIN_SPEED = 1.0;
    static final double LOOK_AHEAD_SECONDS = 4.0;
    static final int MAX_AHEAD = 12;
    /** Further than this in one tick is a teleport, not a step. */
    private static final double MAX_STEP = 0.8;
    /** How far to either side a gap is looked for: the room's inside is seven wide at most. */
    static final int SIDESTEP = 3;
    /** A block at foot height can be jumped or is a step; one at these heights stops the player. */
    private static final double[] BODY_ROWS = {1.2, 1.7};

    /** Can the player pass {@code ahead} blocks further on and {@code across} blocks to the side of here? */
    @FunctionalInterface
    interface Passable {
        boolean at(int ahead, int across);
    }

    private static final double[] steps = new double[WINDOW];
    private static int next;
    private static int filled;
    @Nullable private static ClientSubLevel lastCarriage;
    private static double lastX;

    private CinematicApproach() {}

    static void reset() {
        next = 0;
        filled = 0;
        lastCarriage = null;
    }

    /** Once per client tick: remember how far along the train the player walked, the train's own movement left out. */
    static void track(ClientLevel level, LocalPlayer player) {
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(level, player);
        if (carriage == null) {
            reset();
            return;
        }
        double x = CinematicShotFinder.feetLocal(carriage, player).x;
        // Stepping onto the next carriage changes the frame: that tick says nothing, the ones before still do.
        if (carriage == lastCarriage) {
            double step = x - lastX;
            if (Math.abs(step) > MAX_STEP) {
                next = 0;
                filled = 0;
            } else {
                steps[next] = step;
                next = (next + 1) % WINDOW;
                filled = Math.min(WINDOW, filled + 1);
            }
        }
        lastCarriage = carriage;
        lastX = x;
    }

    /** Blocks a second along the train, positive towards its front; 0 until a full window is known. */
    static double speed() {
        return filled < WINDOW ? 0 : speed(steps);
    }

    static double speed(double[] ticks) {
        double sum = 0;
        for (double step : ticks) sum += step;
        return sum / ticks.length * 20.0;
    }

    /** How many blocks ahead to look at this speed; 0 when the player is not going anywhere. */
    static int blocksAhead(double speed) {
        double pace = Math.abs(speed);
        return pace < MIN_SPEED ? 0 : (int) Math.min(MAX_AHEAD, Math.ceil(pace * LOOK_AHEAD_SECONDS));
    }

    /**
     * The side offset at which the player can get one block further, nearest to {@code across} first, or empty
     * when nothing within reach leads on. The cells stepped through sideways must be free too.
     */
    static OptionalInt nextLane(Passable way, int ahead, int across) {
        if (way.at(ahead, across)) return OptionalInt.of(across);
        boolean left = true;
        boolean right = true;
        for (int side = 1; side <= SIDESTEP; side++) {
            left = left && way.at(ahead - 1, across - side);
            if (left && way.at(ahead, across - side)) return OptionalInt.of(across - side);
            right = right && way.at(ahead - 1, across + side);
            if (right && way.at(ahead, across + side)) return OptionalInt.of(across + side);
        }
        return OptionalInt.empty();
    }

    /**
     * Tick time: the spots on the player's way that are open to an outside camera, nearest first. The nearest
     * is often tucked against the end of the carriage they are leaving, so the caller tries the next ones too.
     */
    static List<Spot> spotsAhead(ClientLevel level, LocalPlayer player) {
        double speed = speed();
        int reach = blocksAhead(speed);
        ClientSubLevel here = lastCarriage;
        if (reach == 0 || here == null || here.isRemoved()) return List.of();
        Vector3d feet = CinematicShotFinder.feetLocal(here, player);
        if (CinematicShotFinder.scan(here, player, feet).place() != Place.NONE) return List.of();
        int dir = speed > 0 ? 1 : -1;
        List<ClientSubLevel> train = carriagesAlong(level, player, here, feet, dir * reach);
        Passable way = way(train, here, feet, dir);
        List<Spot> spots = new ArrayList<>();
        int across = 0;
        for (int ahead = 1; ahead <= reach; ahead++) {
            OptionalInt lane = nextLane(way, ahead, across);
            if (lane.isEmpty()) break;
            across = lane.getAsInt();
            Vec3 at = CinematicShotFinder.toWorld(here, new Vector3d(feet.x + dir * ahead, feet.y, feet.z + across));
            Spot spot = spotAt(train, player, at);
            if (spot != null) spots.add(spot);
        }
        return spots;
    }

    private static Passable way(List<ClientSubLevel> train, ClientSubLevel here, Vector3d feet, int dir) {
        return (ahead, across) ->
            passable(train, CinematicShotFinder.toWorld(here, new Vector3d(feet.x + dir * ahead, feet.y, feet.z + across)));
    }

    /** Dev probe: which way to sidestep for the next block along the train, or empty when nothing leads on. */
    static OptionalInt laneNow(ClientLevel level, LocalPlayer player, int dir) {
        ClientSubLevel here = CinematicShotFinder.carriageUnder(level, player);
        if (here == null) return OptionalInt.empty();
        Vector3d feet = CinematicShotFinder.feetLocal(here, player);
        return nextLane(way(carriagesAlong(level, player, here, feet, dir * 2), here, feet, dir), 1, 0);
    }

    @Nullable
    private static Spot spotAt(List<ClientSubLevel> train, LocalPlayer player, Vec3 at) {
        for (ClientSubLevel carriage : train) {
            Vector3d feet = CinematicShotFinder.toLocal(carriage, at);
            LevelPlot plot = carriage.getPlot();
            if (plot == null || !CinematicShotFinder.deckUnder(plot, feet.x, feet.y, feet.z)) continue;
            Scan scan = CinematicShotFinder.scan(carriage, player, feet);
            return scan.place() == Place.NONE ? null : new Spot(carriage, feet, scan);
        }
        return null;
    }

    private static List<ClientSubLevel> carriagesAlong(ClientLevel level, LocalPlayer player, ClientSubLevel here,
                                                       Vector3d feet, int reach) {
        Vec3 end = CinematicShotFinder.toWorld(here, new Vector3d(feet.x + reach, feet.y, feet.z));
        BoundingBox3d box = new BoundingBox3d(
            Math.min(player.getX(), end.x) - 1, player.getY() - 2, Math.min(player.getZ(), end.z) - 1,
            Math.max(player.getX(), end.x) + 1, player.getY() + 2, Math.max(player.getZ(), end.z) + 1);
        List<ClientSubLevel> found = new ArrayList<>();
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(level, box)) {
            if (sub instanceof ClientSubLevel client && !client.isRemoved()) found.add(client);
        }
        return found;
    }

    /** Nothing at body height that would stop the player; a door or gate opens. */
    private static boolean passable(List<ClientSubLevel> train, Vec3 at) {
        for (ClientSubLevel carriage : train) {
            LevelPlot plot = carriage.getPlot();
            if (plot == null) continue;
            Vector3d local = CinematicShotFinder.toLocal(carriage, at);
            for (double rise : BODY_ROWS) {
                BlockState s = CarriageDeck.blockInPlot(plot, BlockPos.containing(local.x, local.y + rise, local.z));
                boolean opens = s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock;
                if (!s.isAir() && s.blocksMotion() && !opens) return false;
            }
        }
        return true;
    }
}
