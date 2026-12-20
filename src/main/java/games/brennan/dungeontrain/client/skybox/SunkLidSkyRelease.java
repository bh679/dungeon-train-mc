package games.brennan.dungeontrain.client.skybox;

import games.brennan.dungeonperks.client.constellation.ConstellationClient;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.ShaderCompat;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Lets the open perk sky draw over {@link SunkLidSkyPlane}.
 *
 * <p>The perk sky counts a pixel as sky only where the depth is still at the far plane, and the lid
 * plane leaves its own depth there, so the sky was cut off along the plane's edge. By
 * {@code AFTER_WEATHER} the plane has done its job: the attic behind it has already failed the depth
 * test. So while the perk sky is open, the plane's still-visible pixels go back to the far plane.
 * Pixels of anything in front of the plane, skybox blocks included, keep their depth.</p>
 *
 * <p>High priority, to run before Dungeon Perks draws or marks anything at the same stage.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class SunkLidSkyRelease {

    /**
     * Borrowed for this pass and cleared after it. Dungeon Perks uses the same bit later in the frame
     * (the patch's own shape over clouds) and expects it clean; {@link SkyboxHoleReopen#STILL_VISIBLE_BIT}
     * is still needed after the level, by the skybox variants' skies under a shader pack.
     */
    private static final int BIT = 0x10;

    private SunkLidSkyRelease() {}

    /** Release only under an open perk sky, where the punch drew the plane, and where pixels can be marked. */
    static boolean wanted(boolean skyOpen, boolean planePunched, boolean stencil) {
        return skyOpen && planePunched && stencil;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        if (!ConstellationClient.patchOpen()) return;
        Vec3 cam = event.getCamera().getPosition();
        if (!wanted(true, planePunched(cam), SkyboxStencil.isAvailable())) return;

        Matrix4f frustumMatrix = event.getModelViewMatrix();
        Frustum frustum = event.getFrustum();
        SkyboxHoleReopen.run(() -> SunkLidSkyPlane.draw(frustumMatrix, frustum, cam), BIT);
        SkyboxStencil.clearBit(BIT);
        SkyboxStencil.endStencil();
    }

    /** The same gates {@link SkyboxPunchRenderer} puts on the plane. */
    private static boolean planePunched(Vec3 cam) {
        return ClientDisplayConfig.isSkyboxPunchEnabled()
            && ShaderCompat.allows(ShaderCompat.Feature.SKYBOX_BLOCKS)
            && SunkLidSkyPlane.planeY(cam, SunkLidSkyPlane.reach()) != Integer.MIN_VALUE;
    }
}
