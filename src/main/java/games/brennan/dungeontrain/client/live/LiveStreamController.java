package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.live.life.LiveLifeEvents;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.ClientOptionsTab;
import games.brennan.dungeontrain.client.ClientLanguage;
import games.brennan.dungeontrain.cheat.ApprovedModList;
import games.brennan.dungeontrain.client.live.audio.AudioMirror;
import games.brennan.dungeontrain.client.live.cinematic.CinematicPovInset;
import games.brennan.dungeontrain.client.live.cinematic.CinematicStreamPass;
import games.brennan.dungeontrain.client.live.audio.LiveAudioPump;
import games.brennan.dungeontrain.client.live.audio.LiveMic;
import games.brennan.dungeontrain.client.live.audio.MicCapture;
import games.brennan.dungeontrain.client.live.audio.StreamSoundPolicy;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.client.twitch.TwitchAccountState;
import games.brennan.dungeontrain.client.twitch.TwitchHandleCapture;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.client.social.SocialSwitches;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.relay.LatestReleaseCache;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.event.LiveFeedEvents;
import games.brennan.dungeontrain.net.LiveStreamEndedPacket;
import games.brennan.dungeontrain.net.LiveStreamPacket;
import games.brennan.dungeontrain.net.LiveClaimResultPacket;
import games.brennan.dungeontrain.player.LiveStage;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Claim;
import games.brennan.dungeontrain.net.relay.LiveTakeoverClient;
import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The streamer's side of the Live Feed, on the client that wears the headpiece.
 *
 * <pre>
 * IDLE --START--> WAIT_FFMPEG --ready--> CLAIMING --200--> STREAMING --stop--> IDLE
 *                                           |  ^
 *                                       409 v  | take over / ticket / void
 *                                         BLOCKED --request--> VOTING --rejected--> IDLE (a TV)
 *                                           '-- stay a viewer --> IDLE (a TV)
 * </pre>
 *
 * <p>BLOCKED and VOTING: someone else is on air, so the Live Eye works as a TV while its wearer
 * decides — {@link LiveTakeoverFlow} runs the prompt and the vote, and calls back here.</p>
 *
 * <p>Everything relay-facing happens here: claim the channel, then grab → encode → upload until
 * the server says stop, the relay says someone else took over (403 on presign), the player logs
 * out, the game closes, or ffmpeg dies. State changes run on the render thread; the encoder and
 * uploader have their own threads. Each stream has its own directory under
 * {@code <gamedir>/dungeontrain/live/}, deleted when it ends (and swept on the next start if a
 * crash left one behind).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LiveStreamController {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final LiveStreamController INSTANCE = new LiveStreamController();
    /** Session dirs a {@link LiveTeardown} is still flushing; the next stream's sweep leaves them be. */
    private static final Set<Path> TEARING_DOWN = ConcurrentHashMap.newKeySet();
    /** Game shutdown's whole budget for ending a stream, so a bad link cannot hang the quit. */
    static final long SHUTDOWN_BUDGET_MS = 8_000;
    /** Of that budget, what the final upload leaves for the relay stop. */
    private static final long RELAY_STOP_RESERVE_MS = 1_500;
    private static final long RELAY_STOP_MIN_MS = 500;
    /** The relay stop's wait on a teardown off the render thread. */
    private static final long RELAY_STOP_TIMEOUT_MS = 10_000;
    /** {@code deadlineMs} of a teardown that runs on its own thread, with each step's own timeout. */
    private static final long ASYNC = 0;
    /** Spawns and restarts the encoder off the render thread, one at a time so two never share a grabber. */
    private static final ExecutorService STARTER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dt-live-start");
        t.setDaemon(true);
        return t;
    });

    public enum State { IDLE, WAIT_FFMPEG, CLAIMING, BLOCKED, VOTING, STREAMING, STOPPING }

    private volatile State state = State.IDLE;
    private int generation; // bumps on every start/stop so a late async reply cannot act on a newer stream
    @Nullable private LiveFrameGrabber grabber;
    @Nullable private LiveEncoder encoder;
    /** The stream's sound, when Options → Stream → Stream sound is on and this client can do it. */
    @Nullable private LiveAudioPump audio;
    @Nullable private LiveUploader uploader;
    /** Adaptive quality: the upload's health (fed by the uploader) and the bitrate it picks; null when off. */
    @Nullable private LiveUploadHealth health;
    @Nullable private LiveQualityGovernor governor;
    /** Adaptive quality: this stream's one test of another upload route; null when off. */
    @Nullable private LiveRouteTrial routeTrial;
    /** An encoder swap to a new bitrate is under way (render thread). */
    private boolean switching;
    /** The claim's word on this streamer's mic: false = barred, so no track is added mid-stream either. */
    private boolean micRelayAllowed = true;
    /** Whether this stream holds a constant bitrate: the switch, and whether Kick gets the stream. */
    private LiveSteadyUpload steadyUpload = new LiveSteadyUpload(false, true);
    /** Stream seconds the encoders before the running one wrote: where its timestamps start. */
    private double tsOffsetSeconds;
    /** The streamer was told once this stream that their upload lowered the quality. */
    private boolean toldLowered;
    @Nullable private Claim claim;
    /** The worn Live Eye's id from the server's START; the relay matches reconnects by it. */
    private String eyeId = "";
    @Nullable private Path dir;
    private long lastGrabNs;
    private boolean grabbedThisFrame; // render thread: this frame was already read at an earlier point
    private long streamStartedMs;
    private int waitTicks;
    /** Gives up on a Vista ffmpeg download that stops moving ({@link FfmpegWait#STALL_MS}). */
    private final FfmpegWait ffmpegWait = new FfmpegWait();
    /** The Live Eye must be on this client's head: the server's START alone is not enough. */
    private final LiveHeadpieceGuard headpiece = new LiveHeadpieceGuard();
    /** How long the going-live line waits for the relay's first viewer count before saying 0. */
    private static final long LIVE_LINE_FALLBACK_MS = 10_000L;
    private final LiveViewerBands bands = new LiveViewerBands();
    private boolean announcedLive; // render thread: this stream's going-live line has been said
    private boolean announcedTikTok; // render thread: this stream's "also live on TikTok" line has been said
    /**
     * Render thread: the "Livestream ended" pop-up of a stream that ended by leaving the world, held
     * until the world is gone — vanilla's {@code Gui.onDisconnected} clears every toast after
     * LoggingOut fires, so one raised there would never be seen.
     */
    @Nullable private LiveStreamEndedToast.Reason endedAfterLeave;
    /** The streamer died and the broadcast carries on through the death screens ({@link LivePostMortem}). */
    private final LivePostMortem postMortem = new LivePostMortem();
    /** The death's offer to viewers, held until their TVs have shown it; null when none is waiting. */
    @Nullable private LiveDeathHandover handover;
    /** Tells the relay of the death once its message is here. */
    private final LiveDeathMark deathMark = new LiveDeathMark(LiveDeathAnnounce::takeStreamerDeath, LiveFeedClient::markDied);
    /** Render thread: inside {@link #onLoggingOut}, so any ended pop-up waits for the title screen. */
    private boolean leaving;

    private LiveStreamController() {
        // The mic switch turned on during a stream without a mic track: add one (joinMicMidStream).
        LiveMic.setMidStreamJoin(this::joinMicMidStream);
    }

    public static LiveStreamController get() {
        return INSTANCE;
    }

    public State state() {
        return state;
    }

    public boolean streaming() {
        return state == State.STREAMING;
    }

    /** The Live Eye is on, but someone else is live: it works as a TV while its wearer decides. */
    public boolean watchingWithEye() {
        return state == State.BLOCKED || state == State.VOTING;
    }

    /** Render thread: the running encoder, or null — for the {@code [live]} perf line. */
    @Nullable
    LiveEncoder encoder() {
        return encoder;
    }

    /** Render thread: the running frame grabber, or null — for the {@code [live]} perf line. */
    @Nullable
    LiveFrameGrabber grabber() {
        return grabber;
    }

    /** Wall-clock start of the current broadcast; meaningful only while {@link #streaming()}. */
    public long streamStartedMs() {
        return streamStartedMs;
    }

    /** How many are watching this broadcast, or −1 when not streaming or not yet known. */
    public int viewerCount() {
        LiveUploader u = uploader;
        return state == State.STREAMING && u != null ? u.viewers() : -1;
    }

    /** The playlist viewers load for this client's broadcast, or null when not streaming. */
    @Nullable
    public String playlistUrl() {
        Claim c = claim;
        return state == State.STREAMING && c != null ? c.playlistUrl() : null;
    }

    /**
     * This stream's segment length: the claim's (3 s by default while the server's Quicker Streams reward was on when
     * it was claimed), else the client config. Every consumer of the cadence (encoder, death hand-over and
     * clip, the head viewer's countdown, the life tracker) reads this, never the config directly.
     */
    public int segmentSeconds() {
        return segmentSecondsOf(claim);
    }

    /** This stream went out on the relay's second channel (Two Streams), so its own picture is the second stream's. */
    public boolean onSecondChannel() {
        Claim c = claim;
        return c != null && c.second();
    }

    static int segmentSecondsOf(@Nullable Claim c) {
        return c != null && c.segmentSeconds() > 0 ? c.segmentSeconds() : LiveFeedClientConfig.segmentSeconds();
    }

    /** This stream's whole cadence: the claim's segment length, window and keyframes, defaults for what it left out. */
    static LiveEncoder.Cadence cadenceOf(@Nullable Claim c) {
        return LiveEncoder.Cadence.of(segmentSecondsOf(c), c == null ? 0 : c.listSize(), c == null ? 0 : c.keyframeSeconds());
    }

    /** The stream's relay token (proves this client is the streamer, e.g. for a Live Eye gift), or null when not streaming. */
    @Nullable
    public String streamToken() {
        Claim c = claim;
        return state == State.STREAMING && c != null ? c.token() : null;
    }

    /** The worn Live Eye's id: the same across a reconnect, new for another eye. Empty before the first stream. */
    public String eyeId() {
        return eyeId;
    }

    // ---- server packets -----------------------------------------------------------------------

    public void onServerSaid(LiveStreamPacket packet) {
        switch (packet.action()) {
            case START -> start(packet.eyeId());
            // The ended pop-up says why; the server's burn line describes the Live Eye.
            case STOP_REPLACED -> stop(null, LiveStreamEndedToast.Reason.REPLACED);
            case STOP_DIED -> died();
            case STOP_LEFT -> stop(null, LiveStreamEndedToast.Reason.LEFT);
            case STOP_REMOVED -> stop(null, LiveStreamEndedToast.Reason.REMOVED);
            case STOP_FREE_PLAY -> stop(Component.translatable("chat.dungeontrain.live.free_play").withStyle(ChatFormatting.GRAY), LiveStreamEndedToast.Reason.FREE_PLAY);
            // The server's burn line and strike warning already said why.
            case STOP_MODERATED -> stop(null, LiveStreamEndedToast.Reason.MODERATED);
        }
    }

    // ---- post mortem --------------------------------------------------------------------------

    /**
     * The server says the streamer died (it has burned the Live Eye and cleared the streamer). A
     * broadcast that is already on air carries on through the death screens until the streamer ends
     * it (End Stream, {@link LiveRecOverlay}) or leaves; the relay offers it to viewers meanwhile, and
     * the first to accept cuts this one off. The offer waits until viewers have seen the death
     * ({@link LiveDeathHandover}). Anything not yet on air stops as before.
     */
    private void died() {
        Claim c = claim;
        if (state != State.STREAMING || c == null) {
            stop(null, LiveStreamEndedToast.Reason.DIED);
            return;
        }
        LOGGER.info("[DungeonTrain] live: streamer died; streaming on through the death screens");
        postMortem.begin();
        LiveLifeEvents.died();
        // A Live Eye put on from now wins the channel; the viewers' offer, and the Live chat's word of the death, wait
        // for the handover.
        deathMark.begin(c.token());
        LiveEncoder enc = encoder;
        double deathS = tsOffsetSeconds + (enc == null ? 0 : enc.framesWritten() / (double) Math.max(1, LiveFeedClientConfig.captureFps()));
        int segmentS = segmentSecondsOf(c);
        handover = new LiveDeathHandover(deathS, segmentS, System.currentTimeMillis());
        LOGGER.info("[DungeonTrain] live: death at {} s into the stream; offering it once segment {} is up",
            String.format(Locale.ROOT, "%.1f", deathS), handover.targetSegment());
        // The moment of death, cut from this stream's own segments: the first death page's backdrop
        // and the #live-eye offline post's GIF.
        Path d = dir;
        if (enc != null && d != null) LiveDeathClip.begin(d, deathS, segmentS, c.token());
    }

    /** Post-mortem tick: offer the stream to viewers once they have seen the death. */
    private void tickHandover() {
        deathMark.tick();
        LiveDeathHandover h = handover;
        Claim c = claim;
        if (h == null || c == null) return;
        long now = System.currentTimeMillis();
        long published = uploader == null ? -1 : uploader.publishedThrough();
        if (!h.release(published, now)) return;
        handover = null;
        LOGGER.info("[DungeonTrain] live: death on air for viewers (segment {} up, {} s after); offering the stream",
            published, h.waitedMs(now) / 1000);
        LiveFeedClient.died(c.token());
    }

    /** Streaming on after death — the death screens are what goes out. */
    public boolean postMortem() {
        return state == State.STREAMING && postMortem.active();
    }

    /** The End Stream button. */
    public void endPostMortem() {
        if (postMortem()) stop(null, LiveStreamEndedToast.Reason.DIED);
    }

    // ---- lifecycle ----------------------------------------------------------------------------

    private void start(String eyeId) {
        this.eyeId = eyeId == null ? "" : eyeId;
        LiveTakeoverFlow.newEye();
        LOGGER.info("[DungeonTrain] live stream requested by the server (ffmpeg {})", FfmpegSupport.state());
        if (state != State.IDLE) stop(null);
        // Livestreaming is a line on the first-launch consent card: the master "use the internet?"
        // switch and the Livestreaming switch both have to be on. Internet off → the headpiece goes
        // back in the inventory (FAILED, the no-burn exit) and chat links to the card; the server
        // usually refused it already, this covers a login before the consent sync landed.
        // Livestreaming off → DISABLED, which burns it.
        if (!DiscordPresenceClientConfig.isGranted()) {
            say(LiveFeedEvents.needsInternetLine());
            tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
            return;
        }
        if (!LiveFeedClientConfig.streamingEnabled()) {
            say(Component.translatable("chat.dungeontrain.live.disabled",
                    LiveOptionsCommand.pathLink("chat.dungeontrain.live.disabled.path", ClientOptionsTab.STREAM, ClientOptionsTab.Row.LIVESTREAM))
                .withStyle(ChatFormatting.GRAY));
            tellServerEnded(LiveStreamEndedPacket.Reason.DISABLED);
            return;
        }
        generation++;
        state = State.WAIT_FFMPEG;
        waitTicks = 0;
        FfmpegSupport.aacEncoder(); // probe off-thread now, so it has its answer by the time the claim lands
        headpiece.reset();
        switch (FfmpegSupport.state()) {
            case OFF, FAILED -> {
                sayNoFfmpeg();
                state = State.IDLE;
                tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
            }
            case DOWNLOADING -> {
                FfmpegSupport.watch();
                ffmpegWait.reset(System.currentTimeMillis());
                say(Component.translatable("chat.dungeontrain.live.preparing").withStyle(ChatFormatting.GRAY));
            }
            // No claim until the Live Eye is on: claiming cuts off whoever streams in another world.
            // Not on yet (login: the inventory may land after START) → the tick claims once it is.
            case READY -> { if (headpieceWorn()) claimChannel(false, null); }
        }
    }

    /** No ffmpeg on this client: the line, with the button that sets it up ({@link FfmpegHint}). */
    private static void sayNoFfmpeg() {
        say(Component.translatable("chat.dungeontrain.live.no_ffmpeg").withStyle(ChatFormatting.RED)
            .append(" ")
            .append(FfmpegHint.installButton()));
    }

    /** The Live Eye is on this client's own head, as far as this client can see. */
    private static boolean headpieceWorn() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.LIVE_HEADPIECE.get());
    }

    /**
     * Ends a stream whose Live Eye is not on this client's head ({@link LiveHeadpieceGuard}). The
     * server hears FAILED, the no-burn exit: a real take-off was already burned and cleared by the
     * server, so this only reaches a server that still thinks it is worn, and that hands it back.
     * True when the stream ended.
     */
    private boolean checkHeadpiece() {
        LiveHeadpieceGuard.Verdict v = headpiece.tick(headpieceWorn(), state == State.STREAMING);
        if (v == LiveHeadpieceGuard.Verdict.NONE) return false;
        if (v == LiveHeadpieceGuard.Verdict.REFUSE) {
            LOGGER.warn("[DungeonTrain] live stream refused: headpiece not worn");
            stop(null);
        } else {
            LOGGER.info("[DungeonTrain] live stream ended: headpiece no longer worn");
            stop(null, LiveStreamEndedToast.Reason.REMOVED);
        }
        tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
        return true;
    }

    /** Client tick: finish waiting for ffmpeg, and watch the encoder while streaming. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        INSTANCE.tick();
    }

    private void tick() {
        LiveDeathClip.tick();
        if (endedAfterLeave != null && Minecraft.getInstance().level == null) {
            Minecraft.getInstance().getToasts().addToast(new LiveStreamEndedToast(endedAfterLeave));
            endedAfterLeave = null;
        }
        if (postMortem.active()) {
            if (state != State.STREAMING) {
                postMortem.clear();
                handover = null;
            } else if (tickPostMortem()) {
                return;
            } else {
                tickHandover();
            }
        }
        if (state != State.IDLE && state != State.STOPPING && !postMortem.active() && checkHeadpiece()) return;
        if (state == State.WAIT_FFMPEG) {
            if (FfmpegSupport.state() == FfmpegSupport.State.READY) {
                if (headpieceWorn()) claimChannel(false, null);
                return;
            }
            if (++waitTicks % 20 != 0) return;
            switch (FfmpegSupport.state()) {
                case OFF, FAILED -> {
                    sayNoFfmpeg();
                    state = State.IDLE;
                    tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
                }
                default -> giveUpIfStalled(System.currentTimeMillis());
            }
        } else if (state == State.STREAMING && encoder != null && encoder.died()) {
            if (audio != null && restartWithoutSound()) return;
            stop(Component.translatable("chat.dungeontrain.live.encoder_died").withStyle(ChatFormatting.RED), LiveStreamEndedToast.Reason.FAILED);
            tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
        } else if (state == State.STREAMING) {
            announceViewers(System.currentTimeMillis());
            if (++qualityTicks % QUALITY_CHECK_TICKS == 0) {
                tickQuality(System.currentTimeMillis());
                tickSteadyUpload(System.currentTimeMillis());
            }
            // The approved list can change under a running stream (the relay's overlay revokes a mod).
            if (audio != null && ++waitTicks % MOD_RECHECK_TICKS == 0) AudioMirror.setSilenced(!soundAllowedByMods(false));
            // A mic ban that landed on a heartbeat (LiveUploader): the same line as a ban at claim time, once.
            if (LiveMic.takeBarredNotice()) sayMicBarred();
            // A relay too old to count a mid-stream mic track: the voice waits for the next stream.
            if (LiveMic.takeHeldNotice()) say(Component.translatable("chat.dungeontrain.live.mic_next_stream").withStyle(ChatFormatting.YELLOW));
        }
    }

    /** The relay has the mic turned off for this streamer: at claim time, or mid-stream on a heartbeat. */
    static void sayMicBarred() {
        say(Component.translatable("chat.dungeontrain.live.mic_barred").withStyle(ChatFormatting.GRAY));
    }

    /**
     * Once a second while WAIT_FFMPEG: Vista's future never completes while its download hangs, so
     * a percentage that stands still for {@link FfmpegWait#STALL_MS} ends the stream the no-burn way
     * (the headpiece goes back to the inventory) with a line saying why.
     */
    private void giveUpIfStalled(long nowMs) {
        FfmpegSupport.watch();
        FfmpegSupport.logProgress(nowMs);
        if (!ffmpegWait.tick(FfmpegSupport.downloadProgress(), nowMs)) return;
        LOGGER.warn("[DungeonTrain] live stream gave up: Vista's ffmpeg download made no progress for {} s (at {}, {} s in)",
            FfmpegWait.STALL_MS / 1000, ffmpegWait.lastProgress() >= 0 ? ffmpegWait.lastProgress() + "%" : "no percentage",
            ffmpegWait.elapsedMs(nowMs) / 1000);
        say(Component.translatable("chat.dungeontrain.live.ffmpeg_timeout").withStyle(ChatFormatting.RED));
        state = State.IDLE;
        tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
    }

    /** Ends a post-mortem stream nobody is watching the death screens of any more. True when it ended. */
    private boolean tickPostMortem() {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.screen;
        boolean dead = mc.player != null && mc.player.isDeadOrDying();
        boolean alive = mc.player != null && mc.player.isAlive();
        if (!postMortem.tick(screen == null ? null : screen.getClass(), dead, alive)) return false;
        LOGGER.info("[DungeonTrain] live: post-mortem stream ended ({})", alive ? "respawned" : "no death screen");
        stop(null, LiveStreamEndedToast.Reason.DIED);
        return true;
    }

    /**
     * "You are now live on" and its logo row ({@link LiveWatchLinks}) then "N people
     * watching" once the relay's first viewer count lands (or after
     * {@link #LIVE_LINE_FALLBACK_MS} with none, as 0) and the mic line ({@link LiveMicHint}), then a line each time the count settles in a
     * new band ({@link LiveViewerBands}).
     */
    /**
     * "You are also live on [TikTok]", once per stream, the first time the relay's heartbeat reply says TikTok is
     * showing this stream ({@link LiveUploader#tiktokLive}). TikTok picks a stream up some seconds after it starts,
     * and only when the official account is broadcasting, so it cannot be part of the going-live line.
     */
    private void announceTikTok() {
        LiveUploader u = uploader;
        if (announcedTikTok || u == null || !u.tiktokLive()) return;
        announcedTikTok = true;
        say(LiveWatchLinks.alsoOnTikTok());
    }

    private void announceViewers(long nowMs) {
        int viewers = viewerCount();
        if (!announcedLive) {
            if (viewers < 0 && nowMs - streamStartedMs < LIVE_LINE_FALLBACK_MS) return;
            int shown = Math.max(0, viewers);
            announcedLive = true;
            bands.start(shown);
            say(LiveWatchLinks.line(claim));
            say(PluralRules.clause(ClientLanguage.selected(), "chat.dungeontrain.live.watching", shown)
                .withStyle(ChatFormatting.GREEN));
            Component mic = LiveMicHint.line(audio != null);
            if (mic != null) say(mic);
            sayShoutoutHint();
            return;
        }
        announceTikTok();
        if (bands.update(viewers, nowMs)) {
            say(PluralRules.clause(ClientLanguage.selected(), "chat.dungeontrain.live.viewers", viewers)
                .withStyle(ChatFormatting.GRAY));
        }
    }

    /**
     * No Twitch saved for this player (the relay said so at claim): "Drop your Twitch username or URL in
     * chat for a free shout-out…", with a click to turn the reminder off, and open the chat capture
     * ({@link TwitchHandleCapture}). Not in Kid mode; not when the switch is off.
     */
    private void sayShoutoutHint() {
        if (ClientDisplayConfig.isKidMode() || !LiveFeedClientConfig.twitchShoutoutHint()) return;
        if (claim == null || claim.twitch() != null || TwitchAccountState.linkedLogin() != null) return;
        MutableComponent off = Component.literal("[").append(Component.translatable("chat.dungeontrain.twitch.hint_turn_off")).append("]")
            .withStyle(s -> s.withColor(ChatFormatting.DARK_GRAY)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/twitch hint off")));
        say(Component.translatable("chat.dungeontrain.twitch.shoutout_hint").withStyle(ChatFormatting.GRAY).append(" ").append(off));
        TwitchHandleCapture.open();
    }

    /**
     * {@code takeover}: the player chose Take over past the holder's protected minutes; {@code ticket}:
     * an approved vote's pass. Without either, a claim against someone on air comes back as the prompt.
     */
    private void claimChannel(boolean takeover, @Nullable String ticket) {
        Minecraft mc = Minecraft.getInstance();
        UUID uuid = mc.getUser() != null ? mc.getUser().getProfileId() : null;
        String name = mc.getUser() != null ? mc.getUser().getName() : "";
        if (uuid == null) { state = State.IDLE; return; }
        state = State.CLAIMING;
        int gen = generation;
        LatestReleaseCache.refreshIfStale();
        LiveClaimInfo info = LiveClaimInfo.of(VersionInfo.VERSION, LatestReleaseCache.latestVersion(),
            VersionInfo.LAST_UPDATE_DATE, LocalDate.now(ZoneOffset.UTC),
            LiveFeedClientConfig.liveChat(), ClientDisplayConfig.isKidMode());
        // Off the record: Free Play or Test mode.
        boolean freePlay = mc.player != null && LiveLife.offRecord(mc.player);
        LiveFeedClient.Life life = new LiveFeedClient.Life(LiveLife.current(), freePlay, VersionInfo.VERSION);
        CompletableFuture<Boolean> aac = LiveFeedClientConfig.streamAudio()
            ? FfmpegSupport.aacEncoder() : CompletableFuture.completedFuture(false);
        // Won a dead streamer's takeover: that ticket carries the claim past the relay's tenure check
        // (an approved takeover vote's ticket does the same).
        String deathTicket = LiveTakeoverOffer.takeTicket(System.currentTimeMillis());
        // Only asks to stream a mic when there is one to stream (and it needs the stream's sound).
        boolean micWanted = LiveFeedClientConfig.streamAudio() && LiveMic.available();
        LiveFeedClient.claim(uuid, name, eyeId, info, life, takeover, ticket, deathTicket, micWanted,
                SocialSwitches.streamOff(ClientDisplayConfig.socialsOff()))
            .thenAcceptBothAsync(aac, (result, hasAac) -> {
            if (gen != generation || state != State.CLAIMING) return;
            LiveTakeoverClient.Holder holder = LiveTakeoverClient.parseBlocked(result);
            if (holder != null) {
                // Someone else is on air: the Live Eye works as a TV while its wearer decides.
                state = State.BLOCKED;
                LiveTakeoverFlow.blocked(holder);
                return;
            }
            if (result.forbidden() && "banned".equals(result.str("error"))) {
                // The text-filter ladder has this player banned from the Live Eye; the server burns it
                // on BANNED and says for how long.
                state = State.IDLE;
                tellServerEnded(LiveStreamEndedPacket.Reason.BANNED);
                return;
            }
            Claim c = LiveFeedClient.parseClaim(result);
            if (c == null) {
                say(Component.translatable("chat.dungeontrain.live.unreachable").withStyle(ChatFormatting.RED));
                state = State.IDLE;
                tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
                return;
            }
            // The channel is ours: the server makes this player its streamer (and turns the previous
            // one's Live Eye into a TV).
            tellServerTakeover(LiveClaimResultPacket.Result.LIVE, c.prevName() == null ? "" : c.prevName(),
                LiveStage.Times.fromClaim(result.body(), c.second()));
            LiveFeedClient.MicPolicy mic = LiveFeedClient.parseMic(result);
            micRelayAllowed = mic.allowed();
            if (micWanted && !mic.allowed()) sayMicBarred();
            beginStreaming(c, hasAac, micWanted && mic.allowed());
        }, mc);
    }

    // ---- takeover (LiveTakeoverFlow) -----------------------------------------------------------

    /** Request takeover pressed: the vote is running. False when not blocked. */
    boolean beginVote() {
        if (state != State.BLOCKED) return false;
        state = State.VOTING;
        return true;
    }

    /** The vote could not open: back to deciding. */
    void backToBlocked() {
        if (state == State.VOTING) state = State.BLOCKED;
    }

    /** Claim again — Take over, an approved vote's ticket, or a vote that came back void. */
    void retryClaim(boolean takeover, @Nullable String ticket) {
        if (state != State.BLOCKED && state != State.VOTING) return;
        if (!headpieceWorn()) return; // the guard ends it on its own
        claimChannel(takeover, ticket);
    }

    /** Stay a viewer: the server turns the Live Eye into a TV. */
    void stayViewer() {
        if (state != State.BLOCKED && state != State.VOTING) return;
        generation++;
        state = State.IDLE;
        tellServerTakeover(LiveClaimResultPacket.Result.STAYED_VIEWER);
    }

    /** The audience voted it down: the server turns the Live Eye into a TV. */
    void takeoverRejected() {
        if (state != State.VOTING) return;
        generation++;
        state = State.IDLE;
        tellServerTakeover(LiveClaimResultPacket.Result.REJECTED);
    }

    private static void tellServerTakeover(LiveClaimResultPacket.Result result) {
        tellServerTakeover(result, "", LiveStage.Times.DEFAULTS);
    }

    /**
     * {@code cutOff}: who the relay cut off for this claim, or empty (the server turns their Live Eye into a TV).
     * {@code stages}: how long until this stream reaches Live: Vote and Live: Open, for the Live effect.
     */
    private static void tellServerTakeover(LiveClaimResultPacket.Result result, String cutOff, LiveStage.Times stages) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) PacketDistributor.sendToServer(new LiveClaimResultPacket(result, cutOff, stages));
    }

    /**
     * Render thread, still CLAIMING: everything that must happen here (the GL grabber, the sound
     * mirror) is set up, then ffmpeg is spawned on {@link #STARTER} and {@link #adoptEncoder} flips
     * to STREAMING back on the render thread. The claim is held from here so a stop meanwhile still
     * tells the relay.
     */
    private void beginStreaming(Claim c, boolean aac, boolean micAllowed) {
        Minecraft mc = Minecraft.getInstance();
        int gen = generation;
        try {
            sweepStaleDirs();
            LiveDeathClip.forget();
            Path d = liveRoot().resolve(c.session());
            Files.createDirectories(d);
            boolean adaptive = LiveFeedClientConfig.adaptiveQuality();
            int learned = adaptive ? LiveFeedClientConfig.learnedUploadKbps() : 0;
            // HD Streams: the claim may raise the picture (and bitrate) for this whole stream (LiveHdVideo).
            int configuredW = LiveFeedClientConfig.captureWidth();
            // Sound's share sized for a mic track too, so the upload check never under-counts it.
            boolean hd = LiveHdVideo.applies(configuredW, c.video(), learned, LiveEncoder.audioKbps(true));
            int wantW = LiveHdVideo.width(configuredW, c.video(), hd);
            int boxW = LiveQualityGovernor.startWidth(wantW, learned);
            // The streamer's own window shape inside that size, fixed for the stream (LiveAspect).
            RenderTarget main = mc.getMainRenderTarget();
            int[] size = LiveAspect.frameSize(boxW, LiveFeedClientConfig.heightFor(boxW), main.width, main.height);
            int w = size[0];
            int h = size[1];
            var ffmpeg = FfmpegSupport.get();
            if (ffmpeg == null) throw new IOException("ffmpeg vanished");
            StreamNameTag.prepare();
            TwitchAccountState.refresh(() -> { }); // a saved handle suppresses the shout-out hint
            claim = c;
            dir = d;
            LiveFrameGrabber grab = new LiveFrameGrabber(w, h);
            grabber = grab;
            int fps = LiveFeedClientConfig.captureFps();
            int bitrate = LiveHdVideo.kbps(LiveFeedClientConfig.bitrateKbps(), c.video(), hd);
            LiveEncoder.Cadence cadence = cadenceOf(c);
            boolean save = LiveFeedClientConfig.saveBandwidth();
            steadyUpload = new LiveSteadyUpload(LiveFeedClientConfig.constantBitrate(), c.outputs().kickPaused());
            boolean steady = steadyUpload.wanted();
            // Off, not possible here, or an unapproved mod loaded (it could play anything):
            // the stream goes out without sound, as before.
            audio = LiveFeedClientConfig.streamAudio() && soundAllowedByMods(true) ? LiveAudioPump.open(aac, micAllowed) : null;
            int audioPort = audio == null ? 0 : audio.port();
            // A mic track rides the stream's sound: two audio tracks for the whole stream, the mic off to start.
            boolean micTrack = audio != null && audio.withMic();
            LiveMic.startStream(micTrack);
            int ceiling = LiveEncoder.effectiveBitrateKbps(bitrate, save);
            int audioKbps = audio == null ? 0 : LiveEncoder.audioKbps(micTrack);
            int kbps = adaptive ? LiveQualityGovernor.startKbps(ceiling, learned, audioKbps) : ceiling;
            health = new LiveUploadHealth(cadence.segmentSeconds());
            governor = adaptive ? new LiveQualityGovernor(ceiling, kbps, audioKbps, cadence.segmentSeconds(), System.currentTimeMillis()) : null;
            routeTrial = adaptive ? new LiveRouteTrial(cadence.segmentSeconds()) : null;
            LiveRoutePicker.newStream();
            switching = false;
            tsOffsetSeconds = 0;
            toldLowered = false;
            if (c.video() != null && !hd) LOGGER.info("[DungeonTrain] live quality: HD Streams is on, but this stream keeps its own size ({} wide; last upload {} kbit/s)", configuredW, learned);
            if (hd) LOGGER.info("[DungeonTrain] live quality: HD Streams is on, streaming up to {} wide at {} kbit/s", wantW, ceiling);
            if (kbps < ceiling || boxW < wantW) {
                LOGGER.info("[DungeonTrain] live quality: starting at {}x{} {} kbit/s (set {} kbit/s) for the {} kbit/s upload measured last stream",
                    w, h, kbps, ceiling, learned);
            }
            CompletableFuture.supplyAsync(() -> spawnEncoder(ffmpeg, grab, d, fps, kbps, cadence, audioPort, micTrack, save, steady, null), STARTER)
                .whenCompleteAsync((enc, err) -> adoptEncoder(gen, enc, err, fps), mc);
        } catch (Exception e) {
            failStart(e);
        }
    }

    /** Render thread: the encoder spawned for stream {@code gen} is up (or failed) — go live with it. */
    private void adoptEncoder(int gen, @Nullable LiveEncoder enc, @Nullable Throwable err, int fps) {
        if (gen != generation || state != State.CLAIMING) {
            if (enc != null) closeEncoderAsync(enc); // stopped meanwhile; the teardown already ran
            return;
        }
        Claim c = claim;
        Path d = dir;
        if (err != null || enc == null || c == null || d == null) {
            failStart(err != null ? err : new IllegalStateException("stream state lost while starting"));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        encoder = enc;
        if (audio != null) audio.start(enc::framesWritten, fps);
        LiveUploadHealth h = health != null ? health : new LiveUploadHealth(segmentSecondsOf(c));
        uploader = new LiveUploader(d, c.token(), by -> mc.execute(() -> cutOff(by)), h);
        streamStartedMs = System.currentTimeMillis();
        state = State.STREAMING;
        LiveLifeEvents.stintStarted(segmentSecondsOf(c));
        LiveEncoder.Cadence cadence = cadenceOf(c);
        LOGGER.info("[DungeonTrain] live stream started: session {} {}x{} @ {} fps, {} kbit/s{}{}{}, {} s segments x{}, {} s keyframes, playlist {}",
            c.session(), grabber == null ? 0 : grabber.width(), grabber == null ? 0 : grabber.height(),
            fps, enc.videoKbps(), governor != null ? " (adaptive)" : "", audio == null ? "" : LiveMic.enabled() ? " with sound and a mic track" : " with sound", (enc.saveBandwidth() ? ", saving bandwidth" : "") + (enc.constantBitrate() ? ", constant bitrate" : ""),
            cadence.segmentSeconds(), cadence.listSize(), cadence.keyframeSeconds(), c.playlistUrl());
        announcedLive = false;
        announcedTikTok = false;
        if (c.prevName() != null) say(Component.translatable("chat.dungeontrain.live.took_over", c.prevName()).withStyle(ChatFormatting.GRAY));
        // Two Streams: the relay gave this player the second channel instead of the takeover prompt.
        if (c.second()) say(Component.translatable("chat.dungeontrain.live.second_stream").withStyle(ChatFormatting.GRAY));
    }

    /** Render thread: the stream could not start — say so, free what was set up, hand the headpiece back. */
    private void failStart(Throwable e) {
        LOGGER.error("[DungeonTrain] live stream could not start", e);
        say(Component.translatable("chat.dungeontrain.live.encoder_died").withStyle(ChatFormatting.RED));
        generation++;
        teardown(false, ASYNC, null, LiveLifeEvents.lifeForScreen());
        state = State.IDLE;
        tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
    }

    /** {@link #STARTER} thread: spawning ffmpeg can take a while, so never on the render thread. {@code videoKbps} is sent as it is. */
    private static LiveEncoder spawnEncoder(FFmpeg ffmpeg, LiveFrameGrabber grab, Path d, int fps, int videoKbps,
                                            LiveEncoder.Cadence cadence, int audioPort, boolean micTrack, boolean saveBandwidth,
                                            boolean constantBitrate, @Nullable LiveEncoder.Resume resume) {
        try {
            return new LiveEncoder(ffmpeg, grab, d, fps, videoKbps, cadence, audioPort, micTrack, saveBandwidth, constantBitrate, resume);
        } catch (IOException e) {
            throw new CompletionException(e);
        }
    }

    /** An encoder nobody will use: closed on the teardown thread (closing blocks for seconds). */
    private static void closeEncoderAsync(LiveEncoder enc) {
        LiveTeardown.runAsync(List.of(new LiveTeardown.Step("stray encoder", enc::close)), () -> { });
    }

    /**
     * ffmpeg died on a stream with sound before anything went out — most likely it could not open the
     * sound input. Rather than end the broadcast, start the encoder again without sound, as it would
     * have been with the setting off. Only before the first upload: a fresh encoder numbers its
     * segments from 0 again. True when the stream carries on.
     *
     * <p>Closing the old encoder and sound blocks for seconds, so it runs on {@link #STARTER}, as does
     * the new spawn; the tick's died-check skips while {@code encoder} is null in between.</p>
     */
    private boolean restartWithoutSound() {
        LiveUploader up = uploader;
        var ffmpeg = FfmpegSupport.get();
        LiveFrameGrabber grab = grabber;
        Path d = dir;
        LiveEncoder old = encoder;
        LiveAudioPump snd = audio;
        if (up == null || up.segmentsUploaded() > 0 || ffmpeg == null || grab == null || d == null
            || old == null || snd == null) return false;
        LOGGER.warn("[DungeonTrain] live encoder failed with stream sound on; carrying on without sound");
        // Said, not just logged: a silent fallback hid FFmpeg 9 dropping every stream's sound for a week.
        say(Component.translatable("chat.dungeontrain.live.sound_off_failed").withStyle(ChatFormatting.GRAY));
        audio = null;
        LiveMic.endStream(); // no sound input, so no mic track either
        encoder = null;
        int gen = generation;
        int fps = LiveFeedClientConfig.captureFps();
        int kbps = old.videoKbps();
        LiveEncoder.Cadence cadence = cadenceOf(claim);
        boolean save = old.saveBandwidth();
        boolean steady = old.constantBitrate();
        CompletableFuture.supplyAsync(() -> {
            snd.close();
            old.close();
            return spawnEncoder(ffmpeg, grab, d, fps, kbps, cadence, 0, false, save, steady, null);
        }, STARTER).whenCompleteAsync((enc, err) -> {
            if (gen != generation || state != State.STREAMING) {
                if (enc != null) closeEncoderAsync(enc);
                return;
            }
            if (err != null || enc == null) {
                LOGGER.error("[DungeonTrain] live encoder could not restart without sound", err);
                stop(Component.translatable("chat.dungeontrain.live.encoder_died").withStyle(ChatFormatting.RED), LiveStreamEndedToast.Reason.FAILED);
                tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
                return;
            }
            encoder = enc;
        }, Minecraft.getInstance());
        return true;
    }

    /** How often a stream asks the governor whether the upload calls for another bitrate (2 s). */
    private static final int QUALITY_CHECK_TICKS = 40;
    private int qualityTicks;

    /** Render thread, STREAMING: switch bitrate when the upload's health calls for it. */
    private void tickQuality(long nowMs) {
        LiveQualityGovernor gov = governor;
        LiveUploadHealth h = health;
        LiveEncoder enc = encoder;
        if (gov == null || h == null || enc == null || switching || postMortem.active()) return;
        LiveUploadHealth.Snapshot snap = h.snapshot();
        if (tickRouteTrial(gov, h, snap, nowMs)) return;
        gov.decide(snap, nowMs).ifPresent(kbps -> {
            if (kbps == enc.videoKbps()) return;
            LOGGER.info("[DungeonTrain] live quality {} -> {} kbit/s (upload {} kbit/s, busy {}% of the time over {} segment(s))",
                enc.videoKbps(), kbps, snap.throughputKbps(), Math.round(snap.utilisation() * 100), snap.samples());
            restartEncoder(kbps, false, enc.constantBitrate());
        });
    }

    /**
     * Render thread, STREAMING: test another upload route when the upload stays slow at a lowered quality
     * ({@link LiveRouteTrial}). True while the test holds quality changes back.
     */
    private boolean tickRouteTrial(LiveQualityGovernor gov, LiveUploadHealth h, LiveUploadHealth.Snapshot snap, long nowMs) {
        LiveRouteTrial trial = routeTrial;
        if (trial == null) return false;
        switch (trial.step(snap, gov.lowered(), gov.settled(nowMs), LiveRoutePicker.canSpeedTest(), LiveRoutePicker.speedTesting(), nowMs)) {
            case START -> {
                LiveRoutePicker.startSpeedTest();
                h.restart();
                LOGGER.info("[DungeonTrain] live route: upload still slow ({} kbit/s, busy {}% of the time); testing {}",
                    snap.throughputKbps(), Math.round(snap.utilisation() * 100), LiveRoutePicker.currentId(LiveRoutePicker.Lane.UPLOAD));
            }
            case KEEP -> {
                LiveRoutePicker.endSpeedTest(true);
                LOGGER.info("[DungeonTrain] live route: {} is faster ({} -> {} kbit/s); this stream stays on it",
                    LiveRoutePicker.currentId(LiveRoutePicker.Lane.UPLOAD), trial.beforeKbps(), snap.throughputKbps());
            }
            case BACK -> {
                LiveRoutePicker.endSpeedTest(false);
                h.restart();
                LOGGER.info("[DungeonTrain] live route: the other route was no better ({} -> {} kbit/s over {} segment(s)); back on {}",
                    trial.beforeKbps(), snap.throughputKbps(), snap.samples(), LiveRoutePicker.currentId(LiveRoutePicker.Lane.UPLOAD));
            }
            case NONE -> { }
        }
        return trial.running();
    }

    /** Render thread, STREAMING: Kick started or stopped getting this stream, so the constant bitrate follows. */
    private void tickSteadyUpload(long nowMs) {
        LiveUploader up = uploader;
        LiveEncoder enc = encoder;
        if (up == null || enc == null || switching || postMortem.active()) return;
        // Too much video for a padded segment: both kinds of encoder are the same, so a swap gains nothing.
        if (!LiveEncoder.constantBitrate(enc.videoKbps(), segmentSecondsOf(claim))) return;
        if (!steadyUpload.shouldSwitch(up.kickPaused(), enc.constantBitrate(), nowMs)) return;
        boolean steady = steadyUpload.wanted();
        LOGGER.info("[DungeonTrain] live quality: Kick {} this stream now; constant bitrate {}", steady ? "gets" : "does not get", steady ? "on" : "off");
        restartEncoder(enc.videoKbps(), false, steady);
    }

    /**
     * Render thread, from the mic switch ({@link LiveMic#setMidStreamJoin}): the mic went on during a
     * stream without a mic track. With stream sound on, the encoder is swapped for one with a mic track
     * ({@link #restartEncoder}) and the voice is held silent until the relay counts the track
     * ({@link LiveMic#relayTrack}). Otherwise the voice joins from the next stream.
     */
    private LiveMic.Toggle joinMicMidStream() {
        if (state != State.STREAMING || audio == null || encoder == null || switching || postMortem.active()) {
            return LiveMic.Toggle.NEXT_STREAM;
        }
        if (!micRelayAllowed) return LiveMic.Toggle.BARRED;
        if (MicCapture.devices().isEmpty()) return LiveMic.Toggle.NO_DEVICE;
        LOGGER.info("[DungeonTrain] live mic: switched on mid-stream; adding a mic track");
        restartEncoder(encoder.videoKbps(), true, encoder.constantBitrate());
        return LiveMic.Toggle.JOINING;
    }

    /**
     * Swaps the encoder for one at {@code kbps}, in the same session: the new one carries on the old
     * one's playlist, segment numbers and clock ({@link LiveEncoder.Resume}), so viewers, the relay's
     * renditions and Twitch's copy see a discontinuity, not a new stream. The uploader is held while the
     * old one writes its ENDLIST, which is taken out again before anyone sees it. Sound needs its own
     * pump again (one ffmpeg connection each), opened back on the render thread. {@code addMic}: the new
     * encoder gains a mic track (a mid-stream mic, {@link #joinMicMidStream}); otherwise the track layout
     * stays as it was. {@code steady}: the new encoder holds a constant bitrate.
     */
    private void restartEncoder(int kbps, boolean addMic, boolean steady) {
        LiveUploader up = uploader;
        var ffmpeg = FfmpegSupport.get();
        LiveFrameGrabber grab = grabber;
        Path d = dir;
        LiveEncoder old = encoder;
        LiveAudioPump snd = audio;
        Claim c = claim;
        if (up == null || ffmpeg == null || grab == null || d == null || old == null || c == null) return;
        Minecraft mc = Minecraft.getInstance();
        int gen = generation;
        int from = old.videoKbps();
        int fps = LiveFeedClientConfig.captureFps();
        boolean save = old.saveBandwidth();
        LiveEncoder.Cadence cadence = cadenceOf(c);
        switching = true;
        encoder = null;
        audio = null;
        up.hold();
        double base = tsOffsetSeconds;
        CompletableFuture.supplyAsync(() -> {
            if (snd != null) snd.close();
            old.close();
            LivePlaylist.dropEndlist(d.resolve(LivePlaylist.FILE_NAME));
            up.release();
            return base + old.secondsWritten();
        }, STARTER).whenCompleteAsync((offset, err) -> {
            if (gen != generation || state != State.STREAMING) return;
            if (err != null) {
                restartFailed(err);
                return;
            }
            // The same track layout as before the switch, so the mic carries on where it was (or gains one).
            LiveAudioPump pump = snd != null && soundAllowedByMods(false) ? LiveAudioPump.open(true, addMic || snd.withMic()) : null;
            int port = pump == null ? 0 : pump.port();
            boolean micTrack = pump != null && pump.withMic();
            if (!micTrack) LiveMic.endStream();
            boolean micAdded = addMic && micTrack;
            CompletableFuture.supplyAsync(() -> spawnEncoder(ffmpeg, grab, d, fps, kbps, cadence, port, micTrack, save, steady,
                    new LiveEncoder.Resume(offset)), STARTER)
                .whenCompleteAsync((enc, err2) -> adoptSwitched(gen, enc, err2, pump, offset, from, fps, micAdded), mc);
        }, mc);
    }

    /**
     * Render thread: the encoder a switch spawned is up (or failed). {@code micAdded}: it writes a mic
     * track this stream did not have; only now, with the track really in the segments, does the
     * heartbeat tell the relay ({@link LiveMic#joinMidStream}).
     */
    private void adoptSwitched(int gen, @Nullable LiveEncoder enc, @Nullable Throwable err, @Nullable LiveAudioPump pump,
                               double offset, int fromKbps, int fps, boolean micAdded) {
        if (gen != generation || state != State.STREAMING) {
            if (enc != null) closeEncoderAsync(enc);
            if (pump != null) pump.close();
            return;
        }
        if (err != null || enc == null) {
            if (pump != null) pump.close();
            restartFailed(err);
            return;
        }
        tsOffsetSeconds = offset;
        encoder = enc;
        audio = pump;
        if (pump != null) pump.start(enc::framesWritten, fps);
        if (micAdded) {
            LiveMic.joinMidStream();
            if (governor != null) governor.setAudioKbps(LiveEncoder.audioKbps(true));
        }
        if (health != null) health.restart();
        switching = false;
        if (enc.videoKbps() < fromKbps && !toldLowered) {
            toldLowered = true;
            say(Component.translatable("chat.dungeontrain.live.quality_lowered").withStyle(ChatFormatting.GRAY));
        }
    }

    private void restartFailed(@Nullable Throwable err) {
        LOGGER.error("[DungeonTrain] live encoder could not restart at a new bitrate", err);
        switching = false;
        stop(Component.translatable("chat.dungeontrain.live.encoder_died").withStyle(ChatFormatting.RED), LiveStreamEndedToast.Reason.FAILED);
        tellServerEnded(LiveStreamEndedPacket.Reason.FAILED);
    }

    /** Stream over: remember the upload speed it measured, so the next one starts at a bitrate it carries. */
    private void learnUploadSpeed() {
        LiveUploadHealth h = health;
        health = null;
        governor = null;
        routeTrial = null;
        switching = false;
        if (h == null || !LiveFeedClientConfig.adaptiveQuality()) return;
        int measured = h.sustainedKbps();
        if (measured <= 0) return;
        int before = LiveFeedClientConfig.learnedUploadKbps();
        int learned = before > 0 ? (before + measured) / 2 : measured;
        LiveFeedClientConfig.setLearnedUploadKbps(learned);
        LOGGER.info("[DungeonTrain] live quality: this stream's upload measured {} kbit/s; remembered {} kbit/s", measured, learned);
    }

    /** How often a stream with sound re-checks the loaded mods against the approved list. */
    private static final int MOD_RECHECK_TICKS = 200;

    /**
     * Stream sound only goes out while every loaded mod is approved: an unapproved one could play
     * whatever it likes through the sound engine. {@code tell} says so in chat when it is not.
     */
    private static boolean soundAllowedByMods(boolean tell) {
        List<String> loaded = ModList.get().getMods().stream().map(IModInfo::getModId).toList();
        List<String> unapproved = StreamSoundPolicy.unapproved(loaded, ApprovedModList::isApproved);
        if (unapproved.isEmpty()) return true;
        if (tell) {
            LOGGER.warn("[DungeonTrain] stream sound off: unapproved mods loaded {}", unapproved);
            say(Component.translatable("chat.dungeontrain.live.sound_off_unapproved").withStyle(ChatFormatting.GRAY));
        }
        return false;
    }

    private void cutOff(String by) {
        if (state != State.STREAMING) return;
        LiveLifeEvents.taken(by, !postMortem.active());
        if (postMortem.active()) {
            // A viewer took the dead streamer's stream over: the server already let go of this one.
            LOGGER.info("[DungeonTrain] live: post-mortem stream taken over by {}", by);
            stop(null, false, ASYNC, LiveStreamEndedToast.Reason.REPLACED);
            return;
        }
        // Silent here: the server turns the Live Eye into a TV on CUT_OFF, and its line names who took it.
        stop(null, false, ASYNC, LiveStreamEndedToast.Reason.REPLACED);
        tellServerEnded(LiveStreamEndedPacket.Reason.CUT_OFF, by);
    }

    /** The server owns the camcorder on our head; it needs to know when the stream ended without its say-so. */
    private static void tellServerEnded(LiveStreamEndedPacket.Reason reason) {
        tellServerEnded(reason, "");
    }

    /** {@code by}: who took the channel, when the relay cut this stream off for somebody. */
    private static void tellServerEnded(LiveStreamEndedPacket.Reason reason, String by) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) PacketDistributor.sendToServer(new LiveStreamEndedPacket(reason, by));
    }

    /** Clean stop: flush the ENDLIST playlist, tell the relay, say why. */
    public void stop(@Nullable Component why) {
        stop(why, null);
    }

    private void stop(@Nullable Component why, @Nullable LiveStreamEndedToast.Reason ended) {
        stop(why, true, ASYNC, ended);
    }

    /**
     * {@code ended} raises the top-right "Livestream ended" pop-up, but only for a stream that had
     * gone live: a start that never reached STREAMING says why in chat instead. Raised after the
     * state is IDLE, so the broadcast never captures it. {@code deadlineMs} other than {@link #ASYNC}
     * tears down on this thread and is done by then (game shutdown).
     */
    private void stop(@Nullable Component why, boolean clean, long deadlineMs, @Nullable LiveStreamEndedToast.Reason ended) {
        if (state == State.IDLE) return;
        boolean wasLive = state == State.STREAMING;
        // The life this stint belongs to, pinned before the stint closes: the relay's stop reply
        // (with the life's longest watchers) lands later, possibly after the respawn's new life id.
        String life = LiveLifeEvents.lifeForScreen();
        if (wasLive) LiveLifeEvents.stintEnded(ended == null ? null : ended.relayReason);
        if (watchingWithEye()) LiveTakeoverFlow.abandon();
        postMortem.clear();
        deathMark.flush();
        // A pending offer goes with the stream: the relay stop (reason "died", or "removed" when the Live Eye
        // came off) opens it after the final upload.
        handover = null;
        generation++;
        LOGGER.info("[DungeonTrain] live stream stopping ({}; {} segment(s) uploaded)", clean ? "clean" : "cut off",
            uploader == null ? 0 : uploader.segmentsUploaded());
        state = State.STOPPING;
        learnUploadSpeed();
        teardown(clean, deadlineMs, ended, life);
        state = State.IDLE;
        if (why != null) say(why);
        if (!wasLive || ended == null) return;
        if (ended == LiveStreamEndedToast.Reason.LEFT || leaving) {
            endedAfterLeave = ended;
        } else {
            Minecraft.getInstance().getToasts().addToast(new LiveStreamEndedToast(ended));
        }
    }

    /**
     * Hands this stream's encoder, uploader, relay claim and directory to {@link LiveTeardown} and
     * clears them, so the controller is IDLE at once. The steps block for seconds — ffmpeg's last
     * segment, the final upload pass, the relay stop — and on the render thread that froze the game
     * every time the Live Eye came off, so they run on their own thread. A {@code deadlineMs} runs them
     * here instead, every wait cut to fit before it: game shutdown only, where a daemon thread would
     * die before the ENDLIST went out and a bad link must not hang the quit.
     */
    private void teardown(boolean clean, long deadlineMs, @Nullable LiveStreamEndedToast.Reason ended, String life) {
        boolean wait = deadlineMs != ASYNC;
        TwitchHandleCapture.close();
        LiveMic.endStream();
        LiveEncoder enc = encoder;
        LiveAudioPump snd = audio;
        LiveUploader up = uploader;
        LiveFrameGrabber grab = grabber;
        Claim c = claim;
        Path d = dir;
        encoder = null;
        audio = null;
        uploader = null;
        grabber = null;
        claim = null;
        dir = null;
        // An outside shot ends with the stream; its corner picture's texture goes back now.
        CinematicStreamPass.disarm();
        CinematicPovInset.close();

        List<LiveTeardown.Step> steps = new ArrayList<>();
        // Sound first: ffmpeg finishes only once every input has ended.
        if (snd != null) steps.add(new LiveTeardown.Step("audio", snd::close));
        if (enc != null) steps.add(new LiveTeardown.Step("encoder", () -> enc.close(wait
            ? Math.min(LiveEncoder.SHUTDOWN_GRACE_MS, left(deadlineMs)) : LiveEncoder.ASYNC_GRACE_MS)));
        if (up != null) steps.add(new LiveTeardown.Step("final upload", () -> up.close(clean, wait
            ? Math.max(0, left(deadlineMs) - RELAY_STOP_RESERVE_MS) : LiveUploader.CLOSE_BUDGET_MS)));
        String reason = ended == null ? null : ended.relayReason;
        if (clean && c != null) steps.add(new LiveTeardown.Step("relay stop", () -> relayStop(c.token(), reason, life, wait
            ? Math.max(RELAY_STOP_MIN_MS, left(deadlineMs)) : RELAY_STOP_TIMEOUT_MS)));
        if (d != null) steps.add(new LiveTeardown.Step("delete session dir", () -> deleteTree(d)));
        // GL buffers belong to the render thread; freed only once the encoder has stopped reading them.
        if (grab != null) steps.add(new LiveTeardown.Step("frame grabber",
            () -> { if (wait) grab.close(); else Minecraft.getInstance().execute(grab::close); }));
        if (steps.isEmpty()) return;

        if (d != null) TEARING_DOWN.add(d);
        Runnable done = () -> { if (d != null) TEARING_DOWN.remove(d); };
        if (wait) {
            LiveTeardown.runAll(steps);
            done.run();
        } else {
            LiveTeardown.runAsync(steps, done);
        }
    }

    private static long left(long deadlineMs) {
        return Math.max(0, deadlineMs - System.currentTimeMillis());
    }

    /** Tells the relay the stream is over and waits up to {@code timeoutMs} for it to hear. */
    private static void relayStop(String token, @Nullable String reason, String life, long timeoutMs) {
        try {
            LiveFeedClient.Result r = LiveFeedClient.stop(token, reason).orTimeout(timeoutMs, TimeUnit.MILLISECONDS).join();
            if (r != null) LiveLifeEvents.crowdFor(life, LiveFeedClient.parseCrowd(r));
        } catch (CompletionException e) {
            LOGGER.warn("[DungeonTrain] live stop: relay did not answer within {} ms", timeoutMs);
        }
    }

    // ---- capture ------------------------------------------------------------------------------

    /**
     * NORMAL priority on purpose: the frame is grabbed here, so whatever draws on
     * {@link RenderFrameEvent.Post} at LOW/LOWEST ({@link LiveRecOverlay}, {@link LiveHeadViewer})
     * is on the streamer's screen only and never in the broadcast. Pinned by {@code LiveFrameOrderTest}.
     */
    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onRenderFrameEnd(RenderFrameEvent.Post event) {
        boolean handled = INSTANCE.grabbedThisFrame;
        INSTANCE.grabbedThisFrame = false;
        if (handled) return;
        // An earlier point that never fired (no GUI pass this frame, or another mod removed the chat
        // layer) drops the frame: reading the finished frame instead could send what was kept back.
        StreamCapture.Point point = INSTANCE.capturePoint();
        if (point == StreamCapture.Point.FRAME_END || point == StreamCapture.Point.FRAME_END_HIDE_CHAT) {
            INSTANCE.grabFrame();
        }
    }

    /**
     * Stream GUI off: read the frame before any GUI layer draws (see {@link StreamCapture}). Receives
     * cancelled events, so a mod cancelling the GUI pass cannot push the read to the finished frame.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onGuiStart(RenderGuiEvent.Pre event) {
        if (INSTANCE.capturePoint() == StreamCapture.Point.BEFORE_GUI) INSTANCE.grabNow(event.getGuiGraphics());
    }

    /**
     * Stream chat off (always, in Kid mode): read just before chat draws, or skip the chat layer
     * while a listed menu is open. Receives cancelled events for the same reason as {@link #onGuiStart}.
     * Before chat, the popups are drawn once for the read — they would otherwise only draw at the end
     * of the frame, after it. They draw again there as usual, so the streamer's screen is unchanged.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!VanillaGuiLayers.CHAT.equals(event.getName())) return;
        switch (INSTANCE.capturePoint()) {
            case BEFORE_CHAT -> {
                if (!INSTANCE.grabbedThisFrame) Minecraft.getInstance().getToasts().render(event.getGuiGraphics());
                INSTANCE.grabNow(event.getGuiGraphics());
            }
            case FRAME_END_HIDE_CHAT -> event.setCanceled(true);
            default -> { }
        }
    }

    /**
     * An unlisted screen open with chat on: read once the HUD is drawn and before the screen is, so
     * the chat box, a sign or book being written, or any other menu never reaches viewers.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onGuiEnd(RenderGuiEvent.Post event) {
        if (INSTANCE.capturePoint() == StreamCapture.Point.AFTER_GUI) INSTANCE.grabNow(event.getGuiGraphics());
    }

    private void grabNow(GuiGraphics graphics) {
        if (grabbedThisFrame) return;
        graphics.flush(); // the HUD drawn so far is still batched; put it in the framebuffer first
        grabFrame();
        grabbedThisFrame = true;
    }

    private StreamCapture.Point capturePoint() {
        // Not worn → nothing goes out, from the first frame; the guard's grace only delays ending.
        // Post mortem the Live Eye has burned: the death screens are what goes out.
        if (state != State.STREAMING) return StreamCapture.Point.SKIP;
        boolean afterDeath = postMortem.active();
        if (!afterDeath && !headpieceWorn()) return StreamCapture.Point.SKIP;
        Minecraft mc = Minecraft.getInstance();
        Screen screen = mc.screen;
        // The death screens are the show: they go out even with Show GUI to viewers off.
        boolean deathScreen = afterDeath && screen != null && LivePostMortem.alwaysShown(screen.getClass().getName());
        return StreamCapture.point(LiveFeedClientConfig.streamGui() || deathScreen, streamChatShown(),
            screen != null, StreamableScreens.shown(screen), mc.options.hideGui);
    }

    /**
     * The Stream chat switch as it applies to this player — always off in Kid mode or with Live chat off,
     * and off while a Discord/Twitch link code may be on the HUD ({@link LinkCodeGuard}).
     */
    public static boolean streamChatShown() {
        return StreamCapture.chatShown(LiveFeedClientConfig.streamChat(), LiveFeedClientConfig.liveChat(),
                ClientDisplayConfig.getContentMode().isKid())
            && !LinkCodeGuard.onHud();
    }

    /**
     * The picture is going out and is the player's to frame: streaming, the Live Eye on their head,
     * and not the death screens. Outside shots ({@code cinematic.CinematicShotDirector}) run only then.
     */
    public boolean broadcastingLive() {
        return state == State.STREAMING && grabber != null && !postMortem.active() && headpieceWorn();
    }

    /** Stream width over height, for framing an outside shot; 0 when not streaming. */
    public float streamAspect() {
        return grabber == null ? 0f : (float) grabber.width() / grabber.height();
    }

    /** An outside shot's frames go out through the stream's own grabber, on the stream's own clock. */
    private final CinematicStreamPass.Sink outsideSink = new CinematicStreamPass.Sink() {
        @Override
        public boolean due() {
            if (!broadcastingLive()) return false;
            long period = 1_000_000_000L / Math.max(1, LiveFeedClientConfig.captureFps());
            return System.nanoTime() - lastGrabNs >= period * 9 / 10;
        }

        @Override
        public void grab(com.mojang.blaze3d.pipeline.RenderTarget main) {
            if (grabber == null) return;
            lastGrabNs = System.nanoTime();
            grabber.grabOutside(main);
        }
    };

    public CinematicStreamPass.Sink outsideSink() {
        return outsideSink;
    }

    private void grabFrame() {
        if (state != State.STREAMING || grabber == null) return;
        // An outside shot owns the picture: its frames are read in CinematicStreamPass, and the
        // player's own view must not slip in between them.
        if (CinematicStreamPass.armed() && broadcastingLive()) {
            // High: this is the point the stream would have read the player's view, so it is the
            // picture viewers may see of it. Kept small for the corner of the next outside frame.
            CinematicPovInset.capture(Minecraft.getInstance().getMainRenderTarget(), grabber.width(), grabber.height());
            return;
        }
        long now = System.nanoTime();
        long period = 1_000_000_000L / Math.max(1, LiveFeedClientConfig.captureFps());
        if (now - lastGrabNs < period * 9 / 10) return;
        lastGrabNs = now;
        Minecraft mc = Minecraft.getInstance();
        grabber.grab(mc.getMainRenderTarget());
    }

    // ---- stop triggers ------------------------------------------------------------------------

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        // Save & quit, disconnect or kick: the pop-up carries over to the title screen. Leaving the
        // death screens (Start again) ends a post-mortem stream: it ended because they died.
        INSTANCE.leaving = true;
        try {
            INSTANCE.stop(null, INSTANCE.postMortem() ? LiveStreamEndedToast.Reason.DIED : LiveStreamEndedToast.Reason.LEFT);
        } finally {
            INSTANCE.leaving = false;
        }
    }

    @SubscribeEvent
    public static void onGameShuttingDown(GameShuttingDownEvent event) {
        long start = System.currentTimeMillis();
        long deadline = start + SHUTDOWN_BUDGET_MS;
        boolean live = INSTANCE.state != State.IDLE;
        INSTANCE.stop(null, true, deadline, null);
        // A stream that ended just before (quit right after leaving the world) may still be uploading.
        boolean earlierDone = LiveTeardown.awaitLast(left(deadline));
        if (live || !earlierDone) {
            LOGGER.info("[DungeonTrain] live stop on shutdown took {} ms", System.currentTimeMillis() - start);
        }
    }

    // ---- helpers ------------------------------------------------------------------------------

    private static void say(Component line) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(line, false);
    }

    static Path liveRoot() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("dungeontrain").resolve("live");
    }

    private static void sweepStaleDirs() {
        Path root = liveRoot();
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> kids = Files.list(root)) {
            kids.filter(kid -> !TEARING_DOWN.contains(kid)).forEach(LiveStreamController::deleteTree);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void deleteTree(Path p) {
        if (p == null || !Files.exists(p)) return;
        try (Stream<Path> walk = Files.walk(p)) {
            walk.sorted(Comparator.reverseOrder()).forEach(q -> {
                try { Files.deleteIfExists(q); } catch (IOException ignored) { /* best effort */ }
            });
        } catch (IOException ignored) {
            // best effort
        }
    }
}
