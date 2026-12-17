package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.block.OwnedStar;
import games.brennan.dungeontrain.perks.PerksMod;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import games.brennan.dungeontrain.client.perks.ClassVisibility;
import games.brennan.dungeontrain.client.perks.EngineStarView;
import games.brennan.dungeontrain.client.perks.PathDenial;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import games.brennan.dungeontrain.perks.PerksGate;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.GameRenderer;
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
 * for {@link EngineStarInput}; its details show in the bar over the hotbar ({@link EngineStarHud}).
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class EngineStarRenderer {

    /** Engine Stars further than this (blocks, to the cluster's centre) are not drawn. */
    static final double DRAW_RANGE = 32.0;
    /**
     * Past {@link #DRAW_RANGE}, how far a star's block centre may be while The Engine still could be in range:
     * it stands at most about 1.5 blocks above or below it (eye height, a carpet's sink), so 4 is plenty.
     */
    static final double CULL_MARGIN = 4.0;
    /** Core radius by tier (index 1..3), blocks. */
    static final double[] CORE = {0, 0.035, 0.05, 0.06};
    /**
     * The Engine's core: smaller than a perk's, since it can't be picked or take a point, but big enough to
     * read as the star the line from the window rises to.
     */
    static final double ROOT_CORE = 0.028;
    /**
     * Each class's colour in the cluster: brighter and further apart round the colour wheel than the
     * menu's pastels, so neighbouring lobes read apart at a glance. A class missing here keeps the tree's.
     */
    static final java.util.Map<String, Integer> CLASS_COLOURS = java.util.Map.ofEntries(
        java.util.Map.entry("c0", 0xE04BFF),         // Archivist
        java.util.Map.entry("c3", 0xFF5FA8),         // Lover
        java.util.Map.entry("c4", 0xFFD21F),         // Trader
        java.util.Map.entry("c5", 0x9BE22D),         // Hoarder
        java.util.Map.entry("c6", 0x1FD18A),         // Crafter
        java.util.Map.entry("c7", 0xFF8A1F),         // Tank
        java.util.Map.entry("c8", 0x3B7BFF),         // Speedster
        java.util.Map.entry("c9", 0xFF3B3B),         // Knight
        java.util.Map.entry("cbuilder", 0xF2F2F2),   // Builder
        java.util.Map.entry("calchemist", 0x19D3FF), // Alchemist
        java.util.Map.entry("cwarlock", 0x8A4BFF));  // Warlock
    /** Halo radius as a multiple of the core. */
    static final double HALO = 2.6;
    /** A perk holding a point this life: its halo this much bigger. */
    static final double ACTIVE_HALO = 1.5;
    /** Tier 2's spark: 4 rays this long and wide at the root, blocks, set at 45 degrees. */
    static final double SPARK_LENGTH = 0.08, SPARK_WIDTH = 0.012;
    /** Tier 3's star: 8 rays, long and short in turn, turning once per {@link #STAR_TURN_MS}. */
    static final double STAR_LONG = 0.13, STAR_SHORT = 0.075, STAR_WIDTH = 0.014;
    static final double STAR_TURN_MS = 25_000;
    static final double LINE_WIDTH = 0.008;
    /** A path's look: both ends hold points; one end does (you could go on along it); neither. */
    enum Path { ACTIVE, OPEN, CLOSED }
    /**
     * Path alpha by {@link Path}. Solid and dashed (cross) lines look the same here: both carry cosmic (active)
     * points ({@code PerkTree#activeReachable}); the dash only matters to unlock points, which the 2D menu shows.
     */
    static final int PATH_ACTIVE_ALPHA = 240, PATH_OPEN_ALPHA = 70, PATH_CLOSED_ALPHA = 28;
    /** A walked path is this much wider than the others, and in a brighter gold. */
    static final double ACTIVE_LINE_SCALE = 1.8;
    static final int LINE_ACTIVE = 0xFFD98A;
    /** Pieces the line up to The Engine fades away over, inside the window. */
    static final int ROOT_LINE_STEPS = 8;
    /** Points ring (design A): one arc per unlocked slot round the star, gold once it holds a point. */
    static final double RING_GAP = 0.006, RING_OUT = 0.03, RING_FULL_WIDTH = 0.014, RING_EMPTY_WIDTH = 0.004;
    static final int RING_SEGMENTS = 40;
    /** As the menu: five segments make a full ring, and each full five more is a moon (PerkRing). */
    static final int RING_SLOTS = games.brennan.dungeontrain.perks.PerkRing.LOOP;
    /** A moon: radius and gap outside the ring, blocks at the star. */
    static final double MOON_RADIUS = 0.011, MOON_GAP = 0.012, MOON_EDGE = 0.003, BIG_MOON_SCALE = 1.8, FIFTY_STAR_REACH = 1.2;
    /** How far off a class name the crosshair may be and still be on it, blocks at the name. */
    static final double CLASS_PICK = 0.2;
    static final int TEXT = 0xFFFFFFFF;
    static final int TEXT_BG = 0xD0070B16;
    /** Star names; class names are bigger. */
    static final float STAR_TEXT_SCALE = 0.014F, CLASS_TEXT_SCALE = 0.016F;
    /** The points line under a star's name: smaller, in gold. */
    static final float POINTS_TEXT_SCALE = 0.010F;
    static final int POINTS_TEXT = 0xFFFFD46B;
    static final int SEGMENTS = 10;

    static final int GOLD = 0xE4B95A;
    static final int LOCKED = 0x4A5068;
    static final int LINE_LIT = 0xE4B95A;
    static final int LINE_DIM = 0x46527A;

    private EngineStarRenderer() {}

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc = Minecraft.getInstance();
        if (EngineStarIndex.isEmpty() && EngineStarCollapseClient.isEmpty()
                || mc.level == null || mc.player == null || !PerksGate.isOnClient()) {
            // no star left to look at: let the kept star or class go too, or its details bar stays up
            EngineStarClient.reset();
            return;
        }
        PerkTree tree = PerkTreeLoader.get();
        if (tree.perks().isEmpty()) {
            EngineStarClient.reset();
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        double spin = EngineStarClient.advanceSpin(Util.getMillis());
        EngineStarLayout layout = EngineStarClient.layout(tree);
        List<EngineStarScene> scenes = new ArrayList<>();
        List<BlockPos> loaded = EngineStarIndex.snapshot();
        RISES.keySet().retainAll(new HashSet<>(loaded));
        long now = Util.getMillis();
        for (BlockPos pos : loaded) {
            if (!(mc.level.getBlockEntity(pos) instanceof OwnedStar)) continue;
            EngineStarRise rise = riseOf(pos, now, tree, layout, spin, partial, cam);
            // a star nowhere near: not worth working out (the full scene is a point per perk)
            if (!EngineStarScene.mayReach(pos, partial, cam, DRAW_RANGE + CULL_MARGIN)) continue;
            EngineStarScene scene = EngineStarScene.build(pos, tree, layout, spin, partial, rise);
            if (scene.centre().distanceTo(cam) <= DRAW_RANGE) scenes.add(scene);
        }
        // mined ones falling apart: drawn with the rest, never picked
        List<EngineStarScene> falling = new ArrayList<>();
        List<Double> fallAges = new ArrayList<>();
        EngineStarCollapseClient.scenes(Util.getMillis(), tree, layout, partial, cam, DRAW_RANGE, falling, fallAges);
        // with nothing in range, nothing is drawn or picked: skip the class rules and id sets
        boolean any = !scenes.isEmpty() || !falling.isEmpty();
        PerkMenuSnapshot snap = PerkMenuSnapshot.current();
        ClassVisibility vis = any ? EngineStarView.visibility(mc.player, tree, snap) : null;
        Set<String> shown = new HashSet<>();
        if (vis != null) for (PerkTree.Perk p : tree.perks()) if (!vis.hidden(p)) shown.add(p.id());
        Set<String> pickable = new HashSet<>(shown);
        pickable.remove(PerkTree.ROOT);
        // within reach of a floor, or while one is still rising, the cluster holds still (read next frame, when
        // the spin is turned)
        EngineStarClient.nearFloor(scenes.stream().anyMatch(sc ->
            sc.centre().distanceTo(cam) <= EngineStarClient.STILL_DISTANCE || !sc.rise().settled));
        // a star still rising can't be picked: nothing selects a star on its way to its place
        List<EngineStarScene> settled = scenes.stream().filter(sc -> sc.rise().settled).toList();
        EngineStarClient.Target star = pick(settled, cam, camera, tree, pickable);
        EngineStarClient.hover(star);
        Set<String> titled = new HashSet<>();
        if (vis != null) for (PerkTree.PerkClass c : tree.classes()) if (vis.titleShown(c.id())) titled.add(c.id());
        EngineStarClient.ClassTarget keptBefore = EngineStarClient.selectedClass();
        if (keptBefore != null && (!titled.contains(keptBefore.classId())
                || scenes.stream().noneMatch(sc -> sc.block().equals(keptBefore.block())))) {
            EngineStarClient.selectClass(null);
        }
        Set<String> labelled = EngineStarLabels.labelledClasses(titled, EngineStarClient.selected(), EngineStarClient.selectedClass());
        EngineStarClient.hoverClass(star != null ? null : pickClass(settled, cam, camera, labelled));
        EngineStarClient.Target kept = EngineStarClient.selected();
        if (kept != null && scenes.stream().noneMatch(sc -> sc.block().equals(kept.block()))) EngineStarClient.select(null);
        judgeKeptInView(scenes, cam, camera);
        if (scenes.isEmpty() && falling.isEmpty()) return;

        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.mul(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        try {
            drawAll(mc, scenes, falling, fallAges, tree, snap, shown, labelled, cam, camera);
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /**
     * Each loaded star's rise: when it loaded, and whether it plays (decided once, when first seen: just
     * loaded and near the player, so one put in front of them, not a far chunk loading in).
     */
    private static final java.util.Map<BlockPos, long[]> RISES = new java.util.HashMap<>();

    private static EngineStarRise riseOf(BlockPos pos, long now, PerkTree tree, EngineStarLayout layout, double spin,
                                         float partial, Vec3 cam) {
        long loadedAt = EngineStarIndex.loadedAt(pos);
        long[] r = RISES.get(pos);
        if (r == null || r[0] != loadedAt) {
            // where it will stand, in the world (a carriage's plot cell is nowhere near the player's coords)
            Vec3 centre = EngineStarScene.build(pos, tree, layout, spin, partial, EngineStarRise.SETTLED).centre();
            boolean plays = EngineStarRise.plays(now - loadedAt, centre.distanceTo(cam));
            r = new long[] {loadedAt, plays ? 1 : 0};
            RISES.put(pos, r);
        }
        return r[1] == 1 ? EngineStarRise.at(now - loadedAt) : EngineStarRise.SETTLED;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        EngineStarIndex.clear();
        EngineStarCollapseClient.clear();
        EngineStarClient.reset();
    }

    /**
     * A kept star's or class's details bar hides while the player is away from its Engine Star or looking
     * away ({@link EngineStarKeep}); the selection itself stays, so the bar comes back on facing it again.
     */
    private static void judgeKeptInView(List<EngineStarScene> scenes, Vec3 cam, Camera camera) {
        Vector3f lf = camera.getLookVector();
        Vec3 look = new Vec3(lf.x(), lf.y(), lf.z());
        EngineStarClient.Target kept = EngineStarClient.selected();
        EngineStarClient.ClassTarget keptClass = EngineStarClient.selectedClass();
        EngineStarClient.keptInView(kept != null ? keptAt(scenes, kept.block(), cam, look)
            : keptClass != null && keptAt(scenes, keptClass.block(), cam, look));
    }

    private static boolean keptAt(List<EngineStarScene> scenes, BlockPos block, Vec3 cam, Vec3 look) {
        for (EngineStarScene s : scenes) {
            if (s.block().equals(block)) return EngineStarKeep.keeps(cam, look, s.centre());
        }
        return false;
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

    private static EngineStarClient.ClassTarget pickClass(List<EngineStarScene> scenes, Vec3 cam, Camera camera,
                                                          Set<String> titled) {
        Vector3f lf = camera.getLookVector();
        Vec3 look = new Vec3(lf.x(), lf.y(), lf.z());
        EngineStarClient.ClassTarget best = null;
        double bestDist = Double.MAX_VALUE;
        for (EngineStarScene s : scenes) {
            String id = EngineStarPicker.pick(cam, look, s.classes(), titled, c -> CLASS_PICK);
            if (id == null) continue;
            double d = s.classes().get(id).distanceTo(cam);
            if (d < bestDist) {
                bestDist = d;
                best = new EngineStarClient.ClassTarget(s.block(), id);
            }
        }
        return best;
    }

    static double core(PerkTree tree, String perkId) {
        if (PerkTree.ROOT.equals(perkId)) return ROOT_CORE;
        int tier = tree.perk(perkId).map(PerkTree.Perk::tier).orElse(1);
        return CORE[Math.max(1, Math.min(3, tier))];
    }

    /**
     * Everything, nearest on top: the paths first (they run behind the stars), then every star and every
     * name sorted far to near and drawn whole, a star's own name straight after it. The world's depth
     * plays no part (the cluster shows through walls), so this order is what puts a near star or name
     * over a far one.
     *
     * <p>Each star is three small draws so its colours hold against a bright day sky as well as the
     * night: a dark shadow behind it (only once it holds points), its glow (added on), then its solid
     * parts in their true colours (blended normally, so a bright sky can't wash them out).</p>
     */
    private static void drawAll(Minecraft mc, List<EngineStarScene> scenes, List<EngineStarScene> falling,
                                List<Double> fallAges, PerkTree tree, PerkMenuSnapshot snap,
                                Set<String> shown, Set<String> labelled, Vec3 cam, Camera camera) {
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        EngineStarStyle style = EngineStarClient.style();
        Matrix4f m = new Matrix4f();
        Font font = mc.font;
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        PoseStack ps = new PoseStack();
        EngineStarClient.Target hovered = EngineStarClient.hovered();
        try {
            // the paths, and a looked-at star's way in drawn as if walked
            Set<PerkTree.Link> preview = hovered == null ? Set.of()
                : EngineStarRoute.to(tree, hovered.perkId(), id -> active(snap, id), shown::contains);
            begin(false);
            BufferBuilder paths = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            for (EngineStarScene s : scenes) {
                drawRootLine(paths, m, s, cam);
                drawRootSink(paths, m, s, cam);
                appear = s.rise().bloom;
                try {
                    drawPaths(paths, m, s, tree, snap, shown, cam,
                        hovered != null && hovered.block().equals(s.block()) ? preview : Set.of());
                } finally {
                    appear = 1.0;
                }
            }
            for (int i = 0; i < falling.size(); i++) {
                fade = EngineStarCollapse.pathAlpha(fallAges.get(i));
                if (fade > 0) drawPaths(paths, m, falling.get(i), tree, snap, shown, cam, Set.of());
            }
            fade = 1.0;
            upload(paths);

            List<Item> items = new ArrayList<>();
            for (int i = 0; i < falling.size(); i++) {
                double alpha = EngineStarCollapse.starAlpha(fallAges.get(i));
                for (PerkTree.Perk p : tree.perks()) {
                    Vec3 at = falling.get(i).stars().get(p.id());
                    if (!shown.contains(p.id()) || at == null) continue;
                    Vec3 rel = at.subtract(cam);
                    if (rel.length() >= EngineStarPicker.TOO_CLOSE) items.add(new Item(rel.lengthSqr(), falling.get(i), p, null, rel, false, alpha));
                }
            }
            for (EngineStarScene s : scenes) {
                Set<String> named = EngineStarLabels.namedStars(s, tree, shown);
                for (PerkTree.Perk p : tree.perks()) {
                    if (!shown.contains(p.id())) continue;
                    Vec3 at = s.stars().get(p.id());
                    if (at == null) continue;
                    Vec3 rel = at.subtract(cam);
                    if (rel.length() < EngineStarPicker.TOO_CLOSE) continue; // the star you stand in
                    items.add(new Item(rel.lengthSqr(), s, p, null, rel, named.contains(p.id()), 1.0));
                }
                for (PerkTree.PerkClass c : tree.classes()) {
                    Vec3 at = s.classes().get(c.id());
                    if (at == null || !labelled.contains(c.id())) continue;
                    Vec3 rel = at.subtract(cam);
                    items.add(new Item(rel.lengthSqr(), s, null, c, rel, true, 1.0));
                }
            }
            items.sort((a, b) -> Double.compare(b.distanceSqr(), a.distanceSqr()));
            for (Item it : items) {
                if (it.perk() != null) {
                    fade = it.alpha() * (it.perk().isRoot() ? 1.0 // The Engine is always drawn whole
                        : starFade(active(snap, it.perk().id()), nextToActive(tree, snap, shown, it.perk().id())));
                    // The Engine comes up whole; the rest fade in as they spread out from it
                    appear = it.perk().isRoot() ? 1.0 : it.scene().rise().bloom;
                    try {
                        drawStar(it.scene(), tree, snap, style, it.perk(), it.rel(), left, up, m);
                    } finally {
                        fade = 1.0;
                        appear = 1.0;
                    }
                    // names wait until the stars are in place, so no text flies about
                    if (it.named() && it.scene().rise().settled) starLabel(font, buffer, ps, camera, snap, it.perk(), it.rel());
                } else if (it.scene().rise().settled) {
                    classLabel(font, buffer, ps, camera, it.cls(), it.rel());
                }
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    /** One thing to draw, at its squared distance from the eye: a star (with its name or not) or a class name. */
    private record Item(double distanceSqr, EngineStarScene scene, PerkTree.Perk perk, PerkTree.PerkClass cls, Vec3 rel,
                        boolean named, double alpha) {}

    /** Set the drawing state for a star or path draw: no depth (through walls), blending added on or normal. */
    private static void begin(boolean additive) {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        if (additive) {
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        } else {
            RenderSystem.defaultBlendFunc();
        }
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void upload(BufferBuilder bb) {
        MeshData mesh = bb.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    /**
     * How strongly a star is drawn: full while it holds points this life (or is The Engine), slightly
     * faded when it doesn't but a line joins it to one that does (the next step is open), more faded
     * again when none does (no activated perk leads to it yet).
     */
    static final double FADE_OPEN = 0.3, FADE_CLOSED = 0.1;

    /** Multiplies every alpha {@link #vertex} writes: the star being drawn's fade. 1 for anything else. */
    private static double fade = 1.0;
    /** How far a star or path has come in as its Engine Star rises ({@link EngineStarRise#bloom}); 1 once settled. */
    private static double appear = 1.0;

    static double starFade(boolean active, boolean nextToActive) {
        if (active) return 1.0;
        return nextToActive ? FADE_OPEN : FADE_CLOSED;
    }

    /** Is {@code id} joined by a line to The Engine or a perk holding points, among the drawn stars? */
    static boolean nextToActive(PerkTree tree, PerkMenuSnapshot snap, Set<String> shown, String id) {
        for (PerkTree.Link l : tree.linksOf(id)) {
            String other = l.other(id);
            if (shown.contains(other) && active(snap, other)) return true;
        }
        return false;
    }

    /** How dark, and how far round the core, the shadow behind each active star reaches. */
    static final int SHADOW_RGB = 0x070B16;

    /** One star whole: shadow, glow, then its solid parts. A name drawn since resets the state, so each sets its own. */
    private static void drawStar(EngineStarScene s, PerkTree tree, PerkMenuSnapshot snap, EngineStarStyle style,
                                 PerkTree.Perk p, Vec3 rel, Vector3f left, Vector3f up, Matrix4f m) {
        boolean lit = snap.isUnlocked(p.id());
        boolean active = snap.points(p.id()) > 0;
        int rgb = p.isRoot() ? GOLD : lit ? classColour(tree, p, style) : LOCKED;
        int coreRgb = style.palette == EngineStarStyle.Palette.WHITE_CORE && lit && !p.isRoot() ? 0xFFFFFF : rgb;
        double core = core(tree, p.id());
        EngineStarClient.Target me = new EngineStarClient.Target(s.block(), p.id());
        EngineStarClient.Target hovered = EngineStarClient.hovered(), selected = EngineStarClient.selected();
        String litClass = EngineStarClient.focusClass();
        boolean focus = me.equals(hovered) || me.equals(selected) || litClass != null && litClass.equals(p.cls());
        // the dark shadow and outline only behind a star that holds points
        if (style.shadowAlpha > 0 && active) {
            begin(false);
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            disc(bb, m, rel, left, up, core * style.shadowScale, SHADOW_RGB, style.shadowAlpha, 0);
            upload(bb);
        }
        // The Engine has no soft glow: a crisp, fully solid gold dot at the centre
        if (style.glow > 0 && !p.isRoot()) {
            begin(style.glowAdditive);
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            double halo = core * HALO * (active ? ACTIVE_HALO : 1.0) * (focus ? 1.3 : 1.0);
            int haloAlpha = (int) Math.min(255, (lit ? (active ? 110 : 60) : 25) * style.glow);
            disc(bb, m, rel, left, up, halo, rgb, haloAlpha, 0);
            if (!p.isRoot()) rays(bb, m, rel, left, up, p.tier(), rgb, (int) Math.min(255, (lit ? 240 : 90) * Math.min(1.0, style.glow)), focus);
            upload(bb);
        }
        begin(false);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        // a star a refused point still needs: a red glow blinking round it, bright even while it is faded
        long now = Util.getMillis();
        PathDenial denial = PathDenial.current(now);
        double flash = denial == null ? 0 : denial.flash(p.id(), now);
        if (flash > 0) {
            double starFade = fade;
            fade = 1.0;
            disc(bb, m, rel, left, up, core * (2.2 + 0.8 * flash), PathDenial.RED, (int) (230 * flash), 0);
            disc(bb, m, rel, left, up, core * 1.5, PathDenial.RED, (int) (255 * flash), (int) (255 * flash));
            fade = starFade;
        }
        if (me.equals(selected)) disc(bb, m, rel, left, up, core * 1.6, 0xFFFFFF, 220, 220);
        if (style.outline == EngineStarStyle.Outline.WHITE || style.outline == EngineStarStyle.Outline.DARK && active) {
            int edge = style.outline == EngineStarStyle.Outline.DARK ? SHADOW_RGB : 0xFFFFFF;
            disc(bb, m, rel, left, up, core * 1.35, edge, 255, 255);
        }
        if (style.glow <= 0 && !p.isRoot()) rays(bb, m, rel, left, up, p.tier(), rgb, lit ? 255 : 120, focus);
        disc(bb, m, rel, left, up, core, coreRgb, 255, 255);
        if (lit && !p.isRoot()) {
            // the bright heart: a faded star one line from an active one keeps its heart whole, so the next
            // step stands out while the rest of it stays faint
            double starFade = fade;
            if (starFade == FADE_OPEN) fade = 1.0;
            disc(bb, m, rel, left, up, core * 0.45, 0xFFFFFF, fade == 1.0 && starFade == FADE_OPEN ? 255 : 210,
                fade == 1.0 && starFade == FADE_OPEN ? 255 : 210);
            fade = starFade;
        }
        if (!p.isRoot()) pointsRing(bb, m, rel, left, up, core, rgb, snap.points(p.id()), snap.unlockLevel(p.id()));
        upload(bb);
    }

    /**
     * The line from The Engine down to the window: a walked path's gold and width, whole down to the window's
     * carpet-thin top ({@link #drawRootSink} carries it on inside).
     */
    private static void drawRootLine(BufferBuilder bb, Matrix4f m, EngineStarScene s, Vec3 cam) {
        Vec3 top = s.stars().get(PerkTree.ROOT), surface = s.surface();
        if (top == null || surface == null || rootTooClose(top, cam)) return;
        line(bb, m, surface.subtract(cam), top.subtract(cam), cam, LINE_ACTIVE, PATH_ACTIVE_ALPHA,
            LINE_WIDTH * ACTIVE_LINE_SCALE);
    }

    /** Standing in The Engine (a star with no room ahead): the line would run up through your eyes. */
    private static boolean rootTooClose(Vec3 top, Vec3 cam) {
        return top.distanceTo(cam) < EngineStarPicker.TOO_CLOSE;
    }

    /**
     * The line's end, under the window's top: fading away over {@link EngineStarScene#DEPTH}, so it sinks into
     * the sky. Kept that shallow because it draws through blocks (the window writes depth at its top, so a
     * depth-tested end would stop dead at the surface): from where the star puts the player, it ends inside
     * the window's edge, never out over the floor beside it.
     */
    private static void drawRootSink(BufferBuilder bb, Matrix4f m, EngineStarScene s, Vec3 cam) {
        Vec3 top = s.stars().get(PerkTree.ROOT), surface = s.surface(), deep = s.deep();
        if (top == null || surface == null || deep == null || rootTooClose(top, cam)) return;
        double width = LINE_WIDTH * ACTIVE_LINE_SCALE;
        Vec3 a = surface.subtract(cam), step = deep.subtract(surface).scale(1.0 / ROOT_LINE_STEPS);
        for (int i = 0; i < ROOT_LINE_STEPS; i++) {
            int alpha = (int) Math.round(PATH_ACTIVE_ALPHA * (ROOT_LINE_STEPS - i) / (double) (ROOT_LINE_STEPS + 1));
            line(bb, m, a.add(step.scale(i)), a.add(step.scale(i + 1)), cam, LINE_ACTIVE, alpha, width);
        }
    }

    /** The paths: walked ones (and {@code preview}, a looked-at star's way in) bolder and brighter. */

    private static void drawPaths(BufferBuilder bb, Matrix4f m, EngineStarScene s, PerkTree tree, PerkMenuSnapshot snap,
                                  Set<String> shown, Vec3 cam, Set<PerkTree.Link> preview) {
        long now = Util.getMillis();
        PathDenial denial = PathDenial.current(now);
        for (PerkTree.Link l : tree.links()) {
            if (!shown.contains(l.a()) || !shown.contains(l.b())) continue;
            Vec3 a = s.stars().get(l.a()), b = s.stars().get(l.b());
            if (a == null || b == null) continue;
            // a line from the star you stand in would streak across your eyes
            if (a.distanceTo(cam) < EngineStarPicker.TOO_CLOSE || b.distanceTo(cam) < EngineStarPicker.TOO_CLOSE) continue;
            Path path = preview.contains(l) ? Path.ACTIVE : path(active(snap, l.a()), active(snap, l.b()));
            int alpha = switch (path) {
                case ACTIVE -> PATH_ACTIVE_ALPHA;
                case OPEN -> PATH_OPEN_ALPHA;
                case CLOSED -> PATH_CLOSED_ALPHA;
            };
            int rgb = path == Path.ACTIVE ? LINE_ACTIVE : path == Path.OPEN ? LINE_LIT : LINE_DIM;
            double width = path == Path.ACTIVE ? LINE_WIDTH * ACTIVE_LINE_SCALE : LINE_WIDTH;
            // a refused point's way back: red, solid and bold, easing back to its own look
            double red = denial == null ? 0 : denial.red(l.a(), l.b(), now);
            if (red > 0) {
                rgb = mixRgb(rgb, PathDenial.RED, red);
                alpha = (int) Math.round(alpha + (PATH_ACTIVE_ALPHA - alpha) * red);
                width = width + (LINE_WIDTH * ACTIVE_LINE_SCALE - width) * red;
            }
            line(bb, m, a.subtract(cam), b.subtract(cam), cam, rgb, alpha, width);
        }
    }

    /** {@code a} to {@code b} (RGB) by {@code t}, 0..1. */
    private static int mixRgb(int a, int b, double t) {
        int r = (int) Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
        int g = (int) Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
        int bl = (int) Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return r << 16 | g << 8 | bl;
    }

    private static int classColour(PerkTree tree, PerkTree.Perk p, EngineStarStyle style) {
        if (p.cls() == null) return GOLD;
        Integer own = style.palette == EngineStarStyle.Palette.MENU ? null : CLASS_COLOURS.get(p.cls());
        if (own != null) return own;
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

    /**
     * The tier's rays (design B): none for tier 1, a 4-point spark for tier 2, an 8-point star of long
     * and short rays turning slowly for tier 3. Each ray fades from {@code alpha} at the star to nothing
     * at its tip. A looked-at or kept star's rays reach a little further.
     */
    private static void rays(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, int tier, int rgb,
                             int alpha, boolean focus) {
        if (tier < 2) return;
        int n = tier == 2 ? 4 : 8;
        double turn = tier == 2 ? Math.PI / 4 : Util.getMillis() / STAR_TURN_MS * Math.PI * 2 % (Math.PI * 2);
        double width = tier == 2 ? SPARK_WIDTH : STAR_WIDTH;
        double reach = focus ? 1.25 : 1.0;
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        for (int i = 0; i < n; i++) {
            double a = turn + i * Math.PI * 2 / n;
            double length = (tier == 2 ? SPARK_LENGTH : i % 2 == 0 ? STAR_LONG : STAR_SHORT) * reach;
            vertex(bb, m, rim(c, left, up, width, a + Math.PI / 2), red, green, blue, alpha);
            vertex(bb, m, rim(c, left, up, length, a), red, green, blue, 0);
            vertex(bb, m, rim(c, left, up, width, a - Math.PI / 2), red, green, blue, alpha);
        }
    }

    /** The Engine, or a perk holding a point this life: a path from it is walked. */
    static boolean active(PerkMenuSnapshot snap, String id) {
        return PerkTree.ROOT.equals(id) || snap.points(id) > 0;
    }

    /**
     * A path's look: bright when both its ends hold points, lighter when only one does (the next step
     * along it is open), lighter again when neither does (no activated perk leads to it yet).
     */
    static Path path(boolean aActive, boolean bActive) {
        if (aActive && bActive) return Path.ACTIVE;
        return aActive || bActive ? Path.OPEN : Path.CLOSED;
    }

    /**
     * As the Perks menu draws it ({@code StarPainter#renderSegments}): up to five segments, each a fifth of
     * the ring, clockwise from the top, and a gold moon outside for every full five before them
     * ({@link games.brennan.dungeontrain.perks.PerkRing}). A segment holding a point is solid in the star's
     * colour; an empty one is its outline. Points fill the segments first; each completed five fills a moon.
     */
    private static void pointsRing(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double core,
                                   int rgb, int points, int level) {
        games.brennan.dungeontrain.perks.PerkRing ring = games.brennan.dungeontrain.perks.PerkRing.of(level, points);
        if (ring.ringLevels() <= 0) return;
        double radius = core + RING_OUT;
        double slot = Math.PI * 2 / RING_SLOTS;
        double gap = Math.min(RING_GAP / radius, slot * 0.3);
        double half = RING_FULL_WIDTH / 2, edge = RING_EMPTY_WIDTH;
        for (int i = 0; i < ring.ringLevels(); i++) {
            // clockwise as the viewer sees it: from the top towards the right (the camera's left is +cos)
            double a0 = Math.PI / 2 + i * slot + gap / 2, a1 = Math.PI / 2 + (i + 1) * slot - gap / 2;
            if (i < ring.ringPoints()) {
                arc(bb, m, c, left, up, radius - half, radius + half, a0, a1, rgb, 255);
            } else {
                arc(bb, m, c, left, up, radius + half - edge, radius + half, a0, a1, rgb, 200);
                arc(bb, m, c, left, up, radius - half, radius - half + edge, a0, a1, rgb, 200);
                double tick = edge / radius;
                arc(bb, m, c, left, up, radius - half, radius + half, a0, a0 + tick, rgb, 200);
                arc(bb, m, c, left, up, radius - half, radius + half, a1 - tick, a1, rgb, 200);
            }
        }
        moons(bb, m, c, left, up, radius + half, ring);
    }

    /**
     * As the menu: a gold star per fifty, then a gold moon per five (ten at most), evenly round the
     * ring on one inner edge; solid once completed, else an outline.
     */
    private static void moons(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double ringOuter,
                              games.brennan.dungeontrain.perks.PerkRing ring) {
        int n = ring.bigMoons() + ring.moons();
        double inner = ringOuter + MOON_GAP;
        for (int k = 0; k < n; k++) {
            boolean big = k < ring.bigMoons();
            double r = big ? MOON_RADIUS * BIG_MOON_SCALE : MOON_RADIUS;
            double part = big ? ring.bigFill(k) / (double) games.brennan.dungeontrain.perks.PerkRing.BIG
                : ring.moonFill(k - ring.bigMoons()) / (double) games.brennan.dungeontrain.perks.PerkRing.LOOP;
            double a = Math.PI / 2 + Math.PI * 2 * k / n + Math.PI / 10;
            Vec3 mc = rim(c, left, up, inner + r, a);
            if (big) {
                // a full fifty is a star, not a moon
                fiftyStar(bb, m, mc, left, up, r * FIFTY_STAR_REACH, part);
                continue;
            }
            if (part >= 1.0) {
                disc(bb, m, mc, left, up, r, GOLD, 255, 255);
                continue;
            }
            arc(bb, m, mc, left, up, r - MOON_EDGE, r, 0, Math.PI * 2, GOLD, 220);
            if (part > 0) fillFromBottom(bb, m, mc, left, up, r, part, GOLD);
        }
    }

    /** A fifty's gold star ({@link games.brennan.dungeontrain.client.perks.StarShape}): solid when full, else its edge filled from the bottom. */
    private static void fiftyStar(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double r, double part) {
        double[] v = games.brennan.dungeontrain.client.perks.StarShape.vertices(r);
        int n = v.length / 2;
        int red = GOLD >> 16 & 255, green = GOLD >> 8 & 255, blue = GOLD & 255;
        if (part >= 1.0) {
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                vertex(bb, m, c, red, green, blue, 255);
                vertex(bb, m, plane(c, left, up, v[i * 2], v[i * 2 + 1]), red, green, blue, 255);
                vertex(bb, m, plane(c, left, up, v[j * 2], v[j * 2 + 1]), red, green, blue, 255);
            }
            return;
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            edgeQuad(bb, m, c, left, up, v[i * 2], v[i * 2 + 1], v[j * 2], v[j * 2 + 1], MOON_EDGE, red, green, blue, 220);
        }
        if (part <= 0) return;
        double low = games.brennan.dungeontrain.client.perks.StarShape.bottom(r);
        double top = low + (r - low) * part;
        int strips = 16;
        for (int k = 0; k < strips; k++) {
            double y0 = low + (top - low) * k / strips, y1 = low + (top - low) * (k + 1) / strips;
            double[] s = games.brennan.dungeontrain.client.perks.StarShape.spans(v, (y0 + y1) / 2);
            for (int q = 0; q + 1 < s.length; q += 2) {
                Vec3 p0 = plane(c, left, up, s[q], y0), p1 = plane(c, left, up, s[q + 1], y0);
                Vec3 p2 = plane(c, left, up, s[q + 1], y1), p3 = plane(c, left, up, s[q], y1);
                vertex(bb, m, p0, red, green, blue, 255);
                vertex(bb, m, p1, red, green, blue, 255);
                vertex(bb, m, p2, red, green, blue, 255);
                vertex(bb, m, p0, red, green, blue, 255);
                vertex(bb, m, p2, red, green, blue, 255);
                vertex(bb, m, p3, red, green, blue, 255);
            }
        }
    }

    /** A thin quad along one edge in the star's plane, {@code w} wide. */
    private static void edgeQuad(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double x0, double y0,
                                 double x1, double y1, double w, int red, int green, int blue, int alpha) {
        double dx = x1 - x0, dy = y1 - y0, len = Math.hypot(dx, dy);
        if (len < 1.0e-9) return;
        double nx = -dy / len * w / 2, ny = dx / len * w / 2;
        Vec3 a = plane(c, left, up, x0 + nx, y0 + ny), b = plane(c, left, up, x1 + nx, y1 + ny);
        Vec3 d = plane(c, left, up, x0 - nx, y0 - ny), e = plane(c, left, up, x1 - nx, y1 - ny);
        vertex(bb, m, a, red, green, blue, alpha);
        vertex(bb, m, b, red, green, blue, alpha);
        vertex(bb, m, e, red, green, blue, alpha);
        vertex(bb, m, a, red, green, blue, alpha);
        vertex(bb, m, e, red, green, blue, alpha);
        vertex(bb, m, d, red, green, blue, alpha);
    }

    /** The bottom {@code part} of a disc, as horizontal strips in the star's plane. */
    private static void fillFromBottom(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double r,
                                       double part, int rgb) {
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        int strips = 8;
        double top = -r + 2 * r * part;
        for (int k = 0; k < strips; k++) {
            double y0 = -r + (top + r) * k / strips, y1 = -r + (top + r) * (k + 1) / strips;
            double w0 = Math.sqrt(Math.max(0, r * r - y0 * y0)), w1 = Math.sqrt(Math.max(0, r * r - y1 * y1));
            Vec3 p0 = plane(c, left, up, -w0, y0), p1 = plane(c, left, up, w0, y0);
            Vec3 p2 = plane(c, left, up, w1, y1), p3 = plane(c, left, up, -w1, y1);
            vertex(bb, m, p0, red, green, blue, 255);
            vertex(bb, m, p1, red, green, blue, 255);
            vertex(bb, m, p2, red, green, blue, 255);
            vertex(bb, m, p0, red, green, blue, 255);
            vertex(bb, m, p2, red, green, blue, 255);
            vertex(bb, m, p3, red, green, blue, 255);
        }
    }

    private static Vec3 plane(Vec3 c, Vector3f left, Vector3f up, double x, double y) {
        return c.add(left.x() * x + up.x() * y, left.y() * x + up.y() * y, left.z() * x + up.z() * y);
    }

    private static void arc(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, double inner, double outer,
                            double from, double to, int rgb, int alpha) {
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        int steps = Math.max(2, (int) Math.ceil(Math.abs(to - from) / (Math.PI * 2) * RING_SEGMENTS));
        for (int k = 0; k < steps; k++) {
            double a0 = from + (to - from) * k / steps, a1 = from + (to - from) * (k + 1) / steps;
            Vec3 i0 = rim(c, left, up, inner, a0), o0 = rim(c, left, up, outer, a0);
            Vec3 i1 = rim(c, left, up, inner, a1), o1 = rim(c, left, up, outer, a1);
            vertex(bb, m, i0, red, green, blue, alpha);
            vertex(bb, m, o0, red, green, blue, alpha);
            vertex(bb, m, o1, red, green, blue, alpha);
            vertex(bb, m, i0, red, green, blue, alpha);
            vertex(bb, m, o1, red, green, blue, alpha);
            vertex(bb, m, i1, red, green, blue, alpha);
        }
    }

    private static Vec3 rim(Vec3 c, Vector3f left, Vector3f up, double r, double angle) {
        double x = Math.cos(angle) * r, y = Math.sin(angle) * r;
        return c.add(left.x() * x + up.x() * y, left.y() * x + up.y() * y, left.z() * x + up.z() * y);
    }

    /** A thin quad from a to b (camera-relative), turned to face the camera. */
    private static void line(BufferBuilder bb, Matrix4f m, Vec3 a, Vec3 b, Vec3 cam, int rgb, int alpha, double width) {
        Vec3 dir = b.subtract(a);
        double len = dir.length();
        if (len < 1.0e-4) return;
        Vec3 mid = a.add(b).scale(0.5);
        Vec3 side = dir.cross(mid).normalize().scale(width * 0.5);
        if (!Double.isFinite(side.x)) return;
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        Vec3 q0 = a.add(side), q1 = a.subtract(side), q2 = b.subtract(side), q3 = b.add(side);
        vertex(bb, m, q0, red, green, blue, alpha);
        vertex(bb, m, q1, red, green, blue, alpha);
        vertex(bb, m, q2, red, green, blue, alpha);
        vertex(bb, m, q0, red, green, blue, alpha);
        vertex(bb, m, q2, red, green, blue, alpha);
        vertex(bb, m, q3, red, green, blue, alpha);
    }

    private static void vertex(BufferBuilder bb, Matrix4f m, Vec3 p, int r, int g, int b, int a) {
        bb.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(r, g, b, (int) Math.round(a * fade * appear));
    }

    /** A star's name above its rays, and its points just under the name once it is unlocked. */
    private static void starLabel(Font font, MultiBufferSource.BufferSource buffer, PoseStack ps, Camera camera,
                                  PerkMenuSnapshot snap, PerkTree.Perk p, Vec3 rel) {
        double nameLift = STAR_LONG + 0.08;
        label(font, buffer, ps, camera, rel, games.brennan.dungeontrain.client.perks.PerkNames.perk(p),
            TEXT, TEXT_BG, STAR_TEXT_SCALE, nameLift);
        int level = snap.unlockLevel(p.id());
        if (level > 0) {
            label(font, buffer, ps, camera, rel, snap.points(p.id()) + " / " + level, POINTS_TEXT, TEXT_BG,
                POINTS_TEXT_SCALE, nameLift - 0.1);
        }
        buffer.endBatch();
    }

    /** A class's name over its lobe, in its colour; bigger while looked at or kept. */
    private static void classLabel(Font font, MultiBufferSource.BufferSource buffer, PoseStack ps, Camera camera,
                                   PerkTree.PerkClass c, Vec3 rel) {
        int rgb = EngineStarClient.style().palette == EngineStarStyle.Palette.MENU
            ? c.colour() & 0xFFFFFF : CLASS_COLOURS.getOrDefault(c.id(), c.colour() & 0xFFFFFF);
        float scale = c.id().equals(EngineStarClient.focusClass()) ? CLASS_TEXT_SCALE * 1.2F : CLASS_TEXT_SCALE;
        label(font, buffer, ps, camera, rel, games.brennan.dungeontrain.client.perks.PerkNames.cls(c),
            0xFF000000 | rgb, TEXT_BG, scale, 0);
        buffer.endBatch();
    }

    /**
     * One camera-facing line of text at {@code rel} (camera-relative), {@code lift} blocks above it, over a
     * {@code background} box. The box is our own quad drawn before the letters, never the font's: the font
     * keeps its letters on several texture pages, each its own batch, and its box would land between them,
     * over half the word. The letters are then drawn and flushed at once, so each name is whole and solid.
     */
    private static void label(Font font, MultiBufferSource.BufferSource buffer, PoseStack ps, Camera camera, Vec3 rel,
                              String text, int argb, int background, float scale, double lift) {
        ps.pushPose();
        ps.translate(rel.x, rel.y + lift, rel.z);
        ps.mulPose(camera.rotation());
        // as vanilla's name tags: flipped on Y only. Flipping X too turns the text's face away from the
        // camera, and the text render types cull back faces, so it would never show.
        ps.scale(scale, -scale, scale);
        float x = -font.width(text) / 2f, y = -font.lineHeight / 2f;
        if ((background >>> 24) != 0) box(ps.last().pose(), x - 2, y - 1, -x + 2, y + font.lineHeight, background);
        font.drawInBatch(text, x, y, argb, false, ps.last().pose(), buffer,
            Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        buffer.endBatch();
        ps.popPose();
    }

    /** A flat ARGB rectangle in a label's own (text-unit) frame, drawn now, under what comes next. */
    private static void box(Matrix4f pose, float x0, float y0, float x1, float y1, int argb) {
        begin(false);
        int a = argb >>> 24, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        bb.addVertex(pose, x0, y0, 0).setColor(r, g, b, a);
        bb.addVertex(pose, x0, y1, 0).setColor(r, g, b, a);
        bb.addVertex(pose, x1, y1, 0).setColor(r, g, b, a);
        bb.addVertex(pose, x0, y0, 0).setColor(r, g, b, a);
        bb.addVertex(pose, x1, y1, 0).setColor(r, g, b, a);
        bb.addVertex(pose, x1, y0, 0).setColor(r, g, b, a);
        upload(bb);
    }
}
