package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.mehvahdjukaar.vista.client.textures.web.IWebTexture;
import net.mehvahdjukaar.vista.client.web.IMediaSession;
import net.mehvahdjukaar.vista.client.web.MediaError;
import net.mehvahdjukaar.vista.client.web.MediaStatus;
import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;
import games.brennan.dungeontrain.mixin.client.NativeImageAccessor;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Decodes one live playlist with Vista's ffmpeg into a back buffer the {@link LiveFeedTexture}
 * copies from. One session per playlist URL, shared by every TV showing the feed.
 *
 * <p>ffmpeg reads the HLS directly ({@code -live_start_index -1} joins at the newest segment,
 * {@code -readrate 1} plays it at real speed instead of bursting a whole segment, and {@code
 * -readrate_catchup} lets it catch back up after a stall — {@code -re} on an ffmpeg too old for that),
 * scales it to cover the viewer size at the stream's own shape, and pipes RGBA frames as PAM, each
 * naming its real size ({@link LiveFrameShape}). The playlist is streamer-authored: ffmpeg may
 * only speak https (plain http just for a loopback test relay), every read times out, and before each
 * run the reader fetches the playlist itself and refuses one listing anything but our own relative
 * {@code segNNNNN.ts} names ({@link #safePlaylist}) — a refused session shows static for good. When the streamer stops, their last playlist carries ENDLIST:
 * ffmpeg plays the tail out and exits cleanly, and once a fetch of the playlist confirms the ENDLIST
 * (ffmpeg exits cleanly on a vanished one too) the session is {@link #finished()} — never
 * restarted, since rejoining a finished playlist would play it again from its first segment. Any
 * other exit (a 404, a network drop) backs off (2 s → 30 s) before trying again, keeping the last
 * frame on screen meanwhile. A playlist that vanishes without ENDLIST leaves ffmpeg waiting forever
 * instead of exiting, so a live run with no frame for {@link #STALL_MS} is killed into that same
 * backoff by {@link #watchdog}, which a client tick drives whether or not a TV is in view. {@link #release()} after 30 s with no viewer kills
 * the process; the texture survives.</p>
 *
 * <p>Sound: a live or replay run also writes the stream's first audio track ({@code -map 0:a:0}, the
 * game + mic mix when a stream carries two) as 24 kHz mono PCM to a loopback socket this session opens
 * for that run ({@link #audioArgs}), into {@link #audio()} for the TVs' speakers ({@code LiveTvSpeakers}).
 * One process, one input clock: the sound leaves ffmpeg in step with the picture. A stream with no audio
 * track makes ffmpeg refuse the run ("matches no streams"), so the session then decodes picture only
 * ({@code noAudio}) for good. The death clip loops silent. A mic stream ({@code micTrack}: the relay's status
 * says the stream carries one) also writes its second track, the game alone, to a port of its own, which
 * feeds nothing but the mic level meter ({@link #micLevel}); a stream that turns out to have no second
 * track goes on without it ({@code micMissing}).</p>
 *
 * <p>Frames arrive as RGBA, whose bytes are already {@link NativeImage}'s pixel layout, so the
 * reader reads each into a direct buffer and {@code memCopy}s it whole into a staging image under {@code fillLock} and swaps it with {@code back} under
 * {@code lock}, so the render thread's {@link #copyLatestInto} only ever waits for a swap. {@link
 * #close()} never waits for the reader: it interrupts it (ending a backoff sleep) and kills ffmpeg
 * (ending a blocked read), then frees both images under both locks — the reader checks {@code closed}
 * under {@code fillLock} before it touches one.</p>
 */
public final class LiveHlsSession implements IMediaSession {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long IDLE_KILL_MS = 30_000;
    /**
     * A live run with no new frame for this long is stuck — its playlist vanished without an ENDLIST
     * and ffmpeg stopped refetching but never exits. About two segments: a viewer legitimately waits
     * up to one for the next.
     */
    static final long STALL_MS = 20_000;
    /** ffmpeg's read/write timeout, µs: a dead socket ends the run instead of blocking forever. */
    static final long RW_TIMEOUT_US = 15_000_000L;
    /** A playlist larger than this is not one of ours. */
    private static final int MAX_PLAYLIST_BYTES = 256 * 1024;
    /** The only entries a Live Feed playlist may list: the encoder's and the renditions' segment names. */
    private static final Pattern SEGMENT = Pattern.compile("seg\\d{5}\\.ts");
    private static final HttpClient ENDLIST_CHECK = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NORMAL).build();

    private final String playlistUrl;
    private final String mediaUrl;
    private final boolean replay;
    /** A clip on this computer ({@link #localLoop}), looped in colour; never a URL anyone else chose. */
    private final boolean local;
    /** The size asked for; frames come at least this big, in the stream's own shape. */
    private final int width, height;
    /** The newest frame's real size ({@code width×height} until one arrives); changes only under {@code lock}. */
    private volatile LiveFrameShape.Size shape;
    /** Guarded by {@code lock}: the newest whole frame. */
    private NativeImage back;
    /** Guarded by {@code fillLock}: the frame being decoded. */
    private NativeImage staging;
    private final Object lock = new Object();
    private final Object fillLock = new Object();
    private volatile long frameSeq;
    private volatile MediaStatus status = MediaStatus.LOADING;
    private volatile long lastWantedMs = System.currentTimeMillis();
    private volatile boolean closed;
    private volatile boolean finished;
    /** The playlist listed something other than our own segments: never decoded, shown as static. */
    private volatile boolean refused;
    private volatile Process process;
    private volatile Thread reader;
    /** The newest frame, or the start of the current ffmpeg run if later: what {@link #stalled} measures from. */
    private volatile long lastProgressMs = System.currentTimeMillis();
    /** The run the stall watchdog already killed, so it is killed (and logged) once. */
    private volatile Process stallKilled;
    /** This feed's sound, for every speaker playing it. */
    private final LiveAudioRing audio = new LiveAudioRing();
    /** The stream has no audio track (ffmpeg said so): runs decode the picture only. */
    private volatile boolean noAudio;
    /** The current run's ffmpeg said its audio map matched nothing. */
    private volatile boolean audioMissing;
    /** When the newest sound arrived, ms; 0 before any. */
    private volatile long lastAudioMs;
    /** The audio track a speaker plays ({@link LiveSoundTrack}): the mix, or the game alone for Kid mode. */
    private final int soundTrack;
    /** The stream carries a mic track (its second), to be decoded for the level meter. */
    private final boolean micTrack;
    /** The stream has no second audio track after all (ffmpeg said so): runs leave the mic map out. */
    private volatile boolean micMissing;
    /** The current run's ffmpeg said its mic map ({@code 0:a:1}) matched nothing. */
    private volatile boolean micMapFailed;
    /** How loud the streamer's mic is, from the two tracks. */
    private final LiveMicMeter mic = new LiveMicMeter();
    /**
     * How long a feed may go without sound and still count as {@link #hasSound sounding}: as long as a
     * run may go without a frame ({@link #STALL_MS}). At the live edge ffmpeg waits for the next segment,
     * two to three seconds on a young playlist (measured 2026-11); a shorter window (it was 2 s) ended
     * the speaker on every such wait and started a fresh one after, which threw away the cushion
     * {@link LiveAudioRing} had grown and so turned each wait into a stutter. The ring plays silence
     * through a wait by itself.
     */
    static final long AUDIO_FRESH_MS = STALL_MS;
    /**
     * Where a run's sound comes back: IPv4 loopback by number, never {@code getLoopbackAddress()}, which
     * Minecraft's JVM (IPv6 preferred) answers with {@code ::1} while ffmpeg dials {@code 127.0.0.1}.
     */
    private static final InetAddress AUDIO_HOST = ipv4Loopback();
    /** How long a run's ffmpeg has to connect its audio output. */
    private static final int AUDIO_ACCEPT_MS = 10_000;

    public LiveHlsSession(String playlistUrl, int width, int height) {
        this(playlistUrl, width, height, false);
    }

    /**
     * {@code replay}: the URL is one finished segment of the last stream, looped forever in black
     * and white with a little noise — what a dark channel shows between broadcasts.
     */
    public LiveHlsSession(String playlistUrl, int width, int height, boolean replay) {
        this(playlistUrl, playlistUrl, width, height, replay);
    }

    /**
     * {@code playlistUrl} is the stream's identity — the source playlist the relay's status names,
     * which {@code playedToEnd} and the streamer's own-broadcast check compare against; {@code
     * mediaUrl} is what ffmpeg actually reads: the same URL, or one of the relay's smaller
     * renditions of it.
     */
    public LiveHlsSession(String playlistUrl, String mediaUrl, int width, int height, boolean replay) {
        this(playlistUrl, mediaUrl, width, height, replay, false, false, LiveSoundTrack.MIX);
    }

    /** {@code micTrack}: the stream carries a mic track (its second), decoded for the level meter ({@link #micLevel}). */
    public LiveHlsSession(String playlistUrl, String mediaUrl, int width, int height, boolean replay, boolean micTrack) {
        this(playlistUrl, mediaUrl, width, height, replay, false, micTrack, LiveSoundTrack.MIX);
    }

    /**
     * {@code soundTrack}: the audio track the speaker plays ({@link LiveSoundTrack}). The game-only track
     * is the mic track itself, so a session playing it keeps no level meter ({@code micTrack} is ignored).
     */
    public LiveHlsSession(String playlistUrl, String mediaUrl, int width, int height, boolean replay, boolean micTrack,
                          int soundTrack) {
        this(playlistUrl, mediaUrl, width, height, replay, false, micTrack, soundTrack);
    }

    private LiveHlsSession(String playlistUrl, String mediaUrl, int width, int height, boolean replay, boolean local,
                           boolean micTrack, int soundTrack) {
        this.playlistUrl = playlistUrl;
        this.mediaUrl = mediaUrl;
        this.replay = replay;
        this.local = local;
        this.soundTrack = soundTrack;
        this.micTrack = micTrack && !replay && !local && soundTrack == LiveSoundTrack.MIX;
        this.width = width;
        this.height = height;
        this.shape = new LiveFrameShape.Size(width, height);
        this.back = new NativeImage(NativeImage.Format.RGBA, width, height, false);
        this.staging = new NativeImage(NativeImage.Format.RGBA, width, height, false);
    }

    /**
     * A video file this client made itself (the streamer's death clip, {@link LiveDeathClip}), looped
     * forever in colour. It behaves like a replay — no playlist check, no stall watchdog, no end — but
     * ffmpeg may read only local files.
     */
    public static LiveHlsSession localLoop(java.nio.file.Path file, int width, int height) {
        String path = file.toAbsolutePath().toString();
        return new LiveHlsSession(path, path, width, height, true, true, false, LiveSoundTrack.MIX);
    }

    /** The source playlist this session stands for (not necessarily what it decodes). */
    public String playlistUrl() { return playlistUrl; }

    /** The audio track this session's speaker plays ({@link LiveSoundTrack}). */
    public int soundTrack() { return soundTrack; }

    /** The playlist ffmpeg reads: the source, or a rendition of it. */
    public String mediaUrl() { return mediaUrl; }

    /** This feed's sound ({@link LiveAudioRing}): empty for the death clip and a stream without audio. */
    public LiveAudioRing audio() { return audio; }

    /** How loud the streamer's mic is now, 0 to 1 ({@link LiveMicMeter}); 0 for a stream without one. */
    public float micLevel() {
        return mic.level();
    }

    /** Whether this session decodes the stream's mic track alongside its sound. */
    boolean decodesMicTrack() {
        return micTrack && !micMissing;
    }

    /** Whether sound arrived within {@link #AUDIO_FRESH_MS}: there is something for a speaker to play. */
    public boolean hasSound() {
        return !closed && lastAudioMs != 0 && System.currentTimeMillis() - lastAudioMs < AUDIO_FRESH_MS;
    }

    /** The decode width, in pixels. */
    public int width() { return width; }
    /** The newest frame's real size: the stream's own shape once a frame is in, {@code width×height} before. */
    public LiveFrameShape.Size shape() { return shape; }
    public long frameSequence() { return frameSeq; }
    public MediaStatus status() { return status; }

    /** True once a live playlist was played to its ENDLIST: the stream is over and this session is done. */
    public boolean finished() { return finished; }

    /**
     * Whether an ffmpeg run that just ended reached the end of the stream: a clean exit (0) after at
     * least one frame on a live playlist that really carries ENDLIST. ffmpeg also exits 0 when a live
     * playlist starts answering 404 — a vanished stream, not a finished one — so the exit code alone
     * is not enough. A replay loops forever.
     */
    static boolean reachedEnd(int exitCode, long framesThisRun, boolean replay, boolean playlistEnded) {
        return !replay && exitCode == 0 && framesThisRun > 0 && playlistEnded;
    }

    /** A playlist fetch shows the stream is over: it is there and closed with ENDLIST. */
    static boolean isEndlist(int httpStatus, @Nullable String body) {
        return httpStatus == 200 && body != null && body.contains("#EXT-X-ENDLIST");
    }

    /** True once the playlist was refused ({@link #safePlaylist}): the feed shows static, never this stream. */
    public boolean refused() { return refused; }

    /**
     * Whether a playlist body lists only what a Live Feed playlist may: relative {@code segNNNNN.ts}
     * entries, and no tag carrying a {@code URI=} (a key, map or alternate rendition ffmpeg would
     * fetch from wherever it says). Anything else — an absolute URL, a path, another name — would make
     * every viewer's ffmpeg fetch from a host the streamer picked.
     */
    static boolean safePlaylist(@Nullable String body) {
        if (body == null || !body.startsWith("#EXTM3U")) return false;
        for (String raw : body.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) {
                if (line.toUpperCase(java.util.Locale.ROOT).contains("URI=")) return false;
            } else if (!SEGMENT.matcher(line).matches()) {
                return false;
            }
        }
        return true;
    }

    /** One playlist fetch: status plus body (null past {@link #MAX_PLAYLIST_BYTES}). */
    private record Fetched(int status, @Nullable String body) {}

    /** Reader thread: fetch the playlist once. */
    private Fetched fetchPlaylist() throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(mediaUrl))
            .timeout(Duration.ofSeconds(5)).GET().build();
        HttpResponse<InputStream> r = ENDLIST_CHECK.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            byte[] bytes = in.readNBytes(MAX_PLAYLIST_BYTES + 1);
            String body = bytes.length > MAX_PLAYLIST_BYTES ? null : new String(bytes, StandardCharsets.UTF_8);
            return new Fetched(r.statusCode(), body);
        }
    }

    /** Reader thread: fetch the playlist once and check it for ENDLIST; any failure reads as "not ended". */
    private boolean playlistEnded() throws InterruptedException {
        try {
            Fetched f = fetchPlaylist();
            return isEndlist(f.status(), f.body());
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.debug("[DungeonTrain] live decoder: ENDLIST check for {} failed: {}", playlistUrl, e.toString());
            return false;
        }
    }

    /**
     * Reader thread, before each live run: whether the playlist is safe to hand ffmpeg. False on a
     * fetch failure too (the run is skipped into the backoff); a playlist that is there but lists
     * something else marks the session {@link #refused}.
     */
    private boolean playlistSafe() throws InterruptedException {
        Fetched f;
        try {
            f = fetchPlaylist();
        } catch (IOException e) {
            // No answer at all: counts against the viewer's route (LiveRoutePicker moves on after a few).
            LiveRoutePicker.reportRead(mediaUrl, false);
            LOGGER.debug("[DungeonTrain] live decoder: playlist check for {} failed: {}", mediaUrl, e.toString());
            return false;
        } catch (IllegalArgumentException e) {
            LOGGER.debug("[DungeonTrain] live decoder: playlist check for {} failed: {}", mediaUrl, e.toString());
            return false;
        }
        // Any answer, even a 404 (a playlist host that just restarted), proves the route reaches its server;
        // but a fallback's 502/503/504 is the route itself failing or switched off (LiveRoutePicker#gatewayError).
        LiveRoutePicker.reportRead(mediaUrl,
            !(LiveRoutePicker.viaFallback(mediaUrl) && LiveRoutePicker.gatewayError(f.status())));
        if (f.status() != 200) {
            LOGGER.debug("[DungeonTrain] live decoder: playlist check for {} answered {}", mediaUrl, f.status());
            return false;
        }
        if (safePlaylist(f.body())) return true;
        refused = true;
        LOGGER.warn("[DungeonTrain] live decoder: refusing {}: it lists entries other than its own segments", mediaUrl);
        return false;
    }

    /**
     * A replay run has no playlist check, so its frames speak for the route. A run with none never counts
     * against it: an expired clip fails on every route alike (the relay can name one), and would otherwise walk
     * every off-air TV off Cloudflare. Only a live playlist's check moves a viewer.
     */
    private void reportReplayRun(long framesThisRun) {
        if (framesThisRun > 0) LiveRoutePicker.reportRead(mediaUrl, true);
    }

    /**
     * Whether a live run has gone quiet for good: frames were decoded, then none for {@link #STALL_MS}.
     * A replay loops a local-length segment and never stalls this way; before the first frame the
     * waiting pattern is already showing.
     */
    static boolean stalled(long lastProgressMs, long nowMs, boolean replay, long framesSeen) {
        return !replay && framesSeen > 0 && nowMs - lastProgressMs >= STALL_MS;
    }

    /** The current ffmpeg run, or null between runs — for the {@code [live]} perf line's CPU sample. */
    @Nullable
    Process currentProcess() {
        return process;
    }

    /** Whether the decoder thread is still running. */
    boolean decoding() {
        Thread r = reader;
        return r != null && r.isAlive();
    }

    /** A TV wants this feed right now; (re)start decoding if idle. */
    public synchronized void touch(FFmpeg ffmpeg) {
        lastWantedMs = System.currentTimeMillis();
        if (closed || finished || refused) return;
        if (reader != null && reader.isAlive()) {
            killIfStalled(lastWantedMs);
            return;
        }
        reader = new Thread(() -> readLoop(ffmpeg), "dt-live-decoder");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Client tick: end a run nobody is watching ({@link #IDLE_KILL_MS} without a {@link #touch}) or one
     * that stalled — whether or not anything renders the feed. A signal, never a wait: the reader's
     * blocked read ends and its loop takes it from there.
     */
    public synchronized void watchdog(long nowMs) {
        if (closed) return;
        Process p = process;
        if (p == null) return;
        if (nowMs - lastWantedMs >= IDLE_KILL_MS) {
            p.destroyForcibly();
            return;
        }
        killIfStalled(nowMs);
    }

    /**
     * A stalled run shows buffering and its ffmpeg is killed — a signal, never a wait —
     * so the reader's blocked read ends and {@link #readLoop} falls into its backoff and retries.
     */
    private void killIfStalled(long nowMs) {
        Process p = process;
        if (p == null || p == stallKilled || !stalled(lastProgressMs, nowMs, replay, frameSeq)) return;
        stallKilled = p;
        status = MediaStatus.BUFFERING;
        LivePerfStats.stall();
        LOGGER.info("[DungeonTrain] live decoder: no frame for {} s, restarting {}",
            (nowMs - lastProgressMs) / 1000, playlistUrl);
        p.destroyForcibly();
    }

    private boolean idle() {
        return System.currentTimeMillis() - lastWantedMs >= IDLE_KILL_MS;
    }

    /** The reader's frame buffer, grown when a frame is bigger than any before it. */
    private static final class FrameBuffer {
        ByteBuffer buf;
        FrameBuffer(int bytes) { buf = MemoryUtil.memAlloc(bytes); }
        ByteBuffer fit(int bytes) {
            if (buf.capacity() < bytes) buf = MemoryUtil.memRealloc(buf, bytes);
            return buf;
        }
    }

    private void readLoop(FFmpeg ffmpeg) {
        FrameBuffer frame = new FrameBuffer(width * height * 4);
        try {
            readLoop(ffmpeg, frame);
        } finally {
            MemoryUtil.memFree(frame.buf);
        }
    }

    private void readLoop(FFmpeg ffmpeg, FrameBuffer frame) {
        boolean catchup = !replay && FfmpegSupport.hasReadrateCatchup(ffmpeg);
        long backoffMs = 2000;
        while (!closed && !idle()) {
            Process p = null;
            ServerSocket sound = null;
            ServerSocket micSound = null;
            try {
                status = frameSeq == 0 ? MediaStatus.LOADING : MediaStatus.BUFFERING;
                if (!replay && !playlistSafe()) {
                    if (refused) break;
                    throw new IOException("playlist not reachable");
                }
                LOGGER.info("[DungeonTrain] live decoder: {} at {}x{}{}", mediaUrl, width, height,
                    mediaUrl.equals(playlistUrl) ? "" : " (for " + playlistUrl + ")");
                audioMissing = false;
                micMapFailed = false;
                sound = local || noAudio ? null : new ServerSocket(0, 1, AUDIO_HOST);
                int port = sound != null ? sound.getLocalPort() : 0;
                micSound = sound != null && decodesMicTrack() ? new ServerSocket(0, 1, AUDIO_HOST) : null;
                int micPort = micSound != null ? micSound.getLocalPort() : 0;
                p = ffmpeg.runFFmpeg(local ? localArgs(mediaUrl, width, height)
                    : args(mediaUrl, width, height, replay, catchup, port, micPort, soundTrack));
                LivePerfStats.decoderRun();
                lastProgressMs = System.currentTimeMillis(); // a fresh run gets a whole stall window
                process = p;
                if (closed) break;
                FfmpegSupport.drain(p.getErrorStream(), "decoder", this::onDecoderError);
                if (sound != null) startAudioReader(sound, false);
                if (micSound != null) startAudioReader(micSound, true);
                long framesThisRun = 0;
                try (InputStream in = new BufferedInputStream(p.getInputStream(), 1 << 16);
                     ReadableByteChannel ch = Channels.newChannel(in)) {
                    while (!closed) {
                        if (idle()) break;
                        LiveFrameShape.Size size = LiveFrameShape.read(in);
                        if (size == null) break;
                        ByteBuffer buf = frame.fit(size.width() * size.height() * 4);
                        if (!readFully(ch, buf, size.width() * size.height() * 4)) break;
                        if (!publish(buf, size)) break;
                        framesThisRun++;
                        status = MediaStatus.READY;
                        backoffMs = 2000;
                    }
                }
                if (replay && !local && !closed) reportReplayRun(framesThisRun);
                if (!closed && p.waitFor(2, TimeUnit.SECONDS) && reachedEnd(p.exitValue(), framesThisRun, replay, true)) {
                    // A clean exit: the end of the stream, or its playlist vanished. Only ENDLIST is the end.
                    if (playlistEnded()) {
                        finished = true;
                        LOGGER.debug("[DungeonTrain] live decoder: {} played to its end", playlistUrl);
                    } else {
                        LOGGER.info("[DungeonTrain] live decoder: {} stopped without ENDLIST, retrying", playlistUrl);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (IOException e) {
                LOGGER.debug("[DungeonTrain] live decoder: {}", e.toString());
            } finally {
                if (p != null) p.destroyForcibly();
                process = null;
                closeQuietly(sound);
                closeQuietly(micSound);
            }
            if (micMapFailed && !micMissing) {
                // One track after all: the sound stays, the mic level reads the mix alone from now on.
                micMissing = true;
                LOGGER.info("[DungeonTrain] live decoder: no mic track on {} (second audio map matched nothing), level reads the mix", playlistUrl);
                continue;
            }
            if (audioMissing && !noAudio) {
                // The stream has no sound: decode its picture alone from now on, straight away.
                noAudio = true;
                LOGGER.info("[DungeonTrain] live decoder: no sound for {} (no audio track, or its output failed), picture only", playlistUrl);
                continue;
            }
            if (closed || finished || refused || idle()) break;
            status = frameSeq == 0 ? MediaStatus.LOADING : MediaStatus.BUFFERING;
            try { Thread.sleep(backoffMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            backoffMs = Math.min(backoffMs * 2, 30_000);
        }
        status = frameSeq == 0 ? MediaStatus.LOADING : MediaStatus.BUFFERING;
    }

    /**
     * A decoder stderr line: notes a run whose sound cannot be had — no audio track, or its loopback
     * output would not open — so the next run decodes the picture alone rather than failing again.
     */
    private void onDecoderError(String line) {
        if (soundTrack != LiveSoundTrack.MIX) {
            // The speaker plays the game-only track and there is no mic map: a missing track is missing sound.
            if (audioMissing(line, soundTrack) || audioOutputFailed(line)) audioMissing = true;
            return;
        }
        if (micTrackMissing(line)) {
            // ffmpeg 8's unnamed "matches no streams" line came first and was about this map, not the sound's.
            micMapFailed = true;
            audioMissing = false;
            return;
        }
        if (audioMissing(line) || audioOutputFailed(line)) audioMissing = true;
    }

    /** Whether an ffmpeg error line says the mic map ({@code -map 0:a:1}) found nothing. Pure, for the tests. */
    static boolean micTrackMissing(String line) {
        return line.contains("'0:a:1'");
    }

    /** Whether an ffmpeg error line says the loopback sound output would not open. Pure, for the tests. */
    static boolean audioOutputFailed(String line) {
        return line.contains("Error opening output") && line.contains("tcp://127.0.0.1:");
    }

    /**
     * Whether an ffmpeg error line says {@code -map 0:a:0} found nothing. ffmpeg 8 names the map in a
     * second line ("Stream map '' matches no streams." then "Failed to set value '0:a:0' for option
     * 'map'"); older ones in the first. Pure, for the tests.
     */
    static boolean audioMissing(String line) {
        return audioMissing(line, LiveSoundTrack.MIX);
    }

    /** {@link #audioMissing(String)} for the sound map of {@code track}. Pure, for the tests. */
    static boolean audioMissing(String line, int track) {
        return line.contains("'0:a:" + track + "'") || (line.contains("matches no streams") && !line.contains("0:v"));
    }

    /**
     * Reader side of a run's sound: wait for ffmpeg to connect its audio output, then copy everything it
     * writes into {@link #audio} until the run ends. Always reads to the end — an unread socket would
     * block ffmpeg, and the picture with it.
     */
    private void startAudioReader(ServerSocket server, boolean micTrack) {
        Thread t = new Thread(() -> {
            try {
                server.setSoTimeout(AUDIO_ACCEPT_MS);
                try (Socket s = server.accept(); InputStream in = s.getInputStream()) {
                    closeQuietly(server); // one connection, ffmpeg's
                    byte[] chunk = new byte[4096];
                    int n;
                    while ((n = in.read(chunk)) > 0) {
                        if (closed) continue;
                        if (micTrack) {
                            mic.game(chunk, 0, n);
                        } else {
                            audio.write(chunk, 0, n);
                            lastAudioMs = System.currentTimeMillis();
                            mic.mix(chunk, 0, n);
                        }
                    }
                }
            } catch (SocketTimeoutException e) {
                LOGGER.debug("[DungeonTrain] live decoder: no {} connection for {}", micTrack ? "mic track" : "audio", playlistUrl);
            } catch (IOException e) {
                // the run ended
            }
        }, micTrack ? "dt-live-audio-mic" : "dt-live-audio");
        t.setDaemon(true);
        t.start();
    }

    private static InetAddress ipv4Loopback() {
        try {
            return InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException(e); // four bytes is always a valid address
        }
    }

    private static void closeQuietly(@Nullable ServerSocket s) {
        if (s == null) return;
        try { s.close(); } catch (IOException ignored) { /* already closed */ }
    }

    /**
     * Copies one whole RGBA frame of {@code size} into the staging image (made anew when the size
     * changed) and swaps it in; false once the session is closed.
     */
    private boolean publish(ByteBuffer frame, LiveFrameShape.Size size) {
        long startNs = System.nanoTime();
        synchronized (fillLock) {
            if (closed) return false;
            if (staging.getWidth() != size.width() || staging.getHeight() != size.height()) {
                staging.close();
                staging = new NativeImage(NativeImage.Format.RGBA, size.width(), size.height(), false);
            }
            NativeImage fill = staging;
            MemoryUtil.memCopy(MemoryUtil.memAddress(frame), ((NativeImageAccessor) (Object) fill).dungeontrain$pixels(),
                (long) size.width() * size.height() * 4);
            synchronized (lock) {
                staging = back;
                back = fill;
                shape = size;
                frameSeq++;
            }
            lastProgressMs = System.currentTimeMillis();
            LivePerfStats.decoded(System.nanoTime() - startNs);
        }
        return true;
    }

    /**
     * {@code catchup}: this ffmpeg has {@code -readrate_catchup} (7.1+), so a live run paces with
     * {@code -readrate 1} and may run ahead after a stall; without it, {@code -re}. The replay loop
     * always uses {@code -re} — {@code -stream_loop} would otherwise spin through it.
     */
    static String[] args(String playlistUrl, int width, int height, boolean replay, boolean catchup) {
        return args(playlistUrl, width, height, replay, catchup, 0);
    }

    /**
     * {@link #args(String, int, int, boolean, boolean)} with the sound too, when {@code audioPort} is a
     * loopback port this session listens on ({@link #audioArgs}); 0 decodes the picture alone.
     */
    static String[] args(String playlistUrl, int width, int height, boolean replay, boolean catchup, int audioPort) {
        return args(playlistUrl, width, height, replay, catchup, audioPort, 0);
    }

    /**
     * {@link #args(String, int, int, boolean, boolean, int)} with the mic track too, when {@code micPort} is a
     * second loopback port this session listens on: the stream's second audio track goes there for the
     * level meter ({@link #audioArgs}); 0 leaves it out.
     */
    static String[] args(String playlistUrl, int width, int height, boolean replay, boolean catchup, int audioPort, int micPort) {
        return args(playlistUrl, width, height, replay, catchup, audioPort, micPort, LiveSoundTrack.MIX);
    }

    /**
     * {@link #args(String, int, int, boolean, boolean, int, int)} with the sound read from {@code soundTrack}
     * ({@link LiveSoundTrack}) instead of the mix.
     */
    static String[] args(String playlistUrl, int width, int height, boolean replay, boolean catchup, int audioPort, int micPort,
                         int soundTrack) {
        String protocols = playlistUrl.startsWith("http://") ? "http,https,tls,tcp" : "https,tls,tcp";
        List<String> a = new ArrayList<>(List.of("-hide_banner", "-loglevel", "error", "-nostdin",
            "-protocol_whitelist", protocols, "-rw_timeout", Long.toString(RW_TIMEOUT_US)));
        if (replay || !catchup) a.add("-re");
        else a.addAll(List.of("-readrate", "1", "-readrate_catchup", "2"));
        // Frame-threaded H.264 decoding holds the picture back a frame per thread (360 ms on 12 cores,
        // measured), while the sound goes straight out: slice threads keep the two together.
        if (audioPort > 0) a.addAll(List.of("-thread_type", "slice"));
        if (replay) {
            a.addAll(List.of("-stream_loop", "-1", "-i", playlistUrl));
            a.addAll(audioArgs(audioPort, micPort, soundTrack));
            a.addAll(List.of("-vf", cover(width, height) + ",format=gray,noise=alls=18:allf=t+u,format=rgba"));
        } else {
            // Never -reconnect_streamed: FFmpeg 9.1 takes the normal end of a chunked playlist for a
            // dropped connection and re-reads it forever, so no segment ever opens (0 frames). Without it a
            // segment cut mid-way is skipped by the HLS demuxer and the next one plays, on every version.
            a.addAll(List.of("-live_start_index", "-1",
                "-reconnect", "1", "-reconnect_delay_max", "5",
                "-i", playlistUrl));
            a.addAll(audioArgs(audioPort, micPort, soundTrack));
            a.addAll(List.of("-vf", cover(width, height)));
        }
        a.addAll(List.of(PAM_OUT));
        return a.toArray(new String[0]);
    }

    /**
     * The options between the input and the picture output: with no {@code audioPort}, {@code -an}; else
     * a first output of the stream's first audio track — named, never left to ffmpeg's pick, since a mic
     * stream carries the game + mic mix first and the game alone second — as 24 kHz mono PCM to the
     * loopback port, then {@code -map 0:v:0} for the picture output that follows.
     */
    static List<String> audioArgs(int audioPort) {
        return audioArgs(audioPort, 0);
    }

    /**
     * {@link #audioArgs(int)}, and with a {@code micPort} a second output of the stream's second audio
     * track (the game alone) in the same form, for the mic level meter; 0 leaves it out. A mic stream's
     * sound is always its first track: the second never reaches a speaker.
     */
    static List<String> audioArgs(int audioPort, int micPort) {
        return audioArgs(audioPort, micPort, LiveSoundTrack.MIX);
    }

    /**
     * {@link #audioArgs(int, int)} with the speaker's sound read from {@code soundTrack}: the game-only
     * track for a Kid mode viewer of a voice not approved for kids ({@link LiveSoundTrack}). That track is
     * the mic meter's own, so the mic output is left out then whatever {@code micPort} says.
     */
    static List<String> audioArgs(int audioPort, int micPort, int soundTrack) {
        if (audioPort <= 0) return List.of("-an");
        List<String> a = new ArrayList<>(pcmOut("0:a:" + soundTrack, audioPort));
        if (micPort > 0 && soundTrack == LiveSoundTrack.MIX) a.addAll(pcmOut("0:a:1", micPort));
        a.addAll(List.of("-map", "0:v:0"));
        return List.copyOf(a);
    }

    /** One audio output: {@code track} as 24 kHz mono s16le PCM to the loopback {@code port}. */
    private static List<String> pcmOut(String track, int port) {
        return List.of("-map", track, "-vn", "-ac", "1", "-ar", "24000", "-f", "s16le", "tcp://127.0.0.1:" + port);
    }

    /** Every decoder's output: RGBA frames as PAM, each with its own size ({@link LiveFrameShape}). */
    private static final String[] PAM_OUT = {"-f", "image2pipe", "-c:v", "pam", "-pix_fmt", "rgba", "-"};

    /**
     * The video filter for a {@code width×height} viewer: the stream scaled, in its own shape, until it
     * covers that size. Never stretched and not cropped here: each view crops or fits it as it needs
     * ({@link #copyLatestInto}).
     */
    static String cover(int width, int height) {
        return "scale=" + width + ":" + height + ":force_original_aspect_ratio=increase";
    }

    /** {@link #localLoop}'s ffmpeg: a file on this computer and nothing else, looped at real time, in colour. */
    static String[] localArgs(String path, int width, int height) {
        List<String> a = new ArrayList<>(List.of("-hide_banner", "-loglevel", "error", "-nostdin", "-protocol_whitelist", "file",
            "-re", "-stream_loop", "-1", "-i", path, "-an", "-vf", cover(width, height)));
        a.addAll(List.of(PAM_OUT));
        return a.toArray(new String[0]);
    }

    public boolean isReplay() {
        return replay;
    }

    /**
     * Fills {@code frame} and flips it, so its position is 0 again: LWJGL's {@code memAddress} is the
     * buffer's address plus its position, and a full buffer's position is one past its last byte.
     * False at end of stream.
     */
    static boolean readFully(ReadableByteChannel ch, ByteBuffer frame) throws IOException {
        return readFully(ch, frame, frame.capacity());
    }

    /** {@link #readFully(ReadableByteChannel, ByteBuffer)} for the first {@code bytes} of {@code frame}. */
    static boolean readFully(ReadableByteChannel ch, ByteBuffer frame, int bytes) throws IOException {
        frame.clear().limit(bytes);
        while (frame.hasRemaining()) {
            if (ch.read(frame) < 0) return false;
        }
        frame.flip();
        return true;
    }

    /**
     * Render thread: copy the newest frame into {@code dst}; false if nothing decoded yet. A {@code dst}
     * of the frame's own size gets all of it; any other size gets its centred middle, cropped, never
     * scaled (so a TV's fixed screen fills, whatever the stream's shape).
     */
    public boolean copyLatestInto(NativeImage dst) {
        if (frameSeq == 0) return false;
        synchronized (lock) {
            if (dst.getWidth() == back.getWidth() && dst.getHeight() == back.getHeight()) {
                dst.copyFrom(back);
            } else {
                copyCentre(back, dst);
            }
        }
        return true;
    }

    private static void copyCentre(NativeImage src, NativeImage dst) {
        int[] o = centreOffsets(src.getWidth(), src.getHeight(), dst.getWidth(), dst.getHeight());
        long from = ((NativeImageAccessor) (Object) src).dungeontrain$pixels();
        long to = ((NativeImageAccessor) (Object) dst).dungeontrain$pixels();
        long srcRow = (long) src.getWidth() * 4;
        long dstRow = (long) dst.getWidth() * 4;
        for (int r = 0; r < o[5]; r++) {
            MemoryUtil.memCopy(from + (o[1] + r) * srcRow + o[0] * 4L, to + (o[3] + r) * dstRow + o[2] * 4L, o[4] * 4L);
        }
    }

    /**
     * Where {@link #copyLatestInto} crops: {@code {srcX, srcY, dstX, dstY, cols, rows}} for the centred
     * overlap of a {@code srcW×srcH} frame and a {@code dstW×dstH} image.
     */
    static int[] centreOffsets(int srcW, int srcH, int dstW, int dstH) {
        int cols = Math.min(srcW, dstW);
        int rows = Math.min(srcH, dstH);
        return new int[] {(srcW - cols) / 2, (srcH - rows) / 2, (dstW - cols) / 2, (dstH - rows) / 2, cols, rows};
    }

    // ---- IMediaSession ---------------------------------------------------------------------------

    /** A view of fixed {@code width×height}: the frame's centred middle (TVs). */
    @Override
    public IWebTexture createTextureView(ResourceLocation resourceLocation) {
        return new LiveFeedTexture(resourceLocation, this, width, height);
    }

    /** A view of the whole frame at its real size now ({@link #shape}); make a new one if the shape changes. */
    public LiveFeedTexture createFullView(ResourceLocation resourceLocation) {
        LiveFrameShape.Size s = shape;
        return new LiveFeedTexture(resourceLocation, this, s.width(), s.height());
    }

    @Override
    public boolean shouldRefreshTexture(IWebTexture tt) {
        return true;
    }

    @Override
    public boolean isFailed() {
        return false;
    }

    @Override
    public MediaError getError() {
        return MediaError.NONE;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Process p = process;
        if (p != null) p.destroyForcibly();
        Thread r = reader;
        if (r != null) r.interrupt();
        synchronized (fillLock) {
            synchronized (lock) {
                back.close();
                staging.close();
            }
        }
    }
}
