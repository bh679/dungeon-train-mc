package games.brennan.dungeontrain.client.enginestar;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.ClassVisibility;
import games.brennan.dungeontrain.client.perks.EngineStarView;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import games.brennan.dungeontrain.perks.PerksGate;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Draws every nearby Engine Star's constellation in 3D: the perk tree round the eyes of a player standing
 * on it ({@link EngineStarScene}), in the Perks menu's colours. Drawn after the level with the depth test
 * off, so the stars show through carriage walls and roofs at full strength. Each viewer sees their own
 * perks, by the menu's visibility rules ({@link EngineStarView}). Also finds the star under the crosshair
 * for {@link EngineStarInput}.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EngineStarRenderer {

    /** Engine Stars further than this (blocks, to the cluster's centre) are not drawn. */
    static final double DRAW_RANGE = 32.0;
    /** Core radius by tier (index 1..3), blocks; The Engine uses tier 1. */
    static final double[] CORE = {0, 0.035, 0.05, 0.06};
    /** Halo radius as a multiple of the core. */
    static final double HALO = 2.6;
    /** A perk holding a point this life: its halo this much bigger. */
    static final double ACTIVE_HALO = 1.5;
    static final double LINE_WIDTH = 0.008;
    static final double DASH = 0.06;
    static final int SEGMENTS = 10;

    static final int GOLD = 0xE4B95A;
    static final int LOCKED = 0x4A5068;
    static final int LINE_LIT = 0xE4B95A;
    static final int LINE_DIM = 0x46527A;
    static final int TEXT = 0xFFE8E4D6;
    static final int TEXT_BG = 0x66070B16;
    static final float TEXT_SCALE = 0.012F;

    private EngineStarRenderer() {}

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance();
        if (EngineStarIndex.isEmpty() || mc.level == null || mc.player == null || !PerksGate.isOnClient()) {
            EngineStarClient.hover(null);
            return;
        }
        PerkTree tree = PerkTreeLoader.get();
        if (tree.perks().isEmpty()) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        double spin = EngineStarClient.advanceSpin(Util.getMillis());
        EngineStarLayout layout = EngineStarClient.layout(tree);
        PerkMenuSnapshot snap = PerkMenuSnapshot.current();
        ClassVisibility vis = EngineStarView.visibility(mc.player, tree, snap);
        Set<String> shown = new HashSet<>();
        for (PerkTree.Perk p : tree.perks()) if (!vis.hidden(p)) shown.add(p.id());
        Set<String> pickable = new HashSet<>(shown);
        pickable.remove(PerkTree.ROOT);

        List<EngineStarScene> scenes = new ArrayList<>();
        for (BlockPos pos : EngineStarIndex.snapshot()) {
            if (!(mc.level.getBlockEntity(pos) instanceof games.brennan.dungeontrain.block.entity.EngineStarBlockEntity)) continue;
            EngineStarScene scene = EngineStarScene.build(pos, tree, layout, spin, partial);
            if (scene.centre().distanceTo(cam) <= DRAW_RANGE) scenes.add(scene);
        }
        EngineStarClient.hover(pick(scenes, cam, camera, tree, pickable));
        if (scenes.isEmpty()) return;

        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.mul(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        try {
            drawStars(scenes, tree, snap, shown, cam, camera);
            drawLabels(mc, scenes, tree, snap, cam, camera);
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        EngineStarIndex.clear();
        EngineStarClient.reset();
    }

    private static EngineStarClient.Target pick(List<EngineStarScene> scenes, Vec3 cam, Camera camera, PerkTree tree,
                                                Set<String> pickable) {
        Vector3f lf = camera.getLookVector();
        Vec3 look = new Vec3(lf.x(), lf.y(), lf.z());
        EngineStarClient.Target best = null;
        double bestDist = Double.MAX_VALUE;
        for (EngineStarScene s : scenes) {
            String id = EngineStarPicker.pick(cam, look, s.stars(), pickable, perkId -> core(tree, perkId));
            if (id == null) continue;
            double d = s.stars().get(id).distanceTo(cam);
            if (d < bestDist) {
                bestDist = d;
                best = new EngineStarClient.Target(s.block(), id);
            }
        }
        return best;
    }

    static double core(PerkTree tree, String perkId) {
        int tier = tree.perk(perkId).map(p -> p.isRoot() ? 1 : p.tier()).orElse(1);
        return CORE[Math.max(1, Math.min(3, tier))];
    }

    private static void drawStars(List<EngineStarScene> scenes, PerkTree tree, PerkMenuSnapshot snap, Set<String> shown,
                                  Vec3 cam, Camera camera) {
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        try {
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            Matrix4f m = new Matrix4f();
            EngineStarClient.Target hovered = EngineStarClient.hovered(), selected = EngineStarClient.selected();
            for (EngineStarScene s : scenes) {
                for (PerkTree.Link l : tree.links()) {
                    if (!shown.contains(l.a()) || !shown.contains(l.b())) continue;
                    Vec3 a = s.stars().get(l.a()), b = s.stars().get(l.b());
                    if (a == null || b == null) continue;
                    // a line from the star you stand in would streak across your eyes
                    if (a.distanceTo(cam) < EngineStarPicker.TOO_CLOSE || b.distanceTo(cam) < EngineStarPicker.TOO_CLOSE) continue;
                    boolean lit = snap.isUnlocked(l.a()) && snap.isUnlocked(l.b());
                    int alpha = l.kind() == PerkTree.LinkKind.REQ ? (lit ? 140 : 90) : (lit ? 70 : 45);
                    line(bb, m, a.subtract(cam), b.subtract(cam), cam, lit ? LINE_LIT : LINE_DIM, alpha,
                        l.kind() == PerkTree.LinkKind.CROSS);
                }
                for (PerkTree.Perk p : tree.perks()) {
                    if (!shown.contains(p.id())) continue;
                    Vec3 at = s.stars().get(p.id());
                    if (at == null) continue;
                    Vec3 rel = at.subtract(cam);
                    if (rel.length() < EngineStarPicker.TOO_CLOSE) continue; // the star you stand in
                    boolean lit = snap.isUnlocked(p.id());
                    int rgb = p.isRoot() ? GOLD : lit ? classColour(tree, p) : LOCKED;
                    double core = core(tree, p.id());
                    boolean active = snap.points(p.id()) > 0;
                    EngineStarClient.Target me = new EngineStarClient.Target(s.block(), p.id());
                    boolean focus = me.equals(hovered) || me.equals(selected);
                    double halo = core * HALO * (active ? ACTIVE_HALO : 1.0) * (focus ? 1.3 : 1.0);
                    disc(bb, m, rel, left, up, halo, rgb, lit ? (active ? 110 : 60) : 25, 0);
                    if (me.equals(selected)) disc(bb, m, rel, left, up, core * 1.6, 0xFFFFFF, 200, 200);
                    disc(bb, m, rel, left, up, core, rgb, 255, lit ? 255 : 200);
                }
            }
            MeshData mesh = bb.build();
            if (mesh != null) BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    private static int classColour(PerkTree tree, PerkTree.Perk p) {
        if (p.cls() == null) return GOLD;
        return tree.perkClass(p.cls()).map(c -> c.colour() & 0xFFFFFF).orElse(0x888888);
    }

    /** A camera-facing disc: {@code centreAlpha} in the middle fading to {@code rimAlpha} at the edge. */
    private static void disc(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double r, int rgb,
                             int centreAlpha, int rimAlpha) {
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        for (int i = 0; i < SEGMENTS; i++) {
            double a0 = i * Math.PI * 2 / SEGMENTS, a1 = (i + 1) * Math.PI * 2 / SEGMENTS;
            vertex(bb, m, c, red, green, blue, centreAlpha);
            vertex(bb, m, rim(c, left, up, r, a0), red, green, blue, rimAlpha);
            vertex(bb, m, rim(c, left, up, r, a1), red, green, blue, rimAlpha);
        }
    }

    private static Vec3 rim(Vec3 c, Vector3f left, Vector3f up, double r, double angle) {
        double x = Math.cos(angle) * r, y = Math.sin(angle) * r;
        return c.add(left.x() * x + up.x() * y, left.y() * x + up.y() * y, left.z() * x + up.z() * y);
    }

    /** A thin quad from a to b (camera-relative), turned to face the camera; dashed for cross links. */
    private static void line(BufferBuilder bb, Matrix4f m, Vec3 a, Vec3 b, Vec3 cam, int rgb, int alpha, boolean dashed) {
        Vec3 dir = b.subtract(a);
        double len = dir.length();
        if (len < 1.0e-4) return;
        Vec3 mid = a.add(b).scale(0.5);
        Vec3 side = dir.cross(mid).normalize().scale(LINE_WIDTH * 0.5);
        if (!Double.isFinite(side.x)) return;
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        Vec3 unit = dir.scale(1 / len);
        double step = dashed ? DASH * 2 : len;
        for (double t = 0; t < len; t += step) {
            Vec3 p0 = a.add(unit.scale(t)), p1 = a.add(unit.scale(Math.min(len, t + (dashed ? DASH : len))));
            Vec3 q0 = p0.add(side), q1 = p0.subtract(side), q2 = p1.subtract(side), q3 = p1.add(side);
            vertex(bb, m, q0, red, green, blue, alpha);
            vertex(bb, m, q1, red, green, blue, alpha);
            vertex(bb, m, q2, red, green, blue, alpha);
            vertex(bb, m, q0, red, green, blue, alpha);
            vertex(bb, m, q2, red, green, blue, alpha);
            vertex(bb, m, q3, red, green, blue, alpha);
        }
    }

    private static void vertex(BufferBuilder bb, Matrix4f m, Vec3 p, int r, int g, int b, int a) {
        bb.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(r, g, b, a);
    }

    /** The hovered and the selected star's name and points, beside the star, through walls. */
    private static void drawLabels(Minecraft mc, List<EngineStarScene> scenes, PerkTree tree, PerkMenuSnapshot snap,
                                   Vec3 cam, Camera camera) {
        EngineStarClient.Target hovered = EngineStarClient.hovered(), selected = EngineStarClient.selected();
        if (hovered == null && selected == null) return;
        Font font = mc.font;
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        PoseStack ps = new PoseStack();
        for (EngineStarScene s : scenes) {
            for (EngineStarClient.Target t : new EngineStarClient.Target[] {hovered, selected}) {
                if (t == null || !t.block().equals(s.block())) continue;
                if (t == selected && selected.equals(hovered)) continue; // drawn once
                PerkTree.Perk p = tree.perk(t.perkId()).orElse(null);
                Vec3 at = s.stars().get(t.perkId());
                if (p == null || at == null) continue;
                String text = games.brennan.dungeontrain.client.perks.PerkNames.perk(p)
                    + "  " + snap.points(p.id()) + "/" + snap.unlockLevel(p.id());
                Vec3 rel = at.subtract(cam);
                ps.pushPose();
                ps.translate(rel.x, rel.y + core(tree, p.id()) * 2.5, rel.z);
                ps.mulPose(camera.rotation());
                ps.scale(-TEXT_SCALE, -TEXT_SCALE, TEXT_SCALE);
                font.drawInBatch(text, -font.width(text) / 2f, -font.lineHeight, TEXT, false, ps.last().pose(), buffer,
                    Font.DisplayMode.SEE_THROUGH, TEXT_BG, LightTexture.FULL_BRIGHT);
                ps.popPose();
            }
        }
        buffer.endBatch();
    }
}
