package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.worldgen.GravityFrame;
import games.brennan.dungeontrain.worldgen.GravityRoll;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;

/**
 * Client half of the gravity roll ({@link GravityRoll}): turns the local player's gravity around the track
 * and rolls the camera with it. Player movement is client-authoritative, so this is done here, like
 * {@code SphereGravityClient}; the server only keeps its flight check quiet.
 *
 * <p>Each tick vanilla's down pull is cancelled and the rolled pull added, at the player's own gravity
 * strength, everywhere (carriages included). Off for spectators, creative flight, elytra gliding, riders
 * and dimensional carriages. The camera rolls so the floor on screen sits toward gravity as seen from where
 * the player looks: fully when looking along the track, not at all when looking straight across it.</p>
 *
 * <p>Walking, mouse look and standing on floors, walls and ceilings are {@link GravityWalk}'s; this class
 * starts it each tick, turns the camera with it and turns vanilla's jump to push away from gravity.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class GravityRollClient {

    private GravityRollClient() {}

    /** Before the player moves: start, keep or stop the gravity frame ({@link GravityWalk}). */
    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.isPaused()) return;
        GravityWalk.update(player, applies(player));
    }

    /**
     * After the player moved: when {@link GravityWalk} did not move them (swimming, a ladder), vanilla pulled
     * them down, so swap that pull for one along the roll.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.isPaused()) return;
        if (GravityWalk.consumeWalked() || !applies(player)) return;
        double theta = GravityRoll.angleAt(player.getX());
        if (theta == 0.0) return;
        double g = player.getGravity();
        if (!(g > 0.0)) return;
        double[] dir = GravityRoll.direction(theta);
        Vec3 v = player.getDeltaMovement();
        player.setDeltaMovement(v.x + g * dir[0], v.y + g * (dir[1] + 1.0), v.z + g * dir[2]);
    }

    /** Vanilla's jump, turned to push away from gravity instead of straight up (off a floor, wall or ceiling). */
    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || !applies(player)) return;
        double theta = GravityRoll.angleAt(player.getX());
        if (theta == 0.0) return;
        Vec3 v = player.getDeltaMovement();
        // vanilla set the vertical speed to its jump power (block factor and Jump Boost included):
        // take it back out, then jump that hard along "up"
        double power = v.y;
        double[] j = GravityRoll.jumpVelocity(v.x, 0.0, v.z, GravityRoll.direction(theta), power);
        player.setDeltaMovement(j[0], j[1], j[2]);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Entity view = event.getCamera().getEntity();
        if (!(view instanceof LocalPlayer player) || !applies(player)) return;
        double x = Mth.lerp(event.getPartialTick(), player.xo, player.getX());
        double theta = GravityRoll.angleAt(x);
        if (theta == 0.0) return;
        if (GravityWalk.isActive()) {
            double[] a = GravityFrame.cameraAngles(theta, GravityWalk.localYaw(), GravityWalk.localPitch());
            event.setYaw((float) a[0]);
            event.setPitch((float) a[1]);
            event.setRoll(event.getRoll() + (float) a[2]);
            return;
        }
        event.setRoll(event.getRoll() + (float) rollDegrees(theta, event.getYaw()));
    }

    /**
     * Screen roll for gravity at {@code theta} seen at camera yaw {@code yawDeg}: the angle of gravity's
     * projection onto the screen plane (pitch ignored). Looking along +X it is {@code theta}, looking back
     * it is {@code -theta}, and it fades through to none looking straight across the track. Continuous
     * everywhere except the single point where gravity points along the view (looking across at 90°).
     */
    static double rollDegrees(double theta, float yawDeg) {
        // Minecraft yaw: 0 faces +Z, -90 faces +X; cos of the angle between the view and +X
        double along = -Math.sin(Math.toRadians(yawDeg));
        return Math.toDegrees(Math.atan2(Math.sin(theta) * along, Math.cos(theta)));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        GravityWalk.reset();
    }

    private static boolean applies(LocalPlayer player) {
        if (!Level.OVERWORLD.equals(player.level().dimension())) return false;
        if (!ClientUpsideDownBand.startsWithTrain()) return false;
        if (player.isSpectator() || player.getAbilities().flying || player.isFallFlying() || player.isPassenger()) return false;
        return !ClientUpsideDownBand.isInPortalTwinSpace(player.getBlockX(), player.getBlockY());
    }
}
