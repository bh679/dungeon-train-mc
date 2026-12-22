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
import java.util.function.ToDoubleBiFunction;

/**
 * A player's body while gravity rolls ({@link GravityRoll}): feet toward gravity. Worked out the same way on
 * both sides from the player's position and state, so the server and every client agree with no packet.
 *
 * <ul>
 *   <li><b>Hitbox</b>: collision boxes can't tilt, so the box is the one around the turned body, sized
 *       continuously by the angle and anchored at its bottom centre like vanilla's ({@link #box}).</li>
 *   <li><b>Eyes</b>: eye height from the feet along "up" ({@link #eye}).</li>
 *   <li><b>Model</b>: drawn turned by the roll about the feet ({@code client.GravityBodyRender}).</li>
 * </ul>
 * The player's position stays the box's bottom centre; the feet sit at {@link #feetOffset} from it.
 */
public final class GravityBody {

    /** Client: whether this world has bands at all (set from the server's sync). */
    private static volatile BooleanSupplier clientTrainWorld = () -> false;
    /** Client: whether a player is inside a dimensional room (only the server knows; sent for the local player). */
    private static volatile Predicate<Player> clientInRoom = p -> false;

    private GravityBody() {}

    /** Client: the local player's body roll, eased after a sudden change of {@link #theta} (see {@link #bodyTheta}). */
    private static volatile ToDoubleBiFunction<Player, Double> clientBody = (p, raw) -> raw;

    public static void setClientHooks(BooleanSupplier trainWorld, Predicate<Player> inRoom,
                                      ToDoubleBiFunction<Player, Double> body) {
        clientTrainWorld = trainWorld;
        clientInRoom = inRoom;
        clientBody = body;
    }

    /**
     * The roll the body's hitbox, eyes and model follow. The same as {@link #theta}, except on the local
     * player's client after it changes suddenly (flying, gliding, riding, a dimensional room's doorway): there
     * the body turns to it over about a second ({@code client.GravityWalk}), so its box never jumps into what
     * it stands on. Gravity itself ({@link #theta}) changes at once.
     */
    public static double bodyTheta(Player p) {
        double raw = theta(p);
        Level level = p.level();
        return level != null && level.isClientSide() ? clientBody.applyAsDouble(p, raw) : raw;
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

    /**
     * The hitbox at body roll {@code theta} for a player at {@code pos}: the box around the body turned by
     * {@code theta}, {@code h|cos θ| + w|sin θ|} tall and {@code h|sin θ| + w|cos θ|} wide across the track.
     *
     * <p><b>The position stays the box's bottom centre, as in vanilla.</b> Sable builds its own collision shape
     * for a player from the position on exactly that assumption; a box placed any other way around the position
     * (feet in the middle of a lying body) has Sable's shape and the real one disagree, and Sable shoves the
     * player every tick to reconcile them. So the box keeps vanilla's anchor and only its size turns with the
     * body; the body itself turns about its feet inside it ({@link #feetOffset}).</p>
     *
     * <p><b>Continuous in the angle.</b> At 0 it is vanilla's box; it widens and shortens smoothly through
     * 1.7 × 1.7 at 45° to lying at 90°, and is vanilla's box again upside down. As the train rides along it
     * changes by a ten-thousandth of a block a tick, so it never reaches suddenly into the floor or a carriage
     * wall, which neither side could check for (the train's blocks are Sable's).</p>
     */
    public static AABB box(Vec3 pos, double w, double h, double theta) {
        double c = Math.abs(Math.cos(theta)), s = Math.abs(Math.sin(theta));
        double ys = h * c + w * s, zs = h * s + w * c, r = w / 2.0;
        return new AABB(pos.x - r, pos.y, pos.z - zs / 2.0, pos.x + r, pos.y + ys, pos.z + zs / 2.0);
    }

    /**
     * Where the body's feet are, from the position, at roll {@code theta}: the body turned about its feet fills
     * {@link #box} exactly. At 0 the feet are the position; upside down they are at the top of the box.
     */
    public static Vec3 feetOffset(double w, double h, double theta) {
        double c = Math.cos(theta), s = Math.sin(theta), r = w / 2.0;
        // body corners relative to its feet: a·(c, s) + b·(−s, c), a ∈ {0, h}, b ∈ {−r, r}
        double minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (double a : new double[] {0.0, h}) {
            for (double b : new double[] {-r, r}) {
                minY = Math.min(minY, a * c - b * s);
                double z = a * s + b * c;
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
        }
        return new Vec3(0.0, -minY, -(minZ + maxZ) / 2.0);
    }

    /** Eye position for a player at {@code pos}: {@code eyeHeight} from the feet along "up" at body roll {@code theta}. */
    public static Vec3 eye(Vec3 pos, double w, double h, double eyeHeight, double theta) {
        return pos.add(feetOffset(w, h, theta)).add(0.0, eyeHeight * Math.cos(theta), eyeHeight * Math.sin(theta));
    }

}
