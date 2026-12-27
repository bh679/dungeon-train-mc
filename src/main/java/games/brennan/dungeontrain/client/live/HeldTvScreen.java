package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import games.brennan.dungeontrain.compat.vista.TvItems;
import net.mehvahdjukaar.vista.client.renderer.TvBlockEntityRenderer;
import net.mehvahdjukaar.vista.common.tv.IntAnimationState;
import net.mehvahdjukaar.vista.common.tv.TVBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The screen of a hand-held Vista TV that is switched on ({@link TvItems#isOn}): the live feed drawn
 * on the item's front face, and a pose that turns that face toward the camera.
 *
 * <p>Vista's item renderer draws the TV as its block model and, for a TV worn on the head, paints a
 * smile where the screen is. {@code mixin/vista/TvItemRendererMixin} calls {@link #pose} before that
 * and {@link #draw} after it, in the hand contexts only. The screen quad sits exactly where Vista's
 * smile does, on the north face; the picture is the same shared decode every TV in the world shows:
 * {@link LiveFeedSource#SECOND} for a set that remembers Stream 2 ({@link TvItems#stream}), else
 * {@link LiveFeedSource#MAIN}.</p>
 *
 * <p>The item model shows the set edge-on (yaw 45° right hand, 225° left hand), which is why a plain
 * block item never showed its screen. {@link #poseFor} spins the set about its centre so the front
 * faces the viewer, then tips it back a little the way one holds a phone; the numbers are per
 * context and were tuned in-game.</p>
 */
public final class HeldTvScreen {

    /** Yaw about Y (degrees), pitch about X (degrees), then a translate, applied at the block centre. */
    public record Pose(float yaw, float pitch, float dx, float dy, float dz) {
        public static final Pose NONE = new Pose(0, 0, 0, 0, 0);
    }

    /**
     * Picked by eye from a ten-pose sheet (2026-10-11): the main hand close and a touch outward, the
     * offhand square-on and lifted. Translations are in item units (the model scales them by 0.4).
     */
    static final Pose FIRST_PERSON_RIGHT = new Pose(105f, -15f, -0.2f, 0.8f, -0.3f);
    static final Pose FIRST_PERSON_LEFT = mirrored(new Pose(120f, -10f, 0f, 0.7f, -0.4f));
    /** Third person lays the set down (pitch 75°); a half turn shows the screen to onlookers. */
    static final Pose THIRD_PERSON = new Pose(135f, 0f, 0f, 0f, 0f);

    /** Where Vista paints the head smile: the north face (z = −0.5 from the centre), inset to the bezel, a hair in front. */
    static final float HALF = 0.375f;
    static final float FACE_Z = -0.505f;

    private HeldTvScreen() {}

    /** The contexts the screen shows in: in a hand, first or third person. Head, GUI, ground: no. */
    public static boolean isHandContext(ItemDisplayContext context) {
        return context.firstPerson() || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
            || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    /** True when {@code stack} in {@code context} gets a screen and a pose. */
    public static boolean shows(ItemStack stack, ItemDisplayContext context) {
        return isHandContext(context) && TvItems.isOn(stack);
    }

    /** Dev seam: a right-hand pose that replaces the constants while set ({@code HeldTvPosePuppet}). */
    @Nullable private static volatile Pose override;

    public static void setOverride(@Nullable Pose rightHand) {
        override = rightHand;
    }

    /**
     * The left hand is the right hand mirrored: vanilla already flips the model for the left hand, so
     * the same yaw turns that screen to the viewer too; only the sideways nudge flips (seen in-game:
     * a 45° yaw sweep put both screens square-on at the same angle).
     */
    static Pose mirrored(Pose right) {
        return new Pose(right.yaw(), right.pitch(), -right.dx(), right.dy(), right.dz());
    }

    public static Pose poseFor(ItemDisplayContext context) {
        Pose o = override;
        if (o != null && context.firstPerson()) {
            return context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND ? o : mirrored(o);
        }
        return switch (context) {
            case FIRST_PERSON_RIGHT_HAND -> FIRST_PERSON_RIGHT;
            case FIRST_PERSON_LEFT_HAND -> FIRST_PERSON_LEFT;
            case THIRD_PERSON_LEFT_HAND, THIRD_PERSON_RIGHT_HAND -> THIRD_PERSON;
            default -> Pose.NONE;
        };
    }

    /** Apply {@link #poseFor} to {@code poseStack}, whose origin is the block centre. */
    public static void pose(ItemDisplayContext context, PoseStack poseStack) {
        Pose p = poseFor(context);
        poseStack.translate(p.dx(), p.dy(), p.dz());
        poseStack.mulPose(Axis.YP.rotationDegrees(p.yaw()));
        poseStack.mulPose(Axis.XP.rotationDegrees(p.pitch()));
    }

    /** The held set shows the second stream: it remembers Stream 2. */
    static boolean showsSecond(ItemStack stack) {
        return showsSecond(TvItems.stream(stack));
    }

    /**
     * The rule of {@link #showsSecond(ItemStack)} on the remembered stream: 2 shows the second stream;
     * 1 and none (0) the first, as a placed TV comes on. One screen, so "both" is the first.
     */
    static boolean showsSecond(int stream) {
        return stream == 2;
    }

    /**
     * Draw {@code stack}'s stream on the front face. {@code poseStack}'s origin is the block centre, as
     * Vista leaves it after its own render; {@code light} is the item's packed light, whose sky half is
     * kept and whose block half is forced to full — a screen glows. The second stream's source shows
     * the first while nobody is on the second, so the screen never goes dark over it.
     */
    public static void draw(ItemStack stack, PoseStack poseStack, MultiBufferSource buffer, int light) {
        Minecraft mc = Minecraft.getInstance();
        int tick = mc.player != null ? mc.player.tickCount : 0;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        LiveFeedSource source = showsSecond(stack) ? LiveFeedSource.SECOND : LiveFeedSource.MAIN;
        // Fully faded on, no snow: Vista's staticAnim is the CRT shader's NoiseIntensity, and 1 is pure static.
        VertexConsumer vc = source.screenConsumer(buffer, TVBlockEntity.MIN_SCREEN_PIXEL_SIZE_VEC,
            tick, partial, false, IntAnimationState.MAX_ANIM, IntAnimationState.NO_ANIM);
        poseStack.pushPose();
        poseStack.translate(0, 0, FACE_Z);
        int glow = LightTexture.pack(15, LightTexture.sky(light));
        TvBlockEntityRenderer.addQuad(vc, poseStack, -HALF, -HALF, HALF, HALF, glow);
        if (OfflinePrompt.take()) OfflinePrompt.drawInWorld(poseStack, buffer, 2 * HALF, 2 * HALF);
        poseStack.popPose();
    }
}
