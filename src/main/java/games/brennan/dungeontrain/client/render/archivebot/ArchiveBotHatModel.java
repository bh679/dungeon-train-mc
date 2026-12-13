package games.brennan.dungeontrain.client.render.archivebot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.archivebot.ArchiveBotHat;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.RenderType;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/**
 * The Archive Bot's hats, one part per {@link ArchiveBotHat}, built from
 * {@code assets/dungeontrain/archive_bot/hats.json} (boxes in head-local model px, UVs packed by
 * {@code scripts/archivebot/build-textures.py}). Drawn in the head's pose by {@link ArchiveBotHatLayer}.
 *
 * <p>Each box's UVs use whole-texel sizes; a {@link CubeDeformation} grows or shrinks the cube to its
 * exact size, so the texture stays crisp while the geometry keeps the clearances the fit test checks.</p>
 */
final class ArchiveBotHatModel extends Model {

    static final String RESOURCE = "/assets/dungeontrain/archive_bot/hats.json";
    static final int TEXTURE_SIZE = 128;
    private static final String SPIN = "spin";
    /** Propeller turn, radians per tick standing and per block of walking. */
    private static final float SPIN_IDLE = 0.12f;
    private static final float SPIN_WALK = 1.5f;

    private final ModelPart root;
    private final Map<ArchiveBotHat, ModelPart> hats = new EnumMap<>(ArchiveBotHat.class);

    ArchiveBotHatModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        for (ArchiveBotHat hat : ArchiveBotHat.values()) {
            if (hat != ArchiveBotHat.NONE && root.hasChild(hat.id())) hats.put(hat, root.getChild(hat.id()));
        }
    }

    static LayerDefinition createLayer() {
        JsonObject json = readShapes();
        JsonArray pivot = json.getAsJsonArray("pivot");
        float tilt = json.get("tilt").getAsFloat();
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition parts = mesh.getRoot();
        JsonObject all = json.getAsJsonObject("hats");
        for (ArchiveBotHat hat : ArchiveBotHat.values()) {
            if (hat == ArchiveBotHat.NONE || !all.has(hat.id())) continue;
            JsonObject shape = all.getAsJsonObject(hat.id());
            boolean full = shape.get("full").getAsBoolean();
            CubeListBuilder fixed = CubeListBuilder.create();
            CubeListBuilder spinning = CubeListBuilder.create();
            boolean spins = false;
            for (JsonElement element : shape.getAsJsonArray("boxes")) {
                JsonObject box = element.getAsJsonObject();
                boolean spin = box.has("spin") && box.get("spin").getAsBoolean();
                addBox(spin ? spinning : fixed, box);
                spins |= spin;
            }
            PartPose pose = full ? PartPose.ZERO : PartPose.offsetAndRotation(
                    pivot.get(0).getAsFloat(), pivot.get(1).getAsFloat(), pivot.get(2).getAsFloat(), 0.0f, 0.0f, tilt);
            PartDefinition part = parts.addOrReplaceChild(hat.id(), fixed, pose);
            if (spins) part.addOrReplaceChild(SPIN, spinning, PartPose.ZERO);
        }
        return LayerDefinition.create(mesh, TEXTURE_SIZE, TEXTURE_SIZE);
    }

    private static void addBox(CubeListBuilder builder, JsonObject box) {
        JsonArray b = box.getAsJsonArray("box");
        JsonArray uv = box.getAsJsonArray("uv");
        float[] lo = {b.get(0).getAsFloat(), b.get(1).getAsFloat(), b.get(2).getAsFloat()};
        float[] hi = {b.get(3).getAsFloat(), b.get(4).getAsFloat(), b.get(5).getAsFloat()};
        float[] size = new float[3];
        float[] texel = new float[3];
        for (int i = 0; i < 3; i++) {
            size[i] = hi[i] - lo[i];
            texel[i] = Math.max(1, Math.round(size[i]));
        }
        builder.texOffs(uv.get(0).getAsInt(), uv.get(1).getAsInt()).addBox(
                (lo[0] + hi[0] - texel[0]) / 2, (lo[1] + hi[1] - texel[1]) / 2, (lo[2] + hi[2] - texel[2]) / 2,
                texel[0], texel[1], texel[2],
                new CubeDeformation((size[0] - texel[0]) / 2, (size[1] - texel[1]) / 2, (size[2] - texel[2]) / 2));
    }

    private static JsonObject readShapes() {
        try (InputStream in = ArchiveBotHatModel.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Archive Bot hats missing: " + RESOURCE);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException("Archive Bot hats unreadable: " + RESOURCE, e);
        }
    }

    /** Show only {@code worn}, and turn any propeller. */
    void prepare(ArchiveBotHat worn, float ageInTicks, float limbSwing) {
        hats.forEach((hat, part) -> {
            part.visible = hat == worn;
            if (part.visible && part.hasChild(SPIN)) {
                part.getChild(SPIN).yRot = ageInTicks * SPIN_IDLE + limbSwing * SPIN_WALK;
            }
        });
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int light, int overlay, int color) {
        root.render(poseStack, buffer, light, overlay, color);
    }
}
