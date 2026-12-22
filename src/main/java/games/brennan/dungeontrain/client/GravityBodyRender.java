package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.worldgen.GravityBody;
import games.brennan.dungeontrain.worldgen.GravityFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Draws a player turned with gravity ({@link GravityBody}): feet toward gravity, turned by the full roll
 * angle about the middle of their hitbox. While drawn, the player's head and body angles are swapped for the
 * ones in their own turned frame, so they look where they really look; Post puts the world angles back.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class GravityBodyRender {

    /** World angles to restore after drawing: yBodyRot, yBodyRotO, yHeadRot, yHeadRotO, xRot, xRotO. */
    private static final Map<Player, float[]> SAVED = new IdentityHashMap<>();

    private GravityBodyRender() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPre(RenderPlayerEvent.Pre event) {
        if (event.isCanceled()) return;
        Player p = event.getEntity();
        double theta = GravityBody.theta(p);
        if (theta == 0.0) return;
        int a = GravityBody.axis(theta);
        double h = p.getBbHeight();
        Vec3 toCenter = GravityBody.upAxis(a).scale(h / 2.0);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(toCenter.x, toCenter.y, toCenter.z);
        pose.mulPose(Axis.XP.rotation((float) theta));
        pose.translate(0.0, -h / 2.0, 0.0);

        float[] w = {p.yBodyRot, p.yBodyRotO, p.yHeadRot, p.yHeadRotO, p.getXRot(), p.xRotO};
        SAVED.put(p, w);
        double[] head = GravityFrame.localLook(theta, w[2], w[4]);
        double[] headO = GravityFrame.localLook(theta, w[3], w[5]);
        p.yHeadRot = (float) head[0];
        p.yHeadRotO = (float) headO[0];
        p.setXRot((float) head[1]);
        p.xRotO = (float) headO[1];
        p.yBodyRot = (float) head[0] + (w[0] - w[2]);
        p.yBodyRotO = (float) headO[0] + (w[1] - w[3]);
    }

    @SubscribeEvent
    public static void onPost(RenderPlayerEvent.Post event) {
        Player p = event.getEntity();
        float[] w = SAVED.remove(p);
        if (w == null) return;
        p.yBodyRot = w[0];
        p.yBodyRotO = w[1];
        p.yHeadRot = w[2];
        p.yHeadRotO = w[3];
        p.setXRot(w[4]);
        p.xRotO = w[5];
        event.getPoseStack().popPose();
    }
}
