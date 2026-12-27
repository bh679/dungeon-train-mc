package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Status;
import net.mehvahdjukaar.moonlight.api.util.math.Vec2i;
import net.mehvahdjukaar.vista.client.CrtOverlay;
import net.mehvahdjukaar.vista.client.textures.TvScreenVertexConsumers;
import net.mehvahdjukaar.vista.client.video_source.IVideoSource;
import net.mehvahdjukaar.vista.client.web.MediaStatus;
import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;
import net.mehvahdjukaar.vista.common.tv.IntAnimationState;
import net.mehvahdjukaar.vista.common.tv.TVBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Vista {@link IVideoSource} that is the Live Feed: the picture every TV holding a Live Feed Cassette
 * ({@code compat/vista/LiveBroadcastLocation} → {@code LiveBroadcastSource}) shows.
 *
 * <p>Two of them: {@link #MAIN} is the first stream (what every TV showed before the Two Streams
 * reward), {@link #SECOND} the second stream a TV holding the second cassette shows. Each keeps its
 * own decode and texture, so a world with both kinds of TV in view runs two decoders; {@link #SECOND}
 * falls back to the first stream while there is no second, so no TV goes dark over which cassette it
 * holds.</p>
 *
 * <p>Static when nobody is live (or the viewer cap is full), the "needs FFmpeg" card when there is a
 * broadcast but this client has no ffmpeg, Vista's "downloading" bars while its ffmpeg is fetched, the waiting pattern while the first frames decode, then the stream. One
 * {@link LiveHlsSession} per playlist URL is shared by every TV of a source; a new session id in the
 * relay's status (a takeover) swaps to a fresh session, which is how viewers follow the new streamer.</p>
 */
public final class LiveFeedSource implements IVideoSource {

    public static final LiveFeedSource MAIN = new LiveFeedSource("live/main", false);
    public static final LiveFeedSource SECOND = new LiveFeedSource("live/second", true);

    /** How long after a TV asked this source for a frame it still counts as shown ({@link #interested}). */
    private static final long INTEREST_MS = 15_000;
    /** The card a TV shows when there is something to play but no ffmpeg ({@link Kind#NO_FFMPEG}). */
    public static final ResourceLocation NO_FFMPEG_SCREEN =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "no_ffmpeg");
    /** The same card as a plain texture, for GUI blits ({@code LiveHeadViewer}). */
    public static final ResourceLocation NO_FFMPEG_TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/cassette_tape/no_ffmpeg.png");

    private final ResourceLocation texture;
    private final ResourceLocation pendingTextureId;
    /** The whole picture at its real shape, for the pinned box ({@link #fullPicture}). */
    private final ResourceLocation fullTextureId;
    /** This source shows the second stream (falling back to the first). */
    private final boolean second;
    private volatile long lastInterestMs;

    @Nullable private LiveHlsSession session;
    @Nullable private LiveFeedTexture view;
    /** {@link #session}'s whole frame at its real size; made on first ask, again when the shape changes. */
    @Nullable private LiveFeedTexture fullView;
    /** The next session, decoding in the background; it replaces {@link #session} at its first frame. */
    @Nullable private LiveHlsSession pending;
    @Nullable private LiveFeedTexture pendingTexture;
    /** The stopped stream's playlist this viewer already played to its ENDLIST; never rejoined. */
    @Nullable private String finishedUrl;
    /** The status the newest {@link #frame} showed, for {@link #hearing} (who the stream is by). */
    @Nullable private volatile Status lastStatus;

    private LiveFeedSource(String textureName, boolean second) {
        this.texture = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, textureName);
        this.pendingTextureId = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, textureName + "_next");
        this.fullTextureId = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, textureName + "_full");
        this.second = second;
    }

    /** Whether this source is the second stream's. */
    public boolean isSecond() {
        return second;
    }

    /** True while a TV asked this source for a frame within the last 15 s (the poll's {@code slot=second} flag). */
    public boolean interested() {
        return System.currentTimeMillis() - lastInterestMs < INTEREST_MS;
    }

    /**
     * The status this source shows for a poll: the second stream for {@link #SECOND} while there is
     * one, else the first (the poll's own body). Pure, for the tests.
     */
    static Status statusFor(Status polled, boolean second) {
        return statusFor(polled, second, null, null);
    }

    /**
     * {@link #statusFor(Status, boolean)}, knowing this client streams on the relay's second channel at
     * {@code ownSecondUrl} (null when it does not): until a poll names the second stream, {@link #SECOND}
     * shows our own playlist rather than falling back to the first stream, so a streamer just handed the
     * second channel sees their own picture in the pinned box, not someone else's. Pure, for the tests.
     */
    static Status statusFor(Status polled, boolean second, @Nullable String ownSecondUrl, @Nullable String ownName) {
        if (!second) return polled;
        if (ownSecondUrl != null && !hasLiveSecond(polled)) {
            return new Status(true, null, ownSecondUrl, ownName, 0, 0, true, null, false, java.util.List.of());
        }
        return polled.secondOrThis();
    }

    private static boolean hasLiveSecond(Status polled) {
        return polled.second() != null && polled.second().live();
    }

    /** Our own broadcast's playlist while it went out on the relay's second channel, else null. */
    @Nullable
    private static String ownSecondUrl() {
        LiveStreamController c = LiveStreamController.get();
        return c.onSecondChannel() ? c.playlistUrl() : null;
    }

    @Nullable
    private static String ownName() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getUser() != null ? mc.getUser().getName() : null;
    }

    /** What the feed has to show this frame, for a TV screen or the pinned head viewer. */
    public enum Kind { STATIC, NO_FFMPEG, DOWNLOADING, WAITING, PICTURE }

    /**
     * What a feed with something to play shows before decoding, by ffmpeg state: the "needs FFmpeg"
     * card when it is off or failed (never snow, which reads as "nobody is live"), the download bars
     * while it is fetched, null once it is ready. Pure, for the tests.
     */
    @Nullable
    static Kind kindBeforeDecode(FfmpegSupport.State ffmpeg) {
        return switch (ffmpeg) {
            case OFF, FAILED -> Kind.NO_FFMPEG;
            case DOWNLOADING -> Kind.DOWNLOADING;
            case READY -> null;
        };
    }

    /**
     * One frame's answer. {@code url} is the playlist being shown (null for static); {@code progress}
     * is the ffmpeg download percentage while {@link Kind#DOWNLOADING} (or -1 when unknown);
     * {@code buffering} is true while a picture is stalled on the next segment.
     */
    public record Frame(Kind kind, @Nullable String url, boolean replay, int progress, boolean buffering) {
        static final Frame STATIC = new Frame(Kind.STATIC, null, false, -1, false);
    }

    /**
     * The source that actually decodes for this one: {@link #MAIN} while {@link #SECOND} has no second
     * stream to show, so a TV left on the second cassette shares the first stream's decoder and texture
     * instead of running a second one of the same stream (and never asks the relay for the second slot).
     * While this client holds the second channel it keeps its own: there is a second stream, ours.
     */
    private LiveFeedSource delegate() {
        if (!second || LiveStatusPoller.current().second() != null || ownSecondUrl() != null) return this;
        // Borrowing the first stream: let go of our own decoder and texture, so nothing idles behind the picture.
        if (session != null || pending != null) dropAll();
        return MAIN;
    }

    /**
     * Vista's client tick for a TV showing this feed ({@code playing}: switched on, not paused): its
     * speaker ({@link LiveTvSpeakers}) plays the stream's sound.
     */
    @Override
    public void updateAudio(TVBlockEntity tv, boolean playing) {
        LiveTvSpeakers.tv(this, tv, playing);
    }

    /**
     * What a speaker of this feed would play now: the session on screen and who it is by. {@code
     * streamKey} is the stream's playlist (what "mute this stream" keys on); {@code streamer} is null
     * for the replay loop, whose broadcaster the status no longer names. {@code second}: the second
     * stream (false while borrowing the first).
     */
    public record Hearing(LiveHlsSession session, String streamKey, boolean replay, @Nullable String streamer, boolean second) {}

    /** Client thread: {@link Hearing} for this feed, or null while it has no sound to play. */
    @Nullable
    public Hearing hearing() {
        if (!LiveFeedClientConfig.viewingEnabled()) return null;
        LiveFeedSource d = delegate();
        LiveHlsSession s = d.session;
        if (s == null || s.frameSequence() == 0 || !s.hasSound()) return null;
        return new Hearing(s, s.playlistUrl(), s.isReplay(), streamerOf(s.playlistUrl(), s.isReplay(), d.lastStatus), d.second);
    }

    /** Who the stream at {@code url} is by, from the status shown with it: null for a replay or another stream. Pure. */
    @Nullable
    static String streamerOf(String url, boolean replay, @Nullable Status status) {
        if (replay || status == null || status.playlistUrl() == null) return null;
        return status.playlistUrl().equals(url) ? status.streamer() : null;
    }

    @Override
    public @NotNull VertexConsumer getVideoFrameBuilder(TVBlockEntity tv, float partialTick, MultiBufferSource buffer,
                                                        boolean shouldUpdate, Vec2i screenSize, Vec2i pixelEffectRes,
                                                        int videoAnimationTick, boolean paused,
                                                        IntAnimationState switchAnim, IntAnimationState staticAnim,
                                                        boolean showsTime) {
        LiveFeedSource d = delegate();
        Frame f = d.frame(videoAnimationTick, partialTick, paused, true);
        if (f.kind() == Kind.NO_FFMPEG) FfmpegHint.shown(tv.getBlockPos());
        // Only over a screen that is fully on: the picture itself is still a growing dot until then.
        OfflinePrompt.note(OfflinePrompt.showsOver(f) && switchAnim.getValue(partialTick) >= 1f);
        return d.screenConsumer(f, buffer, pixelEffectRes, videoAnimationTick, switchAnim, staticAnim);
    }

    /**
     * What to draw a screen with this frame — a TV block's or a hand-held TV's
     * ({@code HeldTvScreen}): Vista's snow, download bars, waiting pattern or the picture itself.
     */
    public VertexConsumer screenConsumer(MultiBufferSource buffer, Vec2i pixelEffectRes, int videoAnimationTick,
                                         float partialTick, boolean paused,
                                         IntAnimationState switchAnim, IntAnimationState staticAnim) {
        LiveFeedSource d = delegate();
        Frame f = d.frame(videoAnimationTick, partialTick, paused);
        if (f.kind() == Kind.NO_FFMPEG) FfmpegHint.shown(null);
        OfflinePrompt.note(OfflinePrompt.showsOver(f));
        return d.screenConsumer(f, buffer, pixelEffectRes, videoAnimationTick, switchAnim, staticAnim);
    }

    private VertexConsumer screenConsumer(Frame f, MultiBufferSource buffer, Vec2i pixelEffectRes,
                                          int videoAnimationTick,
                                          IntAnimationState switchAnim, IntAnimationState staticAnim) {
        return switch (f.kind()) {
            case STATIC -> TvScreenVertexConsumers.getNoiseVC(buffer, pixelEffectRes, switchAnim);
            case NO_FFMPEG -> TvScreenVertexConsumers.getErrorVc(buffer, pixelEffectRes, NO_FFMPEG_SCREEN, switchAnim);
            case DOWNLOADING -> f.progress() >= 0
                ? TvScreenVertexConsumers.getDownloadingVc(buffer, pixelEffectRes, f.progress(), switchAnim)
                : TvScreenVertexConsumers.getWaitingVc(buffer, pixelEffectRes, videoAnimationTick, switchAnim);
            case WAITING -> TvScreenVertexConsumers.getWaitingVc(buffer, pixelEffectRes, videoAnimationTick, switchAnim);
            case PICTURE -> TvScreenVertexConsumers.getSingleTextureVC(buffer, texture,
                f.buffering() ? CrtOverlay.LOADING : CrtOverlay.NONE, pixelEffectRes, switchAnim, staticAnim);
        };
    }

    /** The texture a {@link Kind#PICTURE} frame is in — the same one every TV of this source draws. */
    public ResourceLocation texture() {
        return texture;
    }

    /**
     * Render thread: decide what the feed shows now, keeping the shared decode alive and copying in
     * its newest frame. TVs and the head viewer both call this; they share one session.
     */
    public Frame frame(int animationTick, float partialTick, boolean paused) {
        return delegate().frame(animationTick, partialTick, paused, false);
    }

    /** The texture a caller must draw a {@link #frame} of this source with: the first stream's while this one borrows it. */
    public ResourceLocation frameTexture() {
        return delegate().texture;
    }

    /** The whole picture, uncropped: its texture and real size. */
    public record Picture(ResourceLocation texture, LiveFrameShape.Size size) {}

    /**
     * Render thread, after {@link #frame}: the picture on screen whole, at the stream's own shape, for a
     * view that resizes to fit it (the pinned box) rather than cropping like a TV. Null until a frame is in.
     */
    @Nullable
    public Picture fullPicture(int animationTick, float partialTick) {
        return delegate().ownFullPicture(animationTick, partialTick);
    }

    @Nullable
    private Picture ownFullPicture(int animationTick, float partialTick) {
        LiveHlsSession s = session;
        if (s == null || s.frameSequence() == 0) return null;
        LiveFrameShape.Size size = s.shape();
        LiveFeedTexture f = fullView;
        if (f == null || f.getSession() != s || f.getPixels() == null
                || f.getPixels().getWidth() != size.width() || f.getPixels().getHeight() != size.height()) {
            dropFullView();
            f = s.createFullView(fullTextureId);
            f.register();
            fullView = f;
        }
        f.uploadFrameAtTime(animationTick, partialTick, false);
        return f.hasPicture() ? new Picture(fullTextureId, size) : null;
    }

    /** Width over height of the picture on screen, kept within what a stream may be ({@link LiveAspect}); 16:9 until known. */
    public float ratio() {
        LiveHlsSession s = delegate().session;
        float r = s == null || s.frameSequence() == 0 ? 16f / 9f : s.shape().ratio();
        return LiveAspect.clampRatio(r);
    }

    private void dropFullView() {
        LiveFeedTexture f = fullView;
        if (f != null) { f.unregister(); f.close(); fullView = null; }
    }

    /** {@code tvBlock}: a TV block is asking, which keeps the decode at full width for a streamer too. */
    private Frame frame(int animationTick, float partialTick, boolean paused, boolean tvBlock) {
        if (!LiveFeedClientConfig.viewingEnabled()) return Frame.STATIC;
        lastInterestMs = System.currentTimeMillis();
        Status polled = tvBlock ? LiveStatusPoller.tvWanted() : LiveStatusPoller.wanted();
        String own = second ? ownSecondUrl() : null;
        Status status = statusFor(polled, second, own, own != null ? ownName() : null);
        lastStatus = status;
        boolean replay = false;
        String url;
        if (status.live() && status.slot() && status.playlistUrl() != null && !playedToEnd(status.playlistUrl())) {
            url = status.playlistUrl();
        } else if (status.ended() && playedToEnd(status.playlistUrl())) {
            // The streamer stopped and this viewer has seen everything they recorded: the dark channel.
            if (status.replayUrl() == null) return Frame.STATIC;
            url = status.replayUrl();
            replay = true;
        } else if (!status.live() && status.replayUrl() != null) {
            // Nobody is on: the last ten seconds of the previous broadcast, looped, in black and white.
            url = status.replayUrl();
            replay = true;
        } else {
            return Frame.STATIC;
        }
        Kind early = kindBeforeDecode(FfmpegSupport.state());
        if (early == Kind.DOWNLOADING) {
            FfmpegSupport.watch();
            return new Frame(Kind.DOWNLOADING, url, replay, FfmpegSupport.downloadProgress(), false);
        }
        if (early == Kind.NO_FFMPEG) return new Frame(Kind.NO_FFMPEG, url, replay, -1, false);
        FFmpeg ffmpeg = FfmpegSupport.get();
        if (ffmpeg == null) return Frame.STATIC;
        LiveHlsSession s = sessionFor(url, replay, status, ffmpeg);
        s.touch(ffmpeg);
        LiveHlsSession next = pending;
        // A playlist listing anything but its own segments is never shown (LiveHlsSession#safePlaylist).
        if (s.refused() || (next != null && next.refused())) return Frame.STATIC;
        LiveFeedTexture tex = view;
        if (tex == null) return new Frame(Kind.WAITING, url, replay, -1, false);
        MediaStatus st = tex.uploadFrameAtTime(animationTick, partialTick, paused);
        if (!tex.hasPicture()) return new Frame(Kind.WAITING, url, replay, -1, false);
        // The texture may still hold the previous source while the new one decodes behind it.
        LiveHlsSession shown = session;
        String shownUrl = shown != null ? shown.playlistUrl() : url;
        boolean shownReplay = shown != null ? shown.isReplay() : replay;
        return new Frame(Kind.PICTURE, shownUrl, shownReplay, -1, st == MediaStatus.BUFFERING);
    }

    /** This viewer played {@code url} to its ENDLIST (the stopped stream's tail is done). */
    private boolean playedToEnd(@Nullable String url) {
        LiveHlsSession s = session;
        if (s != null && !s.isReplay() && s.finished()) finishedUrl = s.playlistUrl();
        return url != null && url.equals(finishedUrl);
    }

    /**
     * Render thread. A source change (takeover, replay ↔ live) does not cut straight over: the new
     * session decodes alongside the old one and takes the screen at its first frame, so a viewer
     * never sees "waiting" between two pictures. With no picture yet, the switch is immediate.
     * A change of decode width ({@link #decodeWidth()}) is a source change too, and so is the relay
     * starting or stopping to offer a rendition that fits it ({@link #mediaUrlFor}).
     */
    private LiveHlsSession sessionFor(String url, boolean replay, Status status, FFmpeg ffmpeg) {
        int width = decodeWidth();
        // On the viewer's route (LiveRoutePicker): a change of route is a change of media, so the new route's
        // session decodes alongside and takes over at its first frame. The url stays the stream's identity.
        String media = LiveRoutePicker.read(mediaUrlFor(url, replay, status, width));
        int soundTrack = replay ? LiveSoundTrack.MIX : LiveSoundTrack.forViewer(status.mic());
        LiveHlsSession s = session;
        if (s != null && matches(s, url, media, replay, width, soundTrack)) {
            dropPending();
            return s;
        }
        boolean micTrack = !replay && carriesMicTrack(status);
        if (s == null || view == null || !view.hasPicture()) {
            dropSession();
            session = newSession(url, media, replay, width, micTrack, soundTrack);
            view = (LiveFeedTexture) session.createTextureView(texture);
            view.register();
            return session;
        }
        LiveHlsSession p = pending;
        if (p == null || !matches(p, url, media, replay, width, soundTrack)) {
            dropPending();
            pending = newSession(url, media, replay, width, micTrack, soundTrack);
            pendingTexture = (LiveFeedTexture) pending.createTextureView(pendingTextureId);
            pendingTexture.register();
            p = pending;
        }
        p.touch(ffmpeg);
        if (p.frameSequence() > 0) {
            // The new picture is here: promote it. The texture id the TV draws stays the same.
            dropSession();
            session = p;
            view = (LiveFeedTexture) p.createTextureView(texture);
            view.register();
            LiveFeedTexture pt = pendingTexture;
            if (pt != null) { pt.unregister(); pt.close(); }
            pending = null;
            pendingTexture = null;
            return session;
        }
        return s; // keep showing the old picture meanwhile
    }

    private static boolean matches(LiveHlsSession s, String url, String media, boolean replay, int width, int soundTrack) {
        return s.playlistUrl().equals(url) && s.mediaUrl().equals(media) && s.isReplay() == replay && s.width() == width
            && s.soundTrack() == soundTrack;
    }

    /**
     * What to feed ffmpeg for the stream {@code url} at {@code width}: the smallest rendition the
     * relay has ready that covers it, else the source. The replay clip and anything that is not
     * the status's live playlist (a stopped stream's tail included — the worker plays it out too,
     * but its variants are only listed while the status names that session) stay as they are.
     */
    static String mediaUrlFor(String url, boolean replay, Status status, int width) {
        if (replay || status.variants().isEmpty() || !url.equals(status.playlistUrl())) return url;
        String media = status.mediaUrlFor(width);
        return media != null ? media : url;
    }

    /**
     * The width to decode at now: the viewer width, except for a streamer whose own pinned box is
     * the only thing showing the feed — then the box's real pixel size ({@link LiveDecodeWidth}).
     */
    private static int decodeWidth() {
        return LiveDecodeWidth.forConsumer(LiveStreamController.get().streaming(),
            LiveStatusPoller.tvInterested(), LiveFeedClientConfig.headViewerWidth(true),
            Minecraft.getInstance().getWindow().getGuiScale(), LiveFeedClientConfig.viewerWidth());
    }

    private static LiveHlsSession newSession(String url, String media, boolean replay, int width, boolean micTrack,
                                             int soundTrack) {
        return new LiveHlsSession(url, media, width, LiveFeedClientConfig.heightFor(width), replay, micTrack, soundTrack);
    }

    /** Whether the stream {@code status} describes carries a mic track (its second audio track). Pure. */
    static boolean carriesMicTrack(@Nullable Status status) {
        return status != null && status.mic() != null && status.mic().enabled();
    }

    /**
     * Render thread: the session on screen for this source now (the first stream's while this one
     * borrows it), or null before any. What the pinned box's mic bar reads ({@code HeadViewerMicBar}).
     */
    @Nullable
    public LiveHlsSession shownSession() {
        return delegate().session;
    }

    private void dropPending() {
        LiveFeedTexture pt = pendingTexture;
        if (pt != null) { pt.unregister(); pt.close(); pendingTexture = null; }
        LiveHlsSession p = pending;
        if (p != null) { p.close(); pending = null; }
    }

    /** Render thread: forget the current session and its texture (world unload, takeover). */
    public void dropSession() {
        dropFullView();
        LiveFeedTexture t = view;
        if (t != null) { t.unregister(); t.close(); view = null; }
        LiveHlsSession s = session;
        if (s != null) { s.close(); session = null; }
    }

    /**
     * Client tick: run each decoder's stall and idle watchdog, so a stalled or unwatched ffmpeg is
     * ended even when no TV renders the feed (rendering is what calls {@link LiveHlsSession#touch}).
     */
    public void tick() {
        long now = System.currentTimeMillis();
        LiveHlsSession s = session, p = pending;
        if (s != null) s.watchdog(now);
        if (p != null) p.watchdog(now);
    }

    /** Render thread: the session on screen, or null — for the {@code [live]} perf line. */
    @Nullable
    LiveHlsSession currentSession() {
        return session;
    }

    /** Render thread: how many sessions (shown and pending) have a decoder running. */
    int decodingSessions() {
        LiveHlsSession s = session, p = pending;
        return (s != null && s.decoding() ? 1 : 0) + (p != null && p.decoding() ? 1 : 0);
    }

    /** Render thread: everything, including a pending switch (world unload). */
    public void dropAll() {
        dropPending();
        dropSession();
    }
}
