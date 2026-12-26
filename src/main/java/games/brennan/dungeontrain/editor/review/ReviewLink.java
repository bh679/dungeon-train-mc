package games.brennan.dungeontrain.editor.review;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.net.BuilderProfilePacket;
import games.brennan.dungeontrain.net.BuilderProfileRequestPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

/** A review's two ways out of the server thread: to the relay and back, and to the player's client. */
final class ReviewLink {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ReviewLink() {}

    /** Why this player may not talk to the relay, as a {@link ReviewStatus}, or null when they may. */
    static String refusal(ServerPlayer player) {
        BuilderProfilePacket.Status blocked = BuilderProfileRequestPacket.blockedReason(player);
        if (blocked == null) return null;
        return switch (blocked) {
            case DISABLED -> ReviewStatus.DISABLED;
            case CONSENT_PENDING -> ReviewStatus.CONSENT_PENDING;
            default -> ReviewStatus.NO_CONSENT;
        };
    }

    /**
     * Hand a relay answer to {@code then} on the server thread, null when the call broke. Dropped when the
     * player has gone: their session went with them. They are looked up again rather than held on to, because
     * a respawn replaces the player object.
     */
    static <T> void await(ServerPlayer player, CompletableFuture<T> answer, BiConsumer<ServerPlayer, T> then) {
        MinecraftServer server = player.server;
        UUID id = player.getUUID();
        answer.whenComplete((value, error) -> {
            if (error != null) LOGGER.warn("[DungeonTrain] Review: a relay call broke: {}", error.toString());
            server.execute(() -> {
                ServerPlayer now = server.getPlayerList().getPlayer(id);
                if (now != null && !now.hasDisconnected()) then.accept(now, error == null ? value : null);
            });
        });
    }

    /** Keep {@code session} as the player's own and show it to them. */
    static void show(ServerPlayer player, ReviewSession session) {
        ReviewSessions.put(session);
        DungeonTrainNet.sendTo(player, stateOf(session, ContentModeMirror.isKid(player)));
    }

    /** Tell the client the review is over, and why when there is a reason. */
    static void showEnded(ServerPlayer player, ReviewPhase phase, String key) {
        DungeonTrainNet.sendTo(player, ReviewStatePacket.ended(phase, key));
        if (!key.isEmpty()) say(player, key);
    }

    static void say(ServerPlayer player, String key) {
        player.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.YELLOW));
    }

    /** Kid accounts are sent no comment text, their own included, and nothing off a list fetched before the mode was on. */
    private static ReviewStatePacket stateOf(ReviewSession session, boolean kid) {
        List<ReviewRow> rows = ReviewQueueOrder.ordered(session.queue().rows(), session.queue().back());
        if (kid) {
            boolean safe = session.queue().kid();
            rows = rows.stream().filter(r -> safe || r.id() == session.currentId()).map(r -> r.withComment("", "")).toList();
        }
        return new ReviewStatePacket(session.phase(), session.currentId(), rows, session.queue().superLeft(), kid,
            session.scene().allAnchors(), session.statusKey());
    }
}
