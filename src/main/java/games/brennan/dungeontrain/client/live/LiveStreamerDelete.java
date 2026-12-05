package games.brennan.dungeontrain.client.live;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.chat.ChatClick;
import games.brennan.dungeontrain.client.ChatClickActions;
import games.brennan.dungeontrain.client.ChatClickTokens;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Source;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Live Eye holder deletes a Kick or Twitch line from their own stream's chat.
 *
 * <p>While this client is on air ({@link LiveStreamController#streaming()} with a stream token), each Kick and Twitch
 * line ends in a red {@code [✕]} ({@link #chip}), in place of {@link LiveBotReport}'s {@code [⚑]}. A click prints a
 * one-line confirm, since a Kick or Twitch delete can't be undone; its {@code [Delete]} sends
 * {@code POST /live/chat/streamer-delete} with the stream token, which is what proves the sender is the streamer. The
 * relay deletes the line for everyone, on Kick or Twitch too (and refuses a room other than the token's own, since a
 * seq means a different line in each Two Streams room), and the next poll turns it into vanilla's deleted marker
 * like any other deleted line.</p>
 *
 * <p>Buttons are {@link ChatClick} actions carrying a {@link ChatClickTokens} token minted when this client printed the
 * confirm, so a copied or forged click sends nothing. Client thread only, apart from the HTTP.</p>
 */
public final class LiveStreamerDelete {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String ACTION = "live-streamer-delete";
    static final String ASK = "ask";
    static final String GO = "go";
    static final String CANCEL = "cancel";
    static final String CROSS = "[✕]";

    static final String HOVER_KEY = "chat.dungeontrain.live_streamer_delete.hover";
    static final String CONFIRM_KEY = "chat.dungeontrain.live_streamer_delete.confirm";
    static final String YES_KEY = "chat.dungeontrain.live_streamer_delete.yes";
    static final String CANCEL_KEY = "chat.dungeontrain.live_streamer_delete.cancel";
    static final String DONE_KEY = "chat.dungeontrain.live_streamer_delete.done";
    static final String LOCAL_KEY = "chat.dungeontrain.live_streamer_delete.local";
    static final String GONE_KEY = "chat.dungeontrain.live_streamer_delete.gone";
    static final String NOT_ALLOWED_KEY = "chat.dungeontrain.live_streamer_delete.not_allowed";
    static final String FAILED_KEY = "chat.dungeontrain.live_streamer_delete.failed";

    private static final int MAX = 256;

    /** What a cross was put on: the line's sender and platform, and the room it was read in (null with one stream up). */
    record Marked(String author, Source source, @Nullable String room) {}

    /** How a delete came back, for the line this client prints. */
    enum Outcome { DONE, LOCAL, GONE, NOT_ALLOWED, FAILED }

    private static final Map<Long, Marked> MARKED = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Marked> eldest) {
            return size() > MAX;
        }
    };
    private static final Set<Long> SENT = new HashSet<>();

    private LiveStreamerDelete() {}

    public static void registerClicks() {
        ChatClickActions.register(ACTION, LiveStreamerDelete::onClick);
    }

    /** Whether a line from {@code source} can be deleted by the streamer: Kick and Twitch only. Pure. */
    static boolean deletable(Source source) {
        return source == Source.KICK || source == Source.TWITCH;
    }

    /** Whether this client holds the Live Eye on air: streaming with a token, not Kid mode. Pure. */
    static boolean holder(boolean streaming, @Nullable String token, boolean kid) {
        return streaming && token != null && !token.isEmpty() && !kid;
    }

    /** Whether this client is the streamer right now. */
    public static boolean active() {
        LiveStreamController c = LiveStreamController.get();
        return holder(c.streaming(), c.streamToken(), ClientDisplayConfig.isKidMode());
    }

    /**
     * The {@code [✕]} to end {@code line} with, or null: not a Kick or Twitch line, or this client is not on air.
     * Remembers the line so a click knows what it is deleting.
     */
    @Nullable
    public static MutableComponent chip(ChatLine line) {
        if (!deletable(line.source()) || line.seq() <= 0 || !active()) return null;
        MARKED.put(line.seq(), new Marked(line.author(), line.source(), LiveChatBridge.room()));
        return chipComponent(line.seq());
    }

    static MutableComponent chipComponent(long seq) {
        return Component.literal(CROSS).withStyle(s -> s.withColor(ChatFormatting.RED)
            .withClickEvent(click(ASK, seq))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(HOVER_KEY))));
    }

    static ClickEvent click(String step, long seq) {
        return ChatClick.event(ACTION, step, Long.toString(seq));
    }

    static ClickEvent click(String step, long seq, String token) {
        return ChatClick.event(ACTION, step, Long.toString(seq), token);
    }

    /** {@code [step, seq]} ({@code size} 2) or {@code [step, seq, token]} ({@code size} 3) → the seq, or -1. Pure. */
    static long seqOf(List<String> args, String step, int size) {
        if (args.size() != size || !step.equals(args.get(0))) return -1;
        try {
            long seq = Long.parseLong(args.get(1));
            return seq > 0 ? seq : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void onClick(List<String> args) {
        long ask = seqOf(args, ASK, 2);
        if (ask > 0) {
            Marked m = MARKED.get(ask);
            if (m != null && !SENT.contains(ask) && active()) say(confirmLine(ask, m));
            return;
        }
        long go = seqOf(args, GO, 3);
        if (go > 0) {
            go(go, args.get(2));
            return;
        }
        long cancel = seqOf(args, CANCEL, 3);
        if (cancel > 0) ChatClickTokens.consume(ACTION, cancel, args.get(2));
    }

    /** The confirm for {@code seq}, with a fresh token on its buttons: only this line's [Delete] can send. */
    static Component confirmLine(long seq, Marked m) {
        String token = ChatClickTokens.mint(ACTION, seq);
        MutableComponent yes = Component.translatable(YES_KEY)
            .withStyle(s -> s.withColor(ChatFormatting.RED).withClickEvent(click(GO, seq, token)));
        MutableComponent no = Component.translatable(CANCEL_KEY)
            .withStyle(s -> s.withColor(ChatFormatting.GRAY).withClickEvent(click(CANCEL, seq, token)));
        return Component.translatable(CONFIRM_KEY, author(m), platform(m.source()))
            .withStyle(ChatFormatting.GRAY).append(" ").append(yes).append(" ").append(no);
    }

    /** [Delete] was clicked. Nothing happens unless {@code token} is the one this client's confirm for {@code seq} carried. */
    static void go(long seq, String token) {
        if (!ChatClickTokens.consume(ACTION, seq, token)) {
            LOGGER.debug("[DungeonTrain] Live delete: a delete click without its confirm was ignored");
            return;
        }
        Marked m = MARKED.get(seq);
        String streamToken = LiveStreamController.get().streamToken();
        if (m == null || !active() || streamToken == null || !SENT.add(seq)) return;
        Minecraft mc = Minecraft.getInstance();
        LiveFeedClient.chatStreamerDelete(LiveChatBridge.currentBase(), streamToken, m.room(), seq).thenAcceptAsync(r -> {
            Outcome o = outcome(r.status(), r.str("error"), r.str("upstream"));
            if (o == Outcome.FAILED || o == Outcome.NOT_ALLOWED) SENT.remove(seq);
            if (o == Outcome.FAILED) LOGGER.debug("[DungeonTrain] Live delete: relay answered {} {}", r.status(), r.str("error"));
            say(resultLine(o, m));
        }, mc).exceptionally(t -> {
            mc.execute(() -> {
                SENT.remove(seq);
                say(resultLine(Outcome.FAILED, m));
            });
            return null;
        });
    }

    /** What the relay's answer means for this client. Pure. */
    static Outcome outcome(int status, @Nullable String error, @Nullable String upstream) {
        if (status / 100 == 2) return "failed".equals(upstream) ? Outcome.LOCAL : Outcome.DONE;
        if (status == 404 && "no_line".equals(error)) return Outcome.GONE;
        if (status == 403 && "not_deletable".equals(error)) return Outcome.NOT_ALLOWED;
        return Outcome.FAILED;
    }

    static Component resultLine(Outcome o, Marked m) {
        return switch (o) {
            case DONE -> Component.translatable(DONE_KEY, author(m), platform(m.source())).withStyle(ChatFormatting.GRAY);
            case LOCAL -> Component.translatable(LOCAL_KEY, platform(m.source())).withStyle(ChatFormatting.YELLOW);
            case GONE -> Component.translatable(GONE_KEY).withStyle(ChatFormatting.GRAY);
            case NOT_ALLOWED -> Component.translatable(NOT_ALLOWED_KEY).withStyle(ChatFormatting.YELLOW);
            case FAILED -> Component.translatable(FAILED_KEY).withStyle(ChatFormatting.YELLOW);
        };
    }

    private static Component author(Marked m) {
        return Component.literal(m.author()).withStyle(LiveChatRules.nameColour(m.source()));
    }

    private static String platform(Source source) {
        return source == Source.KICK ? "Kick" : "Twitch";
    }

    /** The Live ring restarted or the client left the stream: its seqs mean nothing now. */
    static void forget() {
        MARKED.clear();
        SENT.clear();
        ChatClickTokens.clear(ACTION);
    }

    /** Test seam: whether a delete for {@code seq} is in flight or done. */
    static boolean sent(long seq) {
        return SENT.contains(seq);
    }

    /** Test seam: a cross was put on {@code seq}. */
    static void markForTest(long seq, Marked m) {
        MARKED.put(seq, m);
    }

    private static void say(Component line) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(line, false);
    }
}
