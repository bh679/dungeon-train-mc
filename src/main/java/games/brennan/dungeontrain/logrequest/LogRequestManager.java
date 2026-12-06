package games.brennan.dungeontrain.logrequest;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.compat.DiscordCommandHooks;
import games.brennan.discordpresence.discord.DiscordService;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.BugReportSink.Outcome;
import games.brennan.dungeontrain.discord.DiscordMarkdown;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.DevMessageConsent;
import games.brennan.dungeontrain.logrequest.DeliveryFailureReport.Reason;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.LogRequestPromptPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Server side of the Developer log request: Brennan types {@code /bug} in a player's Discord thread
 * (or the livestream chat), the player is asked in game whether to send their logs, and on yes the
 * normal bug-report upload runs and Brennan is tagged. {@code /bug full} asks for the whole session's
 * logs instead of their tails (see {@code LogCollector}); the flag rides the request end to end.
 *
 * <p>One request is pending per player at a time, identified by a server-issued id; the client
 * answers that id ({@link Answer}), and an upload labelled {@link #UPLOAD_LABEL} is only accepted
 * (and only pings Brennan) while a SEND answer for it is outstanding. Every way a request can fail to
 * land — Kid mode, Developer chat off, no answer, declined — is reported back to Brennan through
 * {@link DeliveryFailureReport}.</p>
 *
 * <p>Threading: the Discord seam fires on a network thread and hops to the server thread; every
 * other entry point already runs there. Maps are concurrent as cheap insurance.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LogRequestManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The bug-report label an approved upload carries; it still starts the relay-archived "🐛 Bug report" post. */
    public static final String UPLOAD_LABEL = "Developer request";
    /** How long the player has to answer before Brennan hears "didn't answer in time". */
    static final long ANSWER_WINDOW_MS = 10L * 60_000L;
    /** How long, after a SEND, the logs have to arrive (collection runs on a worker thread). */
    static final long UPLOAD_WINDOW_MS = 2L * 60_000L;
    /** Livestream requests are relayed by the client, so they are rate-limited per player. */
    static final long LIVE_GAP_MS = 60_000L;

    /** Where a request came from. */
    public enum Origin { THREAD, LIVE }

    /** The client's answer to a request. */
    public enum Answer { SEND, DECLINE, BLOCKED }

    /**
     * An outstanding request. {@code sending} = the player said yes and the logs are on their way;
     * {@code full} = it was a {@code /bug full}.
     */
    record Pending(int id, Origin origin, long deadlineMs, boolean sending, boolean full,
                   @Nullable DiscordCommandHooks.Reply reply) {
        Pending sendingUntil(long deadline) {
            return new Pending(id, origin, deadline, true, full, reply);
        }
    }

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    private static final Map<UUID, LiveRequestThrottle.State> LIVE = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    private LogRequestManager() {}

    /** Whether {@code content} is the log-request command ({@code /bug} or {@code !bug}, optionally {@code full}). */
    public static boolean isCommand(@Nullable String content) {
        if (content == null) return false;
        return content.trim().toLowerCase(Locale.ROOT).matches("[/!]bug(\\s+full)?");
    }

    /** Whether {@code content} is {@code /bug full}: the whole session's logs, not their tails. */
    public static boolean isFullCommand(@Nullable String content) {
        return isCommand(content) && content.trim().toLowerCase(Locale.ROOT).endsWith("full");
    }

    /**
     * Whether {@code content} is the relay's Developer {@code /version} lookup ({@code /version}, optionally
     * {@code full} and a name). The relay answers it from its own records; the mod only has to make sure
     * a typed one is never shown to the player as a developer message.
     */
    public static boolean isVersionCommand(@Nullable String content) {
        if (content == null) return false;
        return content.trim().toLowerCase(Locale.ROOT).matches("[/!]version(\\s+\\S+){0,2}");
    }

    /**
     * Brennan typed {@code /bug} in the thread of {@code owner}. Called on the Discord network thread.
     * With no world loaded nothing is in game to ask, so Brennan is told so straight away.
     */
    public static void onThreadCommand(@Nullable UUID owner, boolean full, DiscordCommandHooks.Reply reply) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (owner == null || server == null) {
            DeliveryFailureReport.report(reply, null, null, Reason.NOT_IN_WORLD);
            return;
        }
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(owner);
            if (player == null) {
                DeliveryFailureReport.report(reply, null, null, Reason.NOT_IN_WORLD);
                return;
            }
            request(player, Origin.THREAD, full, reply);
        });
    }

    /**
     * The player's client saw a livestream-chat request aimed at them. Server thread. Rate-limited per
     * player, and the Discord notice for a refused or blocked request is throttled too
     * ({@link LiveRequestThrottle}) — the packet comes from the client, so it cannot be trusted not to loop.
     */
    public static void onLiveRequest(ServerPlayer player, boolean full) {
        UUID uuid = player.getUUID();
        LiveRequestThrottle.Decision d = LiveRequestThrottle.arrive(
                LIVE.getOrDefault(uuid, LiveRequestThrottle.State.NONE), System.currentTimeMillis(), LIVE_GAP_MS);
        LIVE.put(uuid, d.next());
        if (d.tooSoon()) {
            DeliveryFailureReport.report(null, player, name(player), Reason.TOO_SOON, d.post());
            return;
        }
        request(player, Origin.LIVE, full, null);
    }

    private static void request(ServerPlayer player, Origin origin, boolean full,
                                @Nullable DiscordCommandHooks.Reply reply) {
        UUID uuid = player.getUUID();
        Pending pending = PENDING.get(uuid);
        Reason blocked = blockReason(ContentModeMirror.isKid(player),
                DevMessageConsent.isDevChatOff(uuid), pending != null);
        if (blocked != null) {
            DeliveryFailureReport.report(reply, player, name(player), blocked, postBlocked(uuid, origin, blocked, pending));
            return;
        }
        int id = NEXT_ID.getAndIncrement();
        PENDING.put(player.getUUID(),
                new Pending(id, origin, System.currentTimeMillis() + ANSWER_WINDOW_MS, false, full, reply));
        DungeonTrainNet.sendTo(player, new LogRequestPromptPacket(id, full));
        LOGGER.info("[DungeonTrain] Developer log request #{} ({}{}) sent to {}", id, origin, full ? ", full" : "",
                name(player));
    }

    /** Whether a blocked request's notice goes to Discord: always from a thread, throttled from the stream. */
    private static boolean postBlocked(UUID uuid, Origin origin, Reason blocked, @Nullable Pending pending) {
        if (origin != Origin.LIVE) return true;
        LiveRequestThrottle.Decision d = LiveRequestThrottle.blocked(
                LIVE.getOrDefault(uuid, LiveRequestThrottle.State.NONE), blocked, pending == null ? -1 : pending.id());
        LIVE.put(uuid, d.next());
        return d.post();
    }

    /** Why a request can't be shown, or null when it can. Package-private for unit tests. */
    @Nullable
    static Reason blockReason(boolean kid, boolean devChatOff, boolean alreadyPending) {
        if (kid) return Reason.KID_MODE;
        if (devChatOff) return Reason.DEV_CHAT_OFF;
        if (alreadyPending) return Reason.ALREADY_PENDING;
        return null;
    }

    /** The client answered request {@code id}. Unknown or stale ids are ignored. Server thread. */
    public static void onAnswer(ServerPlayer player, int id, Answer answer) {
        Pending p = PENDING.get(player.getUUID());
        if (p == null || p.id() != id || p.sending()) return;
        switch (answer) {
            case SEND -> PENDING.put(player.getUUID(), p.sendingUntil(System.currentTimeMillis() + UPLOAD_WINDOW_MS));
            case DECLINE -> {
                PENDING.remove(player.getUUID());
                DeliveryFailureReport.report(p.reply(), player, name(player), Reason.DECLINED);
            }
            case BLOCKED -> {
                PENDING.remove(player.getUUID());
                DeliveryFailureReport.report(p.reply(), player, name(player), Reason.DEV_CHAT_OFF);
            }
        }
    }

    /**
     * A bug-report upload labelled {@link #UPLOAD_LABEL} arrived. Taken only when it answers an
     * outstanding SEND (so a client can't post unrequested "developer" uploads); the request is closed
     * and {@code post} runs, given whether the full set was asked for. Once the post resolves, Brennan
     * is pinged: "logs sent" when the files landed, nothing yet when they were saved to resend once the
     * relay answers ({@code BugReportOutbox} pings on delivery), "approved but didn't arrive" when they
     * were lost. Server thread.
     */
    public static void acceptRequestedUpload(ServerPlayer player,
                                             Function<Boolean, CompletableFuture<Outcome>> post) {
        UUID uuid = player.getUUID();
        Pending p = consumable(PENDING.get(uuid), System.currentTimeMillis());
        if (p == null) return;
        PENDING.remove(uuid);
        MinecraftServer server = player.server;
        CompletableFuture<Outcome> outcome;
        try {
            outcome = post.apply(p.full());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] requested log upload failed to start: {}", t.toString());
            outcome = CompletableFuture.completedFuture(Outcome.FAILED);
        }
        outcome.whenComplete((result, err) -> server.execute(() -> {
            if (result == Outcome.SENT) {
                pingDeveloper(player, p.full());
            } else if (result == Outcome.QUEUED) {
                LOGGER.info("[DungeonTrain] requested logs from {} saved to resend; the ping waits for delivery",
                        name(player));
            } else {
                pingDeveloperUploadFailed(player, p);
            }
        }));
    }

    /** {@code p} when it is a SEND whose upload window is still open at {@code now}, else null. Package-private for tests. */
    @Nullable
    static Pending consumable(@Nullable Pending p, long now) {
        if (p == null || !p.sending() || now > p.deadlineMs()) return null;
        return p;
    }

    /** After an approved upload is posted: tag Brennan in the player's thread. */
    public static void pingDeveloper(ServerPlayer player, boolean full) {
        ping(player, (full ? "📎 Full logs sent at your request — " : "📎 Logs sent at your request — ")
                        + DiscordMarkdown.escape(name(player)),
                "They approved the developer log request; the files are in the bug report above.");
    }

    /**
     * The player approved but the upload never reached Discord (a dropped or timed-out body is not
     * retried). Brennan is still tagged, so he knows they tried; a thread request also gets the
     * one-line answer under his {@code /bug}, like every other outcome.
     */
    static void pingDeveloperUploadFailed(ServerPlayer player, Pending p) {
        pingDeveloperQueuedUploadFailed(player);
        if (p.reply() != null) {
            try {
                p.reply().send(DeliveryFailureReport.line(name(player), Reason.UPLOAD_FAILED));
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] log-request upload-failed reply failed: {}", t.toString());
            }
        }
        LOGGER.info("[DungeonTrain] {}", DeliveryFailureReport.line(name(player), Reason.UPLOAD_FAILED));
    }

    /** A requested upload never reached Discord (lost, or saved and never deliverable): tag Brennan. */
    public static void pingDeveloperQueuedUploadFailed(ServerPlayer player) {
        ping(player, "📎 Logs approved but didn't arrive — " + DiscordMarkdown.escape(name(player)),
                "They approved the developer log request, but the upload dropped before it reached "
                        + "Discord (a network drop or timeout on their side). Ask them to try /bug again.");
    }

    private static void ping(ServerPlayer player, String title, String description) {
        try {
            DiscordService.get().postSurveyResponse(player, title, description,
                    List.of(), List.of(DungeonTrain.BRENNAN_DISCORD_ID));
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] developer log-request ping failed: {}", t.toString());
        }
    }

    /** Once a second: requests nobody answered (or whose logs never came) are reported and dropped. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty() || event.getServer().getTickCount() % 20 != 0) return;
        long now = System.currentTimeMillis();
        PENDING.entrySet().removeIf(e -> {
            Pending p = e.getValue();
            if (now <= p.deadlineMs()) return false;
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(e.getKey());
            if (!p.sending()) {
                DeliveryFailureReport.report(p.reply(), player,
                        player == null ? null : name(player), Reason.NO_ANSWER);
            }
            return true;
        });
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        Pending p = PENDING.remove(event.getEntity().getUUID());
        if (p != null && !p.sending()) {
            DeliveryFailureReport.report(p.reply(), null, event.getEntity().getGameProfile().getName(),
                    Reason.NOT_IN_WORLD);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PENDING.clear();
        LIVE.clear();
    }

    private static String name(ServerPlayer player) {
        return player.getGameProfile().getName();
    }
}
