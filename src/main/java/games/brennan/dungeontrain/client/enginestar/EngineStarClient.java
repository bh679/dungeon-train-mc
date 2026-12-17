package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.client.perks.host.PerksClientHost;
import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.core.BlockPos;

/**
 * The Engine Star's client state between the renderer and the click handler: the cluster's spin, the
 * star under the crosshair this frame and the star picked by a first click. Main thread only.
 */
public final class EngineStarClient {

    /** One turn per this many ms, while no star or class is looked at and the player is not by the floor. */
    static final double TURN_MS = 90_000;
    /** Longest step the spin takes in one frame (a hitch must not jump it). */
    static final long MAX_STEP_MS = 100;

    /** A star of one Engine Star. */
    public record Target(BlockPos block, String perkId) {}

    /** A class name of one Engine Star. */
    public record ClassTarget(BlockPos block, String classId) {}

    private static double spin;
    /** The player was within {@link #STILL_DISTANCE} of an Engine Star's floor last frame. */
    private static boolean nearFloor;
    /** Blocks from an Engine Star's floor inside which the cluster holds still: it puts the player about three off. */
    static final double STILL_DISTANCE = 4.0;
    private static long spinAt;
    private static Target hovered;
    private static Target selected;
    private static ClassTarget hoveredClass;
    private static ClassTarget selectedClass;
    /** The player is near and facing the kept star's (or class's) Engine Star this frame ({@link EngineStarKeep}). */
    private static boolean keptInView;
    private static EngineStarStyle style = EngineStarStyle.DUSK;
    private static PerkTree layoutTree;
    private static EngineStarLayout layout;
    private static String layoutChoice;

    private EngineStarClient() {}

    /** The cluster's turn as last drawn. */
    static double spin() {
        return spin;
    }

    static double advanceSpin(long now) {
        long step = spinAt == 0 ? 0 : Math.min(MAX_STEP_MS, Math.max(0, now - spinAt));
        spinAt = now;
        if (hovered == null && hoveredClass == null && !nearFloor) spin = (spin + step / TURN_MS * Math.PI * 2.0) % (Math.PI * 2.0);
        return spin;
    }

    static void nearFloor(boolean near) {
        nearFloor = near;
    }

    static EngineStarStyle style() {
        return style;
    }

    static void setStyle(EngineStarStyle next) {
        style = next == null ? EngineStarStyle.DUSK : next;
    }

    /** The layout for {@code tree} in the player's chosen arrangement (Options > Star layout), rebuilt when either changes. */
    static EngineStarLayout layout(PerkTree tree) {
        String choice = PerksClientHost.get().starLayout();
        if (tree != layoutTree || !choice.equals(layoutChoice)) {
            layout = EngineStarLayout.of(tree, EngineStarLayouts.points(choice));
            layoutTree = tree;
            layoutChoice = choice;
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

    static ClassTarget hoveredClass() {
        return hoveredClass;
    }

    static void hoverClass(ClassTarget t) {
        hoveredClass = t;
    }

    static ClassTarget selectedClass() {
        return selectedClass;
    }

    static void selectClass(ClassTarget t) {
        selectedClass = t;
    }

    static boolean keptInView() {
        return keptInView;
    }

    static void keptInView(boolean inView) {
        keptInView = inView;
    }

    /** The class shown lit: the one looked at, else the one kept by a click. */
    static String focusClass() {
        return hoveredClass != null ? hoveredClass.classId() : selectedClass != null ? selectedClass.classId() : null;
    }

    static void reset() {
        hovered = null;
        selected = null;
        hoveredClass = null;
        selectedClass = null;
        keptInView = false;
        spinAt = 0;
    }
}
