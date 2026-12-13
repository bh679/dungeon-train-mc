package games.brennan.dungeontrain.client.render.archivebot;

import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/**
 * The ArchiveBot as Brennan approved it (design canvas "Librarian: Bubble + Fishbowl"): a beige
 * all-in-one computer head with a domed glass front and a stepped, rounded back, a reading lamp on
 * top, a small wooden body with a book satchel, thin arms and stubby legs. 16 px tall.
 *
 * <p>Box UVs must match {@code scripts/archivebot/build-textures.py}. Walk, idle and the scan head tilt
 * are procedural; taking a book is the keyframe {@link ArchiveBotAnimations#RECEIVE}.</p>
 */
public final class ArchiveBotModel extends HierarchicalModel<ArchiveBotEntity> {

    /** Neck pivot height, model px from the top of the 24 px entity space. */
    static final float NECK_Y = 17.0f;
    /** The face quad on the glass, head-local model px: x0, y0, x1, y1, z. */
    static final float FACE_X0 = -3.5f;
    static final float FACE_Y0 = -6.0f;
    static final float FACE_X1 = 3.5f;
    static final float FACE_Y1 = -2.0f;
    static final float FACE_Z = -5.02f;

    private static final float WALK_SPEED = 1.6662f;
    /** Milliseconds the thinking pose takes to settle in. */
    private static final float THINK_EASE_MS = 300f;

    private final ModelPart root;
    private final ModelPart head;
    private final ModelPart lamp;
    private final ModelPart body;
    private final ModelPart rightArm;
    private final ModelPart leftArm;
    private final ModelPart rightLeg;
    private final ModelPart leftLeg;

    public ArchiveBotModel(ModelPart root) {
        this.root = root;
        this.head = root.getChild("head");
        this.lamp = head.getChild("lamp");
        this.body = root.getChild("body");
        this.rightArm = root.getChild("right_arm");
        this.leftArm = root.getChild("left_arm");
        this.rightLeg = root.getChild("right_leg");
        this.leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition parts = mesh.getRoot();

        // Head: two overlapping shells give the cut front corners; the core is inset a hair so the
        // shared faces don't z-fight. Crown swell on top, three shrinking steps round off the back.
        PartDefinition head = parts.addOrReplaceChild("head", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-4.0f, -7.0f, -3.98f, 8, 7, 4.96f)
                        .texOffs(0, 12).addBox(-4.5f, -6.5f, -4.0f, 9, 6, 5)
                        .texOffs(30, 0).addBox(-3.5f, -6.0f, -5.0f, 7, 4, 1)
                        .texOffs(30, 6).addBox(-3.5f, -8.0f, -2.5f, 7, 1, 3)
                        .texOffs(30, 12).addBox(-4.0f, -6.5f, 1.0f, 8, 6, 1)
                        .texOffs(48, 0).addBox(-3.5f, -5.5f, 2.0f, 7, 4, 1)
                        .texOffs(48, 6).addBox(-2.5f, -4.5f, 3.0f, 5, 2, 1),
                PartPose.offset(0.0f, NECK_Y, 0.0f));
        // Lamp post (inset a hair so its foot doesn't share the crown's side face) and shade: their own
        // part so a full-head hat can hide them.
        head.addOrReplaceChild("lamp", CubeListBuilder.create()
                        .texOffs(52, 24).addBox(2.48f, -9.0f, -1.0f, 1, 2, 1)
                        .texOffs(52, 28).addBox(0.5f, -9.5f, -3.0f, 3, 1, 2),
                PartPose.ZERO);

        PartDefinition body = parts.addOrReplaceChild("body", CubeListBuilder.create()
                        .texOffs(0, 24).addBox(-3.0f, 0.0f, -2.0f, 6, 4, 4),
                PartPose.offset(0.0f, 17.0f, 0.0f));
        body.addOrReplaceChild("satchel", CubeListBuilder.create()
                        .texOffs(20, 24).addBox(-3.0f, 0.5f, 2.0f, 6, 3, 2),
                PartPose.ZERO);

        parts.addOrReplaceChild("right_arm", CubeListBuilder.create()
                        .texOffs(36, 24).addBox(-0.75f, -0.5f, -1.0f, 1.5f, 4, 2),
                PartPose.offset(-3.75f, 17.5f, 0.0f));
        parts.addOrReplaceChild("left_arm", CubeListBuilder.create()
                        .texOffs(44, 24).addBox(-0.75f, -0.5f, -1.0f, 1.5f, 4, 2),
                PartPose.offset(3.75f, 17.5f, 0.0f));

        parts.addOrReplaceChild("right_leg", CubeListBuilder.create()
                        .texOffs(0, 34).addBox(-1.0f, 0.0f, -1.0f, 2, 3, 2),
                PartPose.offset(-1.25f, 21.0f, 0.0f));
        parts.addOrReplaceChild("left_leg", CubeListBuilder.create()
                        .texOffs(8, 34).addBox(-1.0f, 0.0f, -1.0f, 2, 3, 2),
                PartPose.offset(1.25f, 21.0f, 0.0f));

        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public ModelPart root() {
        return root;
    }

    public ModelPart head() {
        return head;
    }

    @Override
    public void setupAnim(ArchiveBotEntity robot, float limbSwing, float limbSwingAmount, float ageInTicks,
                          float netHeadYaw, float headPitch) {
        root.getAllParts().forEach(ModelPart::resetPose);

        lamp.visible = !robot.hat().coversLamp();
        head.yRot = netHeadYaw * Mth.DEG_TO_RAD;
        head.xRot = headPitch * Mth.DEG_TO_RAD;

        // Walk: a quick shuffle with a small head bob and sway.
        float stride = limbSwing * WALK_SPEED;
        float amount = Math.min(limbSwingAmount, 1.0f);
        rightLeg.xRot = Mth.cos(stride) * 1.1f * amount;
        leftLeg.xRot = Mth.cos(stride + Mth.PI) * 1.1f * amount;
        rightArm.xRot = Mth.cos(stride + Mth.PI) * 0.6f * amount;
        leftArm.xRot = Mth.cos(stride) * 0.6f * amount;
        float bob = Math.abs(Mth.sin(stride)) * 0.5f * amount;
        head.y += bob;
        body.y += bob * 0.5f;
        body.zRot = Mth.sin(stride) * 0.04f * amount;

        // Idle: a slow sway of the head and arms.
        head.zRot += Mth.sin(ageInTicks * 0.05f) * 0.03f;
        rightArm.zRot = 0.05f + Mth.sin(ageInTicks * 0.07f) * 0.03f;
        leftArm.zRot = -0.05f - Mth.sin(ageInTicks * 0.07f) * 0.03f;

        ArchiveBotClientState.Track track = ArchiveBotClientState.get(robot);
        if (track.state() == ArchiveBotFaces.STATE_SCANNING) {
            head.zRot += 0.18f; // curious tilt toward what it reads
        } else if (track.state() == ArchiveBotFaces.STATE_THINKING) {
            // Pondering: head back and to one side, right hand up at the chin. Eased in over a third of a second.
            float in = Math.min(1.0f, track.msInState() / THINK_EASE_MS);
            head.xRot -= 0.22f * in;
            head.zRot -= 0.14f * in;
            rightArm.xRot = -1.9f * in;
            rightArm.yRot = 0.35f * in;
            rightArm.zRot = 0.05f - 0.25f * in;
        }
        animate(track.receive(), ArchiveBotAnimations.RECEIVE, ageInTicks);
    }
}
