package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.chat.LiveChatTexts;
import games.brennan.dungeontrain.chat.ChatSpawn;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.ClientOptionsTab;
import games.brennan.dungeontrain.client.live.life.LiveLifeChat;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.chat.ChatReactionTracker;
import games.brennan.dungeontrain.compat.vista.TvItems;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.logrequest.LogRequestClient;
import games.brennan.dungeontrain.mixin.client.ChatComponentAccessor;
import games.brennan.dungeontrain.narrative.ReadingLanguages;
import games.brennan.dungeontrain.net.ClientActionPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.LiveChatSpawnPacket;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatPage;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.GiftJoin;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.GiftNotices;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.PlantNotices;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.GiftOffer;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.LineTranslations;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The stream's Discord chat in this client's chat, and this client's chat back to it.
 *
 * <p>While {@link LiveChatRules#granted} holds — the Live Chat switch on, not Kid mode, and this client
 * either streaming or wearing a TV, on air or not — the bridge polls the relay's
 * {@code GET /live/chat} every {@link #POLL_MS} (single-flight, cursor = the relay's seq; the first
 * poll takes the head so joining never replays history) and prints each new line as
 * {@code [Live] Name: text}. Every non-command line typed in chat goes out through
 * {@code POST /live/chat/send}, at most one a second, fire-and-forget. Which relay: the streamer's own
 * (the channel it claimed); a viewer's, whatever channel its TVs show ({@link LiveStatusPoller#channel()}).</p>
 *
 * <p>While connected, DiscordPresence's "whispers into the void" auto-responses are dropped
 * ({@link LiveChatRules#isVoidWhisper}) — the player's words are reaching the stream.</p>
 *
 * <p>A line the relay later lists as {@code deleted} (a Twitch mod removed it) becomes vanilla's grey
 * "deleted" marker, through {@link LiveChatSignatures}.</p>
 *
 * <p>While the Live Translations community reward is on, each poll names this reader's language and the
 * relay answers with {@code translations} for earlier lines (or {@code tr} on a line read in the same
 * poll); {@link LiveChatTranslations} renders them where {@code LiveFeedClientConfig.liveChatTranslation()}
 * says: under the original (a second line of the same seq), in its place (redrawn through
 * {@link ChatReactionTracker}, so its reaction chips stay), or first with the original under it.</p>
 *
 * <p>Joining through a TV also tells the relay ({@code POST /live/chat/join}), so a viewer who has never
 * streamed can be offered a Live Eye by the streamer; each poll's gift notices go to {@link LiveGiftClient}.</p>
 *
 * <p>Two streams up (Two Streams), each has its own room ({@link LiveChatRoom}): reads, sends, joins and
 * death lines name it, and moving to the other room starts its chat from the head, with one short line
 * saying which. With one stream up no room is named, exactly as before.</p>
 *
 * <p>A streamer's Twitch is linked in chat ({@link LiveChannelLink}): the relay's line when they come on air,
 * and this reader's own line on joining their room.</p>
 *
 * <p>Failures are quiet: a bad poll is retried next interval, a failed send is logged once per session.
 * Nothing here touches the stream itself.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LiveChatBridge {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long POLL_MS = 3000;
    private static final long SEND_GAP_MS = 1000;

    private static volatile boolean connected;
    private static volatile long cursor = -1;
    private static volatile long lastPollMs;
    private static volatile long lastSendMs;
    private static volatile boolean sendFailureLogged;
    /** Part Of the Community's action went to the server this session; one is enough, the grant is one-shot. */
    private static volatile boolean tvChatReported;
    /** Joined through a TV: the relay's join list is memory only, so a relay restart needs the join again. */
    private static volatile boolean joinedViaTv;
    /** When the relay was last told this viewer is in the room. */
    private static volatile long lastJoinMs;
    /** The relay forgets a join after 6 hours, and then refuses this player's deaths and tributes: told again well before. */
    static final long REJOIN_MS = 60 * 60 * 1000;
    /** The relay that confirmed the last join; null until one has. Another than the chat's: the join was lost, or went to the channel shown before. */
    @Nullable private static volatile String joinedBase;
    /** How long an unconfirmed join waits before it is sent again. */
    static final long JOIN_RETRY_MS = 30 * 1000;
    /** Joined by looking at a placed TV ({@link LiveTvLook}) this session: the connected line and the relay join go out once, not every glance. */
    private static boolean lookGreeted;
    /** The room last named to a looker, so a glance back at the same stream's TV says nothing. */
    @org.jetbrains.annotations.Nullable private static String lookRoomSaid;
    /** When the "wear a TV" tip is due, after the line that earned it has had time to print; 0 for none. */
    private static long wearTvTipAtMs;
    private static final long WEAR_TV_TIP_DELAY_MS = 500;
    /** The room this client reads and posts in ({@link LiveChatRoom}); null with one stream up. */
    @org.jetbrains.annotations.Nullable private static volatile String room;
    private static final AtomicBoolean inFlight = new AtomicBoolean();
    /** Relay-restart lines waiting their turn: printed at the relay's own gaps, not a poll's batch at once. */
    private static final ArrayDeque<ChatLine> restartLines = new ArrayDeque<>();
    private static long lastRestartTs;
    private static long lastRestartPrintedMs;
    private static final LiveChatSignatures signatures = new LiveChatSignatures();
    private static final LiveChatFlagHover flagHover = new LiveChatFlagHover();
    private static final int FLAG_TOOLTIP_LIFT = 12;
    private static final LiveChannelLink channelLink = new LiveChannelLink();
    /** Lines printed this session, by seq, waiting on a translation; bounded like the signatures. */
    private static final Map<Long, Printed> printed = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Printed> eldest) {
            return size() > LiveChatSignatures.MAX;
        }
    };
    /** The one-time "being translated into …" notice went out this session. */
    private static boolean translationNoticeShown;

    /** A printed live line, whether its translation has been shown, and whether the reader wrote it (never translated). */
    private record Printed(ChatLine line, boolean translated, boolean mine, int printedTick) {}

    private LiveChatBridge() {}

    /** Whether this client is in the chat right now. */
    public static boolean connected() {
        return connected;
    }

    /** The room this client is in, for a request that must land there; null with one stream up. */
    @org.jetbrains.annotations.Nullable
    public static String room() {
        return room;
    }

    /** Who this client reads the chat as, for {@link LiveChatRoom}. */
    static LiveChatRoom.Role role() {
        LiveStreamController c = LiveStreamController.get();
        if (c.streaming()) return LiveChatRoom.Role.STREAMER;
        return c.watchingWithEye() ? LiveChatRoom.Role.EYE : LiveChatRoom.Role.TV;
    }

    /** A hovered flag's tooltip sits above its line: its usual place would cover the original text it just brought up. */
    @SubscribeEvent
    public static void onTooltip(RenderTooltipEvent.Pre event) {
        if (flagHover.hovering()) event.setY(event.getY() - FLAG_TOOLTIP_LIFT);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            if (connected) reset();
            return;
        }
        flagHover.tick(mc);
        printWearTvTip(mc);
        boolean streaming = LiveStreamController.get().streaming();
        boolean tvOnHead = TvItems.isTv(mc.player.getItemBySlot(EquipmentSlot.HEAD));
        if (tvOnHead) LiveFeedClientConfig.markWornTv(); // the "wear a TV" tip is never needed again
        // A Live Eye waiting on a takeover works as a TV: its wearer reads the room, and sees the vote.
        boolean wearingTv = !streaming && (tvOnHead || LiveStreamController.get().watchingWithEye());
        boolean setting = LiveFeedClientConfig.liveChat();
        boolean kid = ClientDisplayConfig.isKidMode();
        // No TV on the head, but the crosshair is on a placed one showing the stream: in the room too.
        LiveTvLook.Look look = LiveTvLook.tick(mc, setting && !kid && !streaming && !wearingTv);
        boolean granted = LiveChatRules.granted(setting, kid, streaming, wearingTv, look != null);
        // A worn TV keeps the status fresh even with the pinned viewer hidden (it picks the Two Streams
        // room); the poll also counts the wearer as a viewer, which they are — they are reading the chat.
        if (granted && (wearingTv || look != null)) LiveStatusPoller.wanted();
        if (!granted) {
            if (connected) disconnect();
            return;
        }
        LiveFeedClient.Status status = LiveStatusPoller.current();
        if (status.second() == null) LiveChatRoom.reset();
        LiveChatRoom.Role role = role();
        LiveChatRoom.Pick pick = LiveChatRoom.pick(status, role, LiveStreamController.get().onSecondChannel(),
            panes(look), LiveChatRoom.chosen());
        if (!connected) {
            connect(mc, wearingTv, look != null, pick);
        } else if (!LiveChatRoom.sameRoom(room, LiveChatRoom.roomOf(pick), role)) {
            switchRoom(mc, pick);
        } else {
            room = LiveChatRoom.roomOf(pick); // the same room, maybe named now: the cursor and any vote carry on
        }
        LiveChatPlants.tick(LiveStreamController.get().streamToken());
        if (wearingTv && !joinedViaTv) {
            // Came in by looking at a TV, then put one on: a TV wearer to the relay from here on.
            joinedViaTv = true;
            join(mc);
        }
        long now = System.currentTimeMillis();
        if (wearingTv && joinDue(joinedBase, currentBase(), lastJoinMs, now)) rejoin(mc);
        LiveChatSources.refresh(base(streaming), now); // the relay's look for sources this build doesn't know
        printRestartLines(mc, now);
        Component channelLine = channelLink.joinLine(pick != null && pick.stream() == 2 ? status.second() : status, now);
        if (channelLine != null) mc.gui.getChat().addMessage(channelLine);
        if (now - lastPollMs < LiveRelayRestart.chatPollMs(now, POLL_MS) || !inFlight.compareAndSet(false, true)) return;
        lastPollMs = now;
        String asked = room;
        boolean translate = LiveFeedClientConfig.liveChatTranslationOn();
        LiveFeedClient.chat(base(streaming), cursor, asked,
                LiveChatTranslations.pollLang(mc.options.languageCode, translate),
                LiveChatTranslations.pollReads(ClientDisplayConfig.readingLanguages(mc.options.languageCode), translate)).thenAcceptAsync(r -> {
            inFlight.set(false);
            // A page from the room this client just left would move the new room's cursor: dropped.
            if (connected && Objects.equals(asked, room)) {
                deliver(mc, LiveFeedClient.parseChat(r), LiveFeedClient.parseGiftNotices(r), LiveFeedClient.parsePlantNotices(r));
            }
        }, mc).exceptionally(t -> {
            inFlight.set(false);
            return null;
        });
    }

    @SubscribeEvent
    public static void onClientChat(ClientChatEvent event) {
        if (!connected) return;
        String content = LiveChatRules.outbound(event.getMessage());
        if (content == null) return;
        // A takeover vote stays hidden until the result: not in vanilla chat either (LiveTakeoverChat).
        String vote = LiveTakeoverChat.voteOpen() ? LiveTakeoverChat.voteOf(content) : null;
        if (vote != null) {
            event.setCanceled(true);
            LiveTakeoverChat.vote(vote);
            return;
        }
        // Nothing but emoji for the streamer's train: not said in chat either, its sender reads what came of it.
        boolean held = System.currentTimeMillis() - lastSendMs >= SEND_GAP_MS && LiveChatPlants.held(content);
        if (held) event.setCanceled(true);
        send(content, held);
    }

    /**
     * A chat command the relay answers for the whole room ({@code /streamer}): typed in game it is a client
     * command, which never reaches {@link #onClientChat}, so it is sent from here. False when this client is
     * not in the chat.
     */
    public static boolean sendCommand(String content) {
        if (!connected) return false;
        send(content, false);
        return true;
    }

    /** One line to the relay, at most one a second, fire-and-forget. {@code held}: kept out of vanilla chat ({@link LiveChatPlants}). */
    private static void send(String content, boolean held) {
        long now = System.currentTimeMillis();
        if (now - lastSendMs < SEND_GAP_MS) return;
        lastSendMs = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getUser() == null) return;
        UUID me = mc.getUser().getProfileId();
        String name = mc.getUser().getName();
        boolean streaming = LiveStreamController.get().streaming();
        boolean fromTv = !streaming && mc.player != null && TvItems.isTv(mc.player.getItemBySlot(EquipmentSlot.HEAD));
        LiveTvLook.Look look = LiveTvLook.current();
        if (look != null && LiveTvLook.claimTip(look, LiveFeedClientConfig.wornTv())) wearTvTipAtMs = now + WEAR_TV_TIP_DELAY_MS;
        ChatSpawn plant = LiveChatPlants.asked(content);
        (plant == null ? LiveFeedClient.chatSend(base(streaming), me, name, content, room)
            : LiveChatPlants.send(base(streaming), me, name, content, room, plant, held)).thenAccept(r -> {
            if (r.ok()) {
                if (fromTv) mc.execute(LiveChatBridge::reportTvChat);
            } else if (!sendFailureLogged) {
                sendFailureLogged = true;
                LOGGER.warn("[DungeonTrain] live chat send failed (status {}); further failures this session are silent", r.status());
            }
        });
    }

    /** The relay took a line typed under a worn TV: Part Of the Community, once a session. */
    private static void reportTvChat() {
        if (tvChatReported || Minecraft.getInstance().getConnection() == null) return;
        tvChatReported = true;
        DungeonTrainNet.sendToServer(new ClientActionPacket("live_chat_from_tv"));
    }

    /** Connected, the player is being heard: DiscordPresence's "into the void" whispers would say otherwise. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (connected && !event.isOverlay() && LiveChatRules.isVoidWhisper(event.getMessage())) {
            event.setCanceled(true);
        }
    }

    /** {@code viaLook}: in by looking at a placed TV ({@link LiveTvLook}), which happens at every glance. */
    private static void connect(Minecraft mc, boolean viaTv, boolean viaLook, @org.jetbrains.annotations.Nullable LiveChatRoom.Pick pick) {
        connected = true;
        joinedViaTv = viaTv;
        cursor = -1;
        lastPollMs = 0;
        room = LiveChatRoom.roomOf(pick);
        signatures.clear();
        LiveBotReport.onJoined(); // Discord-linked readers get a report flag on Kick and Twitch lines
        if (viaLook && lookGreeted) {
            // A glance back: only a change of stream is worth a line.
            if (LiveChatRoom.announces(pick, role()) && !Objects.equals(room, lookRoomSaid)) {
                mc.gui.getChat().addMessage(withReport(roomLine(pick), pick));
            }
            lookRoomSaid = room;
            channelLink.reset();
            return;
        }
        Component connectedLine = Component.translatable(LiveChatRules.CONNECTED_KEY,
            LiveOptionsCommand.pathLink(LiveChatRules.PATH_KEY, ClientOptionsTab.STREAM, ClientOptionsTab.Row.LIVE_CHAT)).withStyle(ChatFormatting.GRAY);
        // [Report streamer] rides on the last line: the room line when there is one.
        boolean roomLine = LiveChatRoom.announces(pick, role());
        mc.gui.getChat().addMessage(roomLine ? connectedLine : withReport(connectedLine, pick));
        if (roomLine) mc.gui.getChat().addMessage(withReport(roomLine(pick), pick));
        channelLink.reset();
        if (viaLook) {
            lookGreeted = true;
            lookRoomSaid = room;
        }
        if (viaTv || viaLook) {
            join(mc);
            channelLink.onJoined(System.currentTimeMillis());
        }
    }

    /** What a TV reader's screen shows, for the room pick: a looked-at TV shows the one stream it is tuned to. */
    private static HeadViewerPanes.Choice panes(@Nullable LiveTvLook.Look look) {
        if (look == null) return HeadViewerPanes.choice();
        return look.stream() == 2 ? HeadViewerPanes.Choice.SECOND_ONLY : HeadViewerPanes.Choice.MAIN_ONLY;
    }

    /** The tip a line sent by looking at a TV earned ({@link LiveTvLook#claimTip}), once that line has printed. */
    private static void printWearTvTip(Minecraft mc) {
        if (wearTvTipAtMs == 0 || System.currentTimeMillis() < wearTvTipAtMs) return;
        wearTvTipAtMs = 0;
        mc.gui.getChat().addMessage(LiveChatRules.systemLine(
            Component.translatable(LiveChatRules.WEAR_TV_TIP_KEY).withStyle(ChatFormatting.GRAY)));
    }

    /**
     * Into another stream's room (or, the second stream gone, back to the one room): its own seqs, so the
     * chat starts again from its head; a TV viewer joins it so the streamer there sees them arrive.
     */
    private static void switchRoom(Minecraft mc, @org.jetbrains.annotations.Nullable LiveChatRoom.Pick pick) {
        room = LiveChatRoom.roomOf(pick);
        cursor = -1;
        lastPollMs = 0;
        restartLines.clear();
        LiveTakeoverChat.reset();
        signatures.clear();
        printed.clear();
        ChatReactionTracker.forgetLive();
        LiveChatFlip.forget();
        LiveBotReport.forget();
        LiveHonourChat.forget();
        LiveStreamerDelete.forget();
        if (LiveChatRoom.announces(pick, role())) mc.gui.getChat().addMessage(withReport(roomLine(pick), pick));
        channelLink.reset();
        if (joinedViaTv) {
            join(mc);
            channelLink.onJoined(System.currentTimeMillis());
        }
    }

    /** "Now chatting in Stream 2 (Bo)": which room this client just entered. */
    static Component roomLine(LiveChatRoom.Pick pick) {
        Component line = pick.streamer() == null || pick.streamer().isBlank()
            ? Component.translatable(ROOM_UNNAMED_KEY, pick.stream())
            : Component.translatable(ROOM_KEY, pick.stream(), pick.streamer());
        return line.copy().withStyle(ChatFormatting.GRAY);
    }

    /** {@code line} with {@link LiveReportButton}'s [Report streamer] for a viewer while someone is on air. */
    private static Component withReport(Component line, @Nullable LiveChatRoom.Pick pick) {
        return LiveReportButton.append(line, LiveStatusPoller.current(), role(), pick);
    }

    static final String ROOM_KEY = "chat.dungeontrain.live_room.now";
    static final String ROOM_UNNAMED_KEY = "chat.dungeontrain.live_room.now_unnamed";

    private static void join(Minecraft mc) {
        if (mc.getUser() == null) return;
        joinedBase = null; // a new room, or a relay that restarted: nobody there has confirmed yet
        sendJoin(mc, base(false), LiveGiftClient.canReceive(mc));
    }

    /** {@code eligible}: only a viewer who can take a Live Eye may be offered one ({@link LiveGiftClient#canReceive}). */
    private static CompletableFuture<LiveFeedClient.Result> sendJoin(Minecraft mc, String base, boolean eligible) {
        lastJoinMs = System.currentTimeMillis();
        return LiveFeedClient.chatJoin(base, mc.getUser().getProfileId(), mc.getUser().getName(), eligible, room)
            .thenApply(r -> {
                if (r.ok()) joinedBase = base;
                return r;
            });
    }

    /** Whether to tell {@code base} (the chat's relay) this viewer is in: hourly once it has confirmed, soon when it has not. Pure. */
    static boolean joinDue(@Nullable String joinedBase, String base, long lastJoinMs, long now) {
        return now - lastJoinMs >= (base.equals(joinedBase) ? REJOIN_MS : JOIN_RETRY_MS);
    }

    /**
     * Tell the relay this viewer is still in the room. Once it knows, never as one who could be offered a Live Eye: that
     * is what makes the relay tell the streamer someone joined, and nobody did.
     */
    static CompletableFuture<LiveFeedClient.Result> rejoin(Minecraft mc) {
        if (mc.getUser() == null) return CompletableFuture.completedFuture(new LiveFeedClient.Result(0, null, null));
        String base = currentBase();
        return sendJoin(mc, base, !base.equals(joinedBase) && LiveGiftClient.canReceive(mc));
    }

    /**
     * The relay restarting (LiveRelayRestart): each line in this player's language, not the relay's English,
     * at the gap the relay left after the one before, so a poll that brought several still reads 3, 2, 1.
     */
    private static void printRestartLines(Minecraft mc, long now) {
        while (!restartLines.isEmpty()) {
            ChatLine line = restartLines.peek();
            if (now < lastRestartPrintedMs + LiveRelayRestart.gapMs(lastRestartTs, line.ts())) return;
            restartLines.poll();
            lastRestartTs = line.ts();
            lastRestartPrintedMs = now;
            LiveRelayRestart.note(line.restart(), line.ts(), now);
            GuiMessageTag tag = mc.isSingleplayer() ? GuiMessageTag.systemSinglePlayer() : GuiMessageTag.system();
            mc.gui.getChat().addMessage(LiveRelayRestart.line(line.restart(), line.ts()), signatures.sign(line.seq()), tag);
        }
    }

    private static void disconnect() {
        connected = false;
        channelLink.reset();
        room = null;
        restartLines.clear();
        LiveTakeoverChat.reset();
        cursor = -1;
        signatures.clear();
        printed.clear();
        ChatReactionTracker.forgetLive();
        LiveChatFlip.forget();
        LiveBotReport.forget();
        LiveHonourChat.forget();
        LiveChatPlants.forget();
        LiveStreamerDelete.forget();
        LiveChatTranslatedPill.reset();
    }

    /** Logout / world change: forget the cursor and the connected line. */
    public static void reset() {
        disconnect();
        lastPollMs = 0;
        sendFailureLogged = false;
        tvChatReported = false;
        joinedViaTv = false;
        lookGreeted = false;
        lookRoomSaid = null;
        wearTvTipAtMs = 0;
        LiveTvLook.reset();
        translationNoticeShown = false;
        LiveChatRoom.reset();
        lastRestartTs = 0L;
        lastRestartPrintedMs = 0L;
        LiveRelayRestart.reset();
    }

    private static void deliver(Minecraft mc, ChatPage page, GiftNotices gifts, PlantNotices plants) {
        if (page.seq() < 0) return; // a failed poll leaves the cursor alone
        LiveChatPlants.onPage(plants, LiveStreamController.get().streaming());
        LiveChatTranslatedPill.setTranslator(page.translatedBy()); // first: this page's lines are credited to it
        if (cursor < 0) {
            cursor = page.seq(); // joined: start from now
            return;
        }
        if (LiveChatRules.restarted(cursor, page.seq())) {
            // The relay was redeployed: its ring starts again at 1 while the stream carries on. Follow
            // the new head or every later poll asks for seqs that will never come and chat goes silent.
            signatures.clear();
            printed.clear();
            ChatReactionTracker.forgetLive();
            LiveChatFlip.forget();
            LiveBotReport.forget();
            LiveHonourChat.forget();
            LiveStreamerDelete.forget();
            if (joinedViaTv) join(mc); // the restart forgot this viewer was in the room
            if (LiveRelayRestart.inWindow(System.currentTimeMillis())) {
                // An announced restart: the new ring holds only what was said since the boot (the "back"
                // line among it), so read it from the start next poll rather than skip to its head.
                cursor = 0;
                return;
            }
            cursor = page.seq();
        }
        if (mc.player == null || mc.level == null) return;
        UUID me = mc.getUser() != null ? mc.getUser().getProfileId() : null;
        // The tab list, not level.players(): that only holds players within render range.
        Set<UUID> here = new HashSet<>();
        Set<String> names = new HashSet<>();
        if (mc.getConnection() != null) {
            for (PlayerInfo p : mc.getConnection().getOnlinePlayers()) {
                here.add(p.getProfile().getId());
                names.add(p.getProfile().getName());
            }
        }
        ChatComponent chat = mc.gui.getChat();
        // The tag plain addMessage(Component) would pick, so a printed line looks exactly as before.
        GuiMessageTag tag = mc.isSingleplayer() ? GuiMessageTag.systemSinglePlayer() : GuiMessageTag.system();
        String myName = mc.getUser() != null ? mc.getUser().getName() : "";
        String readerLang = LiveChatTranslations.readerLang(mc.options.languageCode);
        // Translations off: every line as written, none swapped in late.
        boolean translate = LiveFeedClientConfig.liveChatTranslationOn();
        // The reader's Book languages: a line written in one of them is shown as written.
        List<ReadingLanguages.Entry> reads = ClientDisplayConfig.readingLanguages(mc.options.languageCode);
        boolean streaming = LiveStreamController.get().streaming();
        // This life's "the crowd" death page: who said what in the room while this player was on air.
        if (streaming) LiveLifeChat.onLines(page.lines(), me != null ? me.toString().replace("-", "") : null);
        for (ChatLine line : page.lines()) {
            if (line.restart() != null) {
                restartLines.add(line); // printed by printRestartLines, a second apart as the relay sent them
                continue;
            }
            if (line.poll() != null) {
                Component shown = LiveTakeoverChat.onPollLine(line.poll(), me);
                if (shown != null) chat.addMessage(shown, signatures.sign(line.seq()), tag);
                continue;
            }
            if (line.death() != null) {
                LiveHonourChat.onDeath(line.seq(), line.death().name()); // a flower may be planted for them
                // A TV watcher died (LiveDeathAnnounce): printed in this reader's language.
                if (LiveChatRules.showDeath(line.death(), myName, names)) {
                    int wording = ThreadLocalRandom.current().nextInt(LiveHonourChat.HINTS);
                    chat.addMessage(LiveHonourChat.withHint(LiveDeathAnnounce.line(mc, line), wording),
                        signatures.sign(line.seq()), tag);
                }
                continue;
            }
            if (line.honour() != null) {
                // Someone planted a flower for one of them: for everyone, the planter too.
                chat.addMessage(LiveHonourChat.line(line), signatures.sign(line.seq()), tag);
                continue;
            }
            if (line.left() != null) {
                // Who left something on the streamer's train: for everyone, in this reader's language.
                chat.addMessage(LiveChatRules.systemLine(LiveChatTexts.left(line.left(), streaming).withStyle(ChatFormatting.GRAY)),
                    signatures.sign(line.seq()), tag);
                continue;
            }
            if (line.channel() != null) {
                // A streamer's Twitch: a link here, in this reader's language.
                long at = System.currentTimeMillis();
                if (channelLink.showRelayLine(line.channel(), at)) {
                    chat.addMessage(LiveChannelLink.goLiveLine(line.channel()), signatures.sign(line.seq()), tag);
                }
                continue;
            }
            // Before shouldShow: someone in the streamer's own world counts too.
            LiveChatSpawnPacket spawn = streaming && line.moment() == null ? LiveChatSpawns.of(line) : null;
            if (spawn != null) DungeonTrainNet.sendToServer(spawn);
            // A player's own line names their uuid: what a streamer mute keys on once they rename.
            if (line.source() == LiveFeedClient.Source.GAME) LiveViewerMutes.learn(line.author(), line.uuid());
            boolean mine = me != null && line.uuid() != null && line.uuid().equalsIgnoreCase(me.toString().replace("-", ""));
            if (LiveChatRules.shouldShow(line, me, here, names)) {
                // The reader's own words are shown as typed, never translated back at them.
                printLine(mc, chat, tag, line, mine, mine || !translate || LiveChatTranslations.readsSource(line.src(), reads)
                    ? null : LiveChatTranslations.pick(line.tr(), readerLang));
            } else if (mine && line.fromGame()) {
                // Vanilla chat already printed it: remembered only for the flags of where it was translated to.
                printed.put(line.seq(), new Printed(line, false, true, mc.gui.getGuiTicks()));
            }
            if (mine) showReach(line, line.tr(), line.src(), readerLang);
            if (line.logRequest() != null && line.logRequest().isFor(myName, streaming)) {
                LogRequestClient.onLiveRequest(line.logRequest().id(), line.logRequest().full());
            }
        }
        if (streaming) {
            for (GiftJoin join : gifts.joins()) LiveGiftClient.onJoin(join);
        }
        String myId = me != null ? me.toString().replace("-", "") : null;
        for (GiftOffer offer : gifts.gifts()) {
            if (myId != null && offer.target().equalsIgnoreCase(myId)) LiveGiftClient.onOffer(offer, LiveStatusPoller.channel());
        }
        for (long seq : page.deleted()) {
            for (MessageSignature sig : signatures.takeAll(seq)) chat.deleteMessage(sig);
            printed.remove(seq);
            LiveHonourChat.onDeleted(seq);
        }
        for (LineTranslations t : page.translations()) {
            Printed p = printed.get(t.line());
            if (p != null && p.mine()) showReach(p.line(), t.tr(), t.src() != null ? t.src() : p.line().src(), readerLang);
            if (p == null || p.translated() || p.mine() || !translate) continue;
            if (LiveChatTranslations.readsSource(t.src() != null ? t.src() : p.line().src(), reads)) continue;
            String mine = LiveChatTranslations.pick(t.tr(), readerLang);
            if (mine == null) continue;
            applyLate(mc, chat, tag, p.line(), mine, LanguageFlags.flag(t.src() != null ? t.src() : p.line().src(), p.line().content()), p.printedTick());
        }
        for (LiveFeedClient.LineReactions r : page.reactions()) {
            ChatReactionTracker.applyLive(r.line(), r.list(), r.event());
        }
        if (streaming) LiveLifeChat.onReactions(page.reactions());
        cursor = LiveChatRules.nextCursor(cursor, page.seq());
    }

    /** The reader's own line shows the flags of the languages it was translated into, once there are any; hovering one shows that translation as its tooltip. */
    private static void showReach(ChatLine line, @Nullable Map<String, String> tr, @Nullable String src, @Nullable String readerLang) {
        MutableComponent flags = LanguageFlags.reach(tr, src, readerLang);
        if (flags != null) ChatReactionTracker.flagOwn(line.seq(), line.content(), flags);
    }

    /**
     * A line into chat, with its translation when one came with it: under it, in its place, or first with
     * the original under it. Without one, the line as before, remembered for a later translation.
     */
    private static void printLine(Minecraft mc, ChatComponent chat, GuiMessageTag tag, ChatLine line, boolean mine,
                                  @Nullable String translation) {
        long seq = line.seq();
        if (translation == null) {
            chat.addMessage(ChatReactionTracker.printLive(seq, LiveChatRules.line(line), mine, line.content()), signatures.sign(seq), tag);
            printed.put(seq, new Printed(line, false, mine, mc.gui.getGuiTicks()));
            return;
        }
        MutableComponent flag = LanguageFlags.flag(line.src(), line.content());
        switch (LiveFeedClientConfig.liveChatTranslation()) {
            case UNDER -> {
                chat.addMessage(ChatReactionTracker.printLive(seq, LiveChatRules.line(line), mine, line.content()), signatures.sign(seq), tag);
                printUnder(chat, tag, line, translation, true, flag);
            }
            case REPLACE -> {
                chat.addMessage(ChatReactionTracker.printLive(seq, LiveChatTranslations.flippableLine(line, translation, flag), mine, line.content()),
                    signatures.sign(seq), tag);
                flagHover.watchFlippable(flag, line, translation);
                LiveChatFlip.track(line, translation, flag);
            }
            case FIRST -> {
                chat.addMessage(ChatReactionTracker.printLive(seq, LiveChatTranslations.replacedLine(line, translation, flag), mine, line.content()),
                    signatures.sign(seq), tag);
                flagHover.watchReplaced(flag, line, translation);
                chat.addMessage(ChatReactionTracker.onOtherChat(LiveChatTranslations.underLine(line, line.content(), true)),
                    signatures.signPart(seq, 1), tag);
            }
        }
        printed.put(seq, new Printed(line, true, mine, mc.gui.getGuiTicks()));
        LiveChatTranslatedPill.noteTranslatedLine(mc.gui.getGuiTicks());
        noteTranslating(mc, chat);
    }

    /**
     * A translation that arrived after its line was printed: added under it, or swapped in where the line stands.
     * A line added under it reads {@code ↳ text} only while the original is still the newest line in chat;
     * after anything else, live or not, it carries the author's name.
     */
    private static void applyLate(Minecraft mc, ChatComponent chat, GuiMessageTag tag, ChatLine line, String translation,
                                  @Nullable MutableComponent flag, int printedTick) {
        long seq = line.seq();
        boolean adjacent = signatures.isNewest(seq, newestSignature(chat));
        switch (LiveFeedClientConfig.liveChatTranslation()) {
            case UNDER -> printUnder(chat, tag, line, translation, adjacent, flag);
            case REPLACE -> {
                if (!ChatReactionTracker.replaceLive(seq, LiveChatTranslations.flippableLine(line, translation, flag))) return;
                flagHover.watchFlippable(flag, line, translation);
                LiveChatFlip.track(line, translation, flag);
            }
            case FIRST -> {
                if (!ChatReactionTracker.replaceLive(seq, LiveChatTranslations.replacedLine(line, translation, flag))) return;
                flagHover.watchReplaced(flag, line, translation);
                chat.addMessage(ChatReactionTracker.onOtherChat(LiveChatTranslations.underLine(line, line.content(), adjacent)),
                    signatures.signPart(seq, 1), tag);
            }
        }
        printed.put(seq, new Printed(line, true, false, printedTick));
        // A line swapped in place keeps the tick it was printed at; one added under it is new.
        LiveChatTranslatedPill.noteTranslatedLine(LiveFeedClientConfig.liveChatTranslation() == LiveFeedClientConfig.LiveChatTranslation.UNDER ? mc.gui.getGuiTicks() : printedTick);
        noteTranslating(mc, chat);
    }

    /** A translation added under its line, its flag watched so hovering it shows the original. */
    private static void printUnder(ChatComponent chat, GuiMessageTag tag, ChatLine line, String translation, boolean adjacent,
                                   @Nullable MutableComponent flag) {
        Component shown = ChatReactionTracker.onOtherChat(LiveChatTranslations.underLine(line, translation, adjacent, flag));
        chat.addMessage(shown, signatures.signPart(line.seq(), 1), tag);
        flagHover.watchUnder(flag, line, adjacent, shown);
    }

    /** The signature of the newest line in chat (null when it has none, or chat is empty). */
    @Nullable
    private static MessageSignature newestSignature(ChatComponent chat) {
        List<GuiMessage> all = ((ChatComponentAccessor) chat).dungeontrain$getAllMessages();
        return all.isEmpty() ? null : all.get(0).signature();
    }

    /** Once a session, the first time a translation shows: what is happening, and where to change how it looks. */
    private static void noteTranslating(Minecraft mc, ChatComponent chat) {
        if (translationNoticeShown) return;
        translationNoticeShown = true;
        String lang = LiveChatTranslations.readerLang(mc.options.languageCode);
        chat.addMessage(Component.translatable(LiveChatTranslations.ON_KEY,
            LiveChatTranslations.langName(lang == null ? "en_us" : lang),
            LiveOptionsCommand.pathLink(LiveChatTranslations.PATH_KEY, ClientOptionsTab.STREAM, ClientOptionsTab.Row.LIVE_CHAT_TRANSLATION)).withStyle(ChatFormatting.GRAY));
    }

    /** The relay this client reads the chat from right now (a report goes where its line came from). */
    static String currentBase() {
        return base(LiveStreamController.get().streaming());
    }

    static String base(boolean streaming) {
        // A Live Eye waiting on a takeover claimed on the streamer's relay: its vote is in that room.
        boolean ownRelay = streaming || LiveStreamController.get().watchingWithEye();
        return ownRelay ? DungeonTrain.relayBaseUrl() : LiveFeedClient.viewerBase(LiveStatusPoller.channel());
    }
}
