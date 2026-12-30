package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.LossPreviewPacket;
import games.brennan.dungeontrain.net.LossPreviewRequestPacket;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * On someone else's server the new-run warning cannot read what would be lost, so it asks
 * ({@link LossPreviewRequestPacket}). One question at a time; a server that does not answer in
 * {@link #TIMEOUT_MS} is taken to have nothing to warn about. Client thread only.
 */
@OnlyIn(Dist.CLIENT)
public final class RemoteLossPreview {

    /** Longest the way on may be held up by the question. */
    private static final long TIMEOUT_MS = 1_500L;

    @Nullable
    private static CompletableFuture<LossPreviewPacket> pending;

    private RemoteLossPreview() {}

    /** Ask the server, then {@code then} on the client thread with its answer, or null when none came. */
    static void ask(Consumer<@Nullable LossPreviewPacket> then) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) {
            then.accept(null);
            return;
        }
        CompletableFuture<LossPreviewPacket> asked = new CompletableFuture<>();
        if (pending != null) pending.cancel(false);
        pending = asked;
        DungeonTrainNet.sendToServer(new LossPreviewRequestPacket());
        asked.orTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS).whenCompleteAsync((answer, error) -> {
            if (pending == asked) pending = null;
            // Superseded by a newer question: that one goes on instead.
            if (asked.isCancelled()) return;
            then.accept(error == null ? answer : null);
        }, mc);
    }

    /** The server's answer has arrived. */
    public static void answer(LossPreviewPacket packet) {
        CompletableFuture<LossPreviewPacket> asked = pending;
        if (asked != null) asked.complete(packet);
    }
}
