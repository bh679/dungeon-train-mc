package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * A player's body while gravity rolls ({@link GravityRoll}): feet toward gravity. Worked out the same way on
 * both sides from the player's position and state, so the server and every client agree with no packet.
 *
 * <ul>
 *   <li><b>Hitbox</b>: collision boxes can't tilt, so the box lies along whichever of the four directions
 *       around the track (down, left, up, right) is nearest gravity, switching at the 45° marks. The box
 *       keeps its centre when it switches ({@code client.GravityWalk} moves the player's position to match).</li>
 *   <li><b>Eyes</b>: from the box centre toward "up" (smoothly, with the roll), kept inside the box.</li>
 *   <li><b>Model</b>: drawn turned by the full roll angle about the box centre ({@code client.GravityBodyRender}).</li>
 * </ul>
 * The player's position is still the "feet" corner the box grows from, along {@link #upAxis}.
 */
public final class GravityBody {

    /** Keeps the eyes this far inside the box. */
    private static final double EYE_MARGIN = 0.05;

    /** Client: whether this world has bands at all (set from the server's sync). */
    private static volatile BooleanSupplier clientTrainWorld = () -> false;
    /** Client: whether a player is inside a dimensional room (only the server knows; sent for the local player). */
    private static volatile Predicate<Player> clientInRoom = p -> false;

    private GravityBody() {}

    public static void setClientHooks(BooleanSupplier trainWorld, Predicate<Player> inRoom) {
        clientTrainWorld = trainWorld;
        clientInRoom = inRoom;
    }

    /**
     * Roll angle the player's body follows, or 0 when it stands normally: off the rolling span, flying,
     * gliding, riding, a spectator, or inside a dimensional room. A dimensional carriage's corridors (on the
     * train and their copy) roll with the train; the room they lead to does not.
     */
    public static double theta(Player p) {
        Level level = p.level();
        if (level == null || !Level.OVERWORLD.equals(level.dimension())) return 0.0;
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return 0.0;
        double theta = GravityRoll.angleAt(p.getX());
        if (theta == 0.0) return 0.0;
        // makeBoundingBox runs inside the player's constructor, before its abilities and game mode exist
        if (p.getAbilities() == null || (p instanceof ServerPlayer sp && sp.gameMode == null)) return 0.0;
        if (p.isSpectator() || p.getAbilities().flying || p.isFallFlying() || p.isPassenger()) return 0.0;
        if (level instanceof ServerLevel server) {
            DungeonTrainWorldData data = DungeonTrainWorldData.get(server);
            if (!data.startsWithTrain()) return 0.0;
            if (PortalCarriageEvents.isInDimensionalRoom(data.dims(), p.getX(), p.getY(), p.getZ())) return 0.0;
        } else {
            if (!clientTrainWorld.getAsBoolean()) return 0.0;
            if (clientInRoom.test(p)) return 0.0;
        }
        return theta;
    }

    /** Which of the four directions the box lies along: 0 standing, 1 on the left wall, 2 on the ceiling, 3 on the right wall. */
    public static int axis(double theta) {
        return Math.floorMod((int) Math.round(theta / (Math.PI / 2)), 4);
    }

    /** Unit "up" of box axis {@code a}: from the feet to the head. */
    public static Vec3 upAxis(int a) {
        return switch (a) {
            case 1 -> new Vec3(0, 0, 1);
            case 2 -> new Vec3(0, -1, 0);
            case 3 -> new Vec3(0, 0, -1);
            default -> new Vec3(0, 1, 0);
        };
    }

    /** The box of a body of width {@code w}, height {@code h} with its feet at {@code feet}, lying along axis {@code a}. */
    public static AABB box(Vec3 feet, double w, double h, int a) {
        double r = w / 2.0;
        Vec3 up = upAxis(a);
        Vec3 head = feet.add(up.scale(h));
        return new AABB(Math.min(feet.x, head.x), Math.min(feet.y, head.y), Math.min(feet.z, head.z),
                Math.max(feet.x, head.x), Math.max(feet.y, head.y), Math.max(feet.z, head.z))
                .inflate(up.x == 0 ? r : 0, up.y == 0 ? r : 0, up.z == 0 ? r : 0);
    }

    /** Box centre for feet at {@code feet}. */
    public static Vec3 center(Vec3 feet, double h, int a) {
        return feet.add(upAxis(a).scale(h / 2.0));
    }

    /** Feet position that puts a box of axis {@code a} at centre {@code c}. */
    public static Vec3 feetFor(Vec3 c, double h, int a) {
        return c.subtract(upAxis(a).scale(h / 2.0));
    }

    /**
     * Eye position: from the box centre {@code eyeHeight − h/2} toward "up" at roll {@code theta}, clamped inside
     * the box so the camera never pokes through a wall.
     */
    public static Vec3 eye(Vec3 feet, double w, double h, double eyeHeight, double theta) {
        int a = axis(theta);
        Vec3 c = center(feet, h, a);
        double[] d = GravityRoll.direction(theta);
        double k = eyeHeight - h / 2.0;
        Vec3 e = c.add(-d[0] * k, -d[1] * k, -d[2] * k);
        AABB b = box(feet, w, h, a).deflate(EYE_MARGIN);
        return new Vec3(clamp(e.x, b.minX, b.maxX), clamp(e.y, b.minY, b.maxY), clamp(e.z, b.minZ, b.maxZ));
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
