package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;

import java.util.HashMap;
import java.util.Map;

/**
 * The Options screen's little picture of a Star layout: every star of an {@link EngineStarLayout} turned
 * {@code yaw} about the vertical, tipped {@code pitch} towards the viewer, and fitted into a box. Pure, so the
 * fit is tested; {@link StarLayoutPreviewWidget} draws it.
 */
public final class StarLayoutPreview {

    /** A star on screen: its box-relative pixel position and depth (larger = nearer the viewer). */
    public record Dot(double x, double y, double depth) {}

    private StarLayoutPreview() {}

    /**
     * Every perk of {@code tree} placed by {@code layout}, projected into a {@code w} x {@code h} box with a
     * {@code margin} all round. The scale fits the layout's furthest star whatever the turn, so the picture
     * doesn't breathe as it spins.
     */
    public static Map<String, Dot> project(PerkTree tree, EngineStarLayout layout, double yaw, double pitch,
                                           int w, int h, int margin) {
        double far = 1.0e-6;
        for (PerkTree.Perk p : tree.perks()) {
            double[] u = layout.position(p.id());
            if (u != null) far = Math.max(far, Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]));
        }
        double scale = Math.max(0, Math.min(w, h) / 2.0 - margin) / far;
        double cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        Map<String, Dot> out = new HashMap<>();
        for (PerkTree.Perk p : tree.perks()) {
            double[] u = layout.position(p.id());
            if (u == null) continue;
            double x = u[0] * cy - u[2] * sy, z = u[0] * sy + u[2] * cy; // turn about the vertical
            double y = u[1] * cp - z * sp, depth = u[1] * sp + z * cp;   // tip towards the viewer
            out.put(p.id(), new Dot(w / 2.0 + x * scale, h / 2.0 - y * scale, depth));
        }
        return Map.copyOf(out);
    }
}
