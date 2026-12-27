package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.editor.review.ReviewAnchor;
import games.brennan.dungeontrain.editor.review.ReviewSpace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * The review panels hanging in the world right now, and which one the crosshair is on.
 *
 * <p>The server says where; this only works out how each fits among the blocks there. That is looked at again
 * twice a second as well as when the panels move, because the blocks of a re-rolled build arrive after the
 * word that it was re-rolled.</p>
 */
public final class ReviewPanels {

    /** The hit under the crosshair and the panel it is on. */
    record Hover(ReviewAnchor.Spot spot, ReviewPanelLayout.Hit hit) {
        static final Hover NONE = new Hover(ReviewAnchor.Spot.ENTRANCE, ReviewPanelLayout.Hit.NONE);
    }

    private static final int REFIT_TICKS = 10;

    private static List<ReviewPanelPlacement> placements = List.of();
    private static List<ReviewAnchor> fitted = List.of();
    private static int ticksToRefit;
    private static Hover hovered = Hover.NONE;

    private ReviewPanels() {}

    static List<ReviewPanelPlacement> placements() {
        return placements;
    }

    static Hover hovered() {
        return hovered;
    }

    static void setHovered(Hover next) {
        hovered = next;
    }

    /** Follow the server's anchors. Once a client tick. */
    static void tick() {
        ClientLevel level = Minecraft.getInstance().level;
        LocalPlayer player = Minecraft.getInstance().player;
        List<ReviewAnchor> anchors = level != null && player != null && ReviewClientState.active() && level.dimension() == Level.OVERWORLD
            ? ReviewClientState.anchors() : List.of();
        if (anchors.isEmpty()) {
            placements = List.of();
            fitted = List.of();
            hovered = Hover.NONE;
            return;
        }
        if (anchors.equals(fitted) && --ticksToRefit > 0) return;
        double scale = ClientDisplayConfig.getWorldspaceScale();
        double halfWidth = ReviewPanelLayout.HALF_W * scale;
        double halfHeight = ReviewPanelLayout.halfHeight(ReviewClientState.kid()) * scale;
        placements = anchors.stream()
            .map(anchor -> ReviewPanelPlacement.choose(anchor, halfWidth, halfHeight,
                box -> ReviewSpace.isFree(level, box, player)))
            .toList();
        fitted = anchors;
        ticksToRefit = REFIT_TICKS;
    }
}
