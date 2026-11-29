package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.core.BlockPos;

/**
 * The Engine Star's client state between the renderer and the click handler: the cluster's spin, the
 * star under the crosshair this frame and the star picked by a first click. Main thread only.
 */
public final class EngineStarClient {

    /** One turn per this many ms, while no star is under the crosshair. */
    static final double TURN_MS = 90_000;
    /** Longest step the spin takes in one frame (a hitch must not jump it). */
    static final long MAX_STEP_MS = 100;

    /** A star of one Engine Star. */
    public record Target(BlockPos block, String perkId) {}

    private static double spin;
    private static long spinAt;
    private static Target hovered;
    private static Target selected;
    private static PerkTree layoutTree;
    private static EngineStarLayout layout;

    private EngineStarClient() {}

    static double advanceSpin(long now) {
        long step = spinAt == 0 ? 0 : Math.min(MAX_STEP_MS, Math.max(0, now - spinAt));
        spinAt = now;
        if (hovered == null) spin = (spin + step / TURN_MS * Math.PI * 2.0) % (Math.PI * 2.0);
        return spin;
    }

    static EngineStarLayout layout(PerkTree tree) {
        if (tree != layoutTree) {
            layout = EngineStarLayout.of(tree);
            layoutTree = tree;
        }
        return layout;
    }

    static Target hovered() {
        return hovered;
    }

    static void hover(Target t) {
        hovered = t;
    }

    static Target selected() {
        return selected;
    }

    static void select(Target t) {
        selected = t;
    }

    static void reset() {
        hovered = null;
        selected = null;
        spinAt = 0;
    }
}
