package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.client.perks.host.PerksClientHost;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The Options screen's preview under the Star layout row: the chosen layout's stars and lines, slowly
 * turning, every star lit in its class colour (no player's points: it shows the shape, not progress). It
 * follows the row's choice as it is cycled.
 */
public final class StarLayoutPreviewWidget extends AbstractWidget {

    /** One turn per this many ms, about three times the in-game Engine Star's pace. */
    private static final double TURN_MS = 30_000;
    private static final double PITCH = 0.42;
    private static final int MARGIN = 10;
    private static final int BACKGROUND = 0xE0070B16, BORDER = 0xFF2A3150;
    private static final int LINE = 0x8846527A, ENGINE = 0xFFE4B95A;

    private String builtFor;
    private EngineStarLayout layout;

    public StarLayoutPreviewWidget() {
        super(0, 0, 0, 0, Component.translatable("gui.dungeontrain.options.star_layout.preview"));
        this.active = false; // nothing to click
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x0 = getX(), y0 = getY(), w = getWidth(), h = getHeight();
        g.fill(x0, y0, x0 + w, y0 + h, BORDER);
        g.fill(x0 + 1, y0 + 1, x0 + w - 1, y0 + h - 1, BACKGROUND);
        PerkTree tree = PerkTreeLoader.get();
        String choice = PerksClientHost.get().starLayout();
        if (!choice.equals(builtFor) || layout == null) {
            layout = EngineStarLayout.of(tree, EngineStarLayouts.points(choice));
            builtFor = choice;
        }
        double yaw = Util.getMillis() / TURN_MS * Math.PI * 2 % (Math.PI * 2);
        Map<String, StarLayoutPreview.Dot> dots = StarLayoutPreview.project(tree, layout, yaw, PITCH, w, h, MARGIN);
        g.enableScissor(x0 + 1, y0 + 1, x0 + w - 1, y0 + h - 1);
        for (PerkTree.Link l : tree.links()) {
            StarLayoutPreview.Dot a = dots.get(l.a()), b = dots.get(l.b());
            if (a != null && b != null) thinLine(g, x0, y0, a, b);
        }
        List<PerkTree.Perk> byDepth = new ArrayList<>(tree.perks());
        byDepth.sort((p, q) -> Double.compare(depth(dots, p), depth(dots, q))); // far first
        for (PerkTree.Perk p : byDepth) {
            StarLayoutPreview.Dot d = dots.get(p.id());
            if (d == null) continue;
            int size = p.isRoot() ? 1 : p.tier() >= 3 ? 3 : 2;
            int rgb = p.isRoot() ? ENGINE : 0xFF000000 | colour(tree, p);
            int cx = x0 + (int) Math.round(d.x()), cy = y0 + (int) Math.round(d.y());
            g.fill(cx - size, cy - size, cx + size, cy + size, rgb);
        }
        g.disableScissor();
    }

    private static double depth(Map<String, StarLayoutPreview.Dot> dots, PerkTree.Perk p) {
        StarLayoutPreview.Dot d = dots.get(p.id());
        return d == null ? 0 : d.depth();
    }

    private static int colour(PerkTree tree, PerkTree.Perk p) {
        Integer own = p.cls() == null ? null : EngineStarRenderer.CLASS_COLOURS.get(p.cls());
        if (own != null) return own;
        return tree.perkClass(p.cls()).map(c -> c.colour() & 0xFFFFFF).orElse(0x888888);
    }

    /** A faint one-pixel line from a to b (solid and dashed links alike, as in the Engine Star). */
    private static void thinLine(GuiGraphics g, int x0, int y0, StarLayoutPreview.Dot a, StarLayoutPreview.Dot b) {
        double len = Math.hypot(b.x() - a.x(), b.y() - a.y());
        int steps = Math.max(1, (int) Math.ceil(len));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            int px = x0 + (int) Math.round(a.x() + (b.x() - a.x()) * t);
            int py = y0 + (int) Math.round(a.y() + (b.y() - a.y()) * t);
            g.fill(px, py, px + 1, py + 1, LINE);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
