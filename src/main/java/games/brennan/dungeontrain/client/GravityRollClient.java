package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client half of the gravity roll ({@link GravityRoll}): turns the local player's gravity around the track
 * and rolls the camera with it. Player movement is client-authoritative, so this is done here, like
 * {@code SphereGravityClient}; the server only keeps its flight check quiet.
 *
 * <p>Each tick vanilla's down pull is cancelled and the rolled pull added, at the player's own gravity
 * strength, everywhere (carriages included). Off for spectators, creative flight, elytra gliding, riders
 * and dimensional carriages. The camera rolls so the floor on screen sits toward gravity as seen from where
 * the player looks: fully when looking along the track, not at all when looking straight across it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class GravityRollClient {

    private GravityRollClient() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.isPaused() || !applies(player)) return;
        double theta = GravityRoll.angleAt(player.getX());
        if (theta == 0.0) return;
        double g = player.getGravity();
        if (!(g > 0.0)) return;
        double[] dir = GravityRoll.direction(theta);
        // vanilla already pulled (0, -g, 0) this tick: swap it for g along the rolled direction
        Vec3 v = player.getDeltaMovement();
        player.setDeltaMovement(v.x + g * dir[0], v.y + g * (dir[1] + 1.0), v.z + g * dir[2]);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Entity view = event.getCamera().getEntity();
        if (!(view instanceof LocalPlayer player) || !applies(player)) return;
        double x = Mth.lerp(event.getPartialTick(), player.xo, player.getX());
        double theta = GravityRoll.angleAt(x);
        if (theta == 0.0) return;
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

    private static boolean applies(LocalPlayer player) {
        if (!Level.OVERWORLD.equals(player.level().dimension())) return false;
        if (!ClientUpsideDownBand.startsWithTrain()) return false;
        if (player.isSpectator() || player.getAbilities().flying || player.isFallFlying() || player.isPassenger()) return false;
        return !ClientUpsideDownBand.isInPortalTwinSpace(player.getBlockX(), player.getBlockY());
    }
}
