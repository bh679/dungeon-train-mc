package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.review.ReviewAnchor;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * What the server last said about this player's review. The panels, the menu and the comment screen all read
 * this one snapshot; it is replaced whole with each {@link ReviewStatePacket} and never changed.
 *
 * <p>Cleared on leaving a world, because a server that has gone sends no last word.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ReviewClientState {

    private static final ReviewStatePacket NONE = ReviewStatePacket.ended(ReviewPhase.NONE, "");

    private static volatile ReviewStatePacket latest = NONE;
    private static final List<Consumer<ReviewStatePacket>> LISTENERS = new CopyOnWriteArrayList<>();

    private ReviewClientState() {}

    public static void accept(ReviewStatePacket packet) {
        latest = packet;
        ReviewDrafts.follow(packet);
        LISTENERS.forEach(listener -> listener.accept(packet));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    /** Forget the review, telling whoever is listening. */
    public static void clear() {
        if (latest != NONE) accept(NONE);
    }

    /** The whole snapshot, never null: read it once when several values must agree with each other. */
    public static ReviewStatePacket snapshot() {
        return latest;
    }

    /** Whether a review is running, loading included. */
    public static boolean active() {
        return latest.phase().active();
    }

    public static ReviewPhase phase() {
        return latest.phase();
    }

    /** The build being reviewed or loaded. Empty before the first is picked, or if it has left the list. */
    public static Optional<ReviewRow> current() {
        ReviewStatePacket now = latest;
        return now.rows().stream().filter(row -> row.id() == now.currentId()).findFirst();
    }

    /** Every build awaiting approval, in the order Next takes them. */
    public static List<ReviewRow> rows() {
        return latest.rows();
    }

    /** Where the panels hang, in the overworld. */
    public static List<ReviewAnchor> anchors() {
        return latest.anchors();
    }

    public static int superLeft() {
        return latest.superLeft();
    }

    /** Whether Kid mode is on for this player, which hides everything about comments. */
    public static boolean kid() {
        return latest.kid();
    }

    /** The lang key of the latest thing to tell the player, or empty. It takes no arguments. */
    public static String statusKey() {
        return latest.statusKey();
    }

    /** Hear every new snapshot, on the client thread, until {@link #removeListener}. */
    public static void addListener(Consumer<ReviewStatePacket> listener) {
        LISTENERS.add(listener);
    }

    public static void removeListener(Consumer<ReviewStatePacket> listener) {
        LISTENERS.remove(listener);
    }
}
