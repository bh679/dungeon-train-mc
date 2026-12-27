package games.brennan.dungeontrain.client.live;

import com.mojang.logging.LogUtils;
import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Feeds grabbed frames to an ffmpeg process that writes live HLS into a session directory.
 *
 * <p>A writer thread paces at exactly {@code fps}: every tick it sends the newest frame the
 * {@link LiveFrameGrabber} produced, or the previous one again if the game rendered nothing new,
 * so ffmpeg's raw-video input is genuinely constant-rate however the frame rate wobbles. A keyframe
 * every {@value #KEYFRAME_SECONDS} s by default ({@code -g fps*2}, five per 10 s segment; the relay may set another per stream,
 * {@link Cadence}: 3 s for 3 s Quicker Streams segments) is what Twitch's RTMP
 * ingest requires of a stream the relay forwards with {@code -c:v copy}; because the segment length is
 * a multiple of it, every segment still opens on a keyframe and a viewer can join at any boundary.</p>
 *
 * <p>Output: {@code seg00000.ts, seg00001.ts, …} and {@code live.m3u8} in {@code dir}; ffmpeg
 * deletes segments that fall out of the window ({@link #listSizeFor}: ~60 s of stream) itself, writes each segment to a temp name
 * until complete, and rewrites the playlist only when a segment is whole — so the uploader can
 * trust the playlist as its manifest of finished files.</p>
 *
 * <p>With stream audio on, ffmpeg also reads the game's sound as a second input from a loopback port
 * ({@code LiveAudioPump}), paced against {@link #framesWritten()}, and muxes it as AAC into the same
 * segments. The picture's encoding and segmenting are the same either way.</p>
 *
 * <p>A stream with a mic track reads four channels from that port ({@code mixL, mixR, gameL, gameR}) and
 * writes two AAC tracks from them: track 0 the game with the streamer's voice, track 1 the game alone
 * (the relay picks which one goes where). Without a mic the arguments are exactly the one-track ones.</p>
 */
public final class LiveEncoder implements AutoCloseable {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Seconds of stream the playlist window holds whatever the segment length: Twitch pushers and the
     *  relay's renditions worker read the window, and late uploads would starve them on a shorter one. */
    static final int WINDOW_SECONDS = 60;
    /** The window never drops below the 10 s stream's 6 entries. */
    static final int MIN_LIST_SIZE = 6;
    /** Keyframe cadence in seconds. Twitch accepts at most 4 s; 2 s is its recommendation. */
    static final int KEYFRAME_SECONDS = 2;
    /** Twitch's RTMP ingest refuses keyframes further apart than this. */
    static final int MAX_KEYFRAME_SECONDS = 4;
    /** libx264 defaults to ~1.5 threads per core (sliced under zerolatency) and competes with the game; 720p20 veryfast needs under one core. */
    static final int ENCODER_THREADS = 2;
    /** Save bandwidth: a slower preset finds the same picture in fewer bits, at several times veryfast's CPU. */
    static final String SAVE_BANDWIDTH_PRESET = "medium";
    /** medium needs more than veryfast's two threads to keep up at 720p20; still short of every core. */
    static final int SAVE_BANDWIDTH_THREADS = 4;
    /** Save bandwidth sends this share of {@code bitrateKbps}: medium without zerolatency looks about the same at it. */
    static final double SAVE_BANDWIDTH_BITRATE_FACTOR = 0.55;
    /** The lowest bitrate save-bandwidth mode goes to, matching the config's own floor. */
    static final int MIN_BITRATE_KBPS = 500;
    /** The most video, in kbit, a segment is padded to: with two sound tracks it stays under the relay's 8 MiB cap. */
    static final int MAX_CONSTANT_SEGMENT_KBIT = 60_000;
    /** x264 pads calm pictures with filler up to the bitrate, and says so in the stream: a constant bitrate. */
    static final String CONSTANT_BITRATE_X264_PARAMS = "nal-hrd=cbr:force-cfr=1";
    /** Stream audio bitrate: AAC stereo, plenty for game sound. */
    static final int AUDIO_KBPS = 96;
    /** Channels the pump sends with a mic track: the mix's pair, then the game's. */
    static final int MIC_INPUT_CHANNELS = 4;
    /** Input queue for each input when there are two, so neither blocks ffmpeg's reader on the other. */
    static final int INPUT_QUEUE = 512;
    /** ffmpeg's time to finish after its input ends, on a teardown off the render thread. */
    public static final long ASYNC_GRACE_MS = 15_000;
    /** The same on game shutdown or the render thread, where nothing may wait long. */
    public static final long SHUTDOWN_GRACE_MS = 3_000;

    private final LiveFrameGrabber grabber;
    private final Process process;
    private final Thread writer;
    private final int fps;
    private final boolean saveBandwidth;
    private final boolean constantBitrate;
    private final int videoKbps;
    private volatile boolean running = true;
    private volatile boolean died;
    private final AtomicLong framesWritten = new AtomicLong();

    /**
     * {@code audioPort} 0 = no sound (as before); otherwise the loopback port ffmpeg reads the sound from.
     * {@code saveBandwidth} = compress harder (see {@link #args}).
     */
    public LiveEncoder(FFmpeg ffmpeg, LiveFrameGrabber grabber, Path dir, int fps, int bitrateKbps, Cadence cadence,
                       int audioPort, boolean saveBandwidth) throws IOException {
        this(ffmpeg, grabber, dir, fps, effectiveBitrateKbps(bitrateKbps, saveBandwidth), cadence, audioPort, saveBandwidth, null);
    }

    /**
     * {@code videoKbps} is sent as it is (the adaptive quality's pick, already below the player's
     * setting). {@code resume} non-null = carry on the stream another encoder started in {@code dir}.
     */
    public LiveEncoder(FFmpeg ffmpeg, LiveFrameGrabber grabber, Path dir, int fps, int videoKbps, Cadence cadence,
                       int audioPort, boolean saveBandwidth, @Nullable Resume resume) throws IOException {
        this(ffmpeg, grabber, dir, fps, videoKbps, cadence, audioPort, false, saveBandwidth, true, resume);
    }

    /** {@code micTrack}: the sound input is the pump's four-channel frame, written as two audio tracks. {@code constantBitrate}: see {@link #constantBitrate(int, int)}. */
    public LiveEncoder(FFmpeg ffmpeg, LiveFrameGrabber grabber, Path dir, int fps, int videoKbps, Cadence cadence,
                       int audioPort, boolean micTrack, boolean saveBandwidth, boolean constantBitrate,
                       @Nullable Resume resume) throws IOException {
        this.grabber = grabber;
        this.fps = fps;
        this.saveBandwidth = saveBandwidth;
        this.constantBitrate = constantBitrate;
        this.videoKbps = videoKbps;
        this.process = ffmpeg.runFFmpeg(encodeArgs(grabber.width(), grabber.height(), fps, videoKbps, cadence, dir,
            audioPort, micTrack, saveBandwidth, resume, FfmpegSupport.inputQueueOption(), constantBitrate));
        FfmpegSupport.drain(process.getErrorStream(), "encoder");
        FfmpegSupport.drain(process.getInputStream(), "encoder-out");
        this.writer = new Thread(this::writeLoop, "dt-live-encoder");
        this.writer.setDaemon(true);
        this.writer.start();
    }

    static String[] args(int w, int h, int fps, int bitrateKbps, int segmentSeconds, Path dir) {
        return args(w, h, fps, bitrateKbps, segmentSeconds, dir, 0);
    }

    static String[] args(int w, int h, int fps, int bitrateKbps, int segmentSeconds, Path dir, int audioPort) {
        return args(w, h, fps, bitrateKbps, Cadence.of(segmentSeconds), dir, audioPort, false);
    }

    /**
     * A stream's HLS cadence: segment length, playlist window and keyframe interval, fixed for the
     * stream. The relay may set all three on the claim (Quicker Streams); {@link #of} fills what it did
     * not, and a keyframe interval that would not open every segment on a keyframe is replaced.
     */
    public record Cadence(int segmentSeconds, int listSize, int keyframeSeconds) {
        public static Cadence of(int segmentSeconds) {
            return of(segmentSeconds, 0, 0);
        }

        /** {@code listSize}/{@code keyframeSeconds} 0 = unset: ~60 s of window, {@link #keyframeFor}'s fallback. */
        public static Cadence of(int segmentSeconds, int listSize, int keyframeSeconds) {
            int seg = Math.max(1, segmentSeconds);
            return new Cadence(seg, listSize > 0 ? listSize : listSizeFor(seg), keyframeFor(seg, keyframeSeconds));
        }
    }

    /**
     * The keyframe interval for {@code segmentSeconds}: {@code requested} when it is 1..{@value #MAX_KEYFRAME_SECONDS}
     * and divides the segment (every segment then opens on a keyframe, and ffmpeg cuts where asked); else
     * {@value #KEYFRAME_SECONDS} for an even segment, the segment itself up to {@value #MAX_KEYFRAME_SECONDS} (3 s → 3),
     * else 1. The relay applies the same rule (live-shared.js keyframeFor).
     */
    public static int keyframeFor(int segmentSeconds, int requested) {
        int seg = Math.max(1, segmentSeconds);
        if (requested >= 1 && requested <= MAX_KEYFRAME_SECONDS && seg % requested == 0) return requested;
        if (seg % KEYFRAME_SECONDS == 0) return KEYFRAME_SECONDS;
        return seg <= MAX_KEYFRAME_SECONDS ? seg : 1;
    }

    /** Playlist entries for a segment length: 6 at 10 s, 20 at 3 s (the relay's live-shared listSizeFor). */
    public static int listSizeFor(int segmentSeconds) {
        int s = Math.max(1, segmentSeconds);
        return Math.max(MIN_LIST_SIZE, (WINDOW_SECONDS + s - 1) / s);
    }

    /**
     * With {@code saveBandwidth} the picture costs less upload for more CPU: {@value #SAVE_BANDWIDTH_PRESET}
     * instead of veryfast, no {@code zerolatency} (B-frames and lookahead are most of the saving; a 10 s
     * segment stream doesn't miss the latency), {@value #SAVE_BANDWIDTH_THREADS} threads and
     * {@link #effectiveBitrateKbps} of the bitrate. Keyframes, segments and the codec are unchanged, so
     * Twitch's {@code -c:v copy} and the TVs' decoder take it as before.
     */
    static String[] args(int w, int h, int fps, int bitrateKbps, Cadence cadence, Path dir, int audioPort,
                         boolean saveBandwidth) {
        return encodeArgs(w, h, fps, effectiveBitrateKbps(bitrateKbps, saveBandwidth), cadence, dir, audioPort, saveBandwidth, null);
    }

    /**
     * Picking up a stream another encoder was writing into the same directory, at a new bitrate: the
     * playlist is appended to ({@code append_list} reads the old entries, carries on the segment numbers
     * and marks the join {@code #EXT-X-DISCONTINUITY}), and timestamps start at {@code tsOffsetSeconds},
     * where the previous encoder's left off, so players and Twitch's copy see one continuous clock.
     */
    public record Resume(double tsOffsetSeconds) {}

    /** {@link #args} with the video bitrate {@code kbps} as given, and an optional {@link Resume}. */
    static String[] encodeArgs(int w, int h, int fps, int kbps, Cadence cadence, Path dir, int audioPort,
                               boolean saveBandwidth, @Nullable Resume resume) {
        return encodeArgs(w, h, fps, kbps, cadence, dir, audioPort, false, saveBandwidth, resume);
    }

    /**
     * {@code micTrack} (only with sound): read {@value #MIC_INPUT_CHANNELS} channels and write two stereo
     * AAC tracks, each {@value #AUDIO_KBPS} kbit/s, split by a {@code pan} filter per output stream
     * (simple filters, so the picture's {@code -vf} stays as it is).
     */
    static String[] encodeArgs(int w, int h, int fps, int kbps, Cadence cadence, Path dir, int audioPort,
                               boolean micTrack, boolean saveBandwidth, @Nullable Resume resume) {
        return encodeArgs(w, h, fps, kbps, cadence, dir, audioPort, micTrack, saveBandwidth, resume, true);
    }

    /**
     * {@code inputQueue}: give each input {@code -thread_queue_size} (only with sound). Off where this
     * ffmpeg rejects it as an input option ({@link FfmpegSupport#inputQueueOption}, FFmpeg 9+).
     */
    static String[] encodeArgs(int w, int h, int fps, int kbps, Cadence cadence, Path dir, int audioPort,
                               boolean micTrack, boolean saveBandwidth, @Nullable Resume resume, boolean inputQueue) {
        return encodeArgs(w, h, fps, kbps, cadence, dir, audioPort, micTrack, saveBandwidth, resume, inputQueue, true);
    }

    /** {@code constantBitrate}: the player's switch; a segment too big to pad ignores it ({@link #constantBitrate(int, int)}). */
    static String[] encodeArgs(int w, int h, int fps, int kbps, Cadence cadence, Path dir, int audioPort,
                               boolean micTrack, boolean saveBandwidth, @Nullable Resume resume, boolean inputQueue,
                               boolean constantBitrate) {
        int gop = fps * cadence.keyframeSeconds();
        boolean audio = audioPort > 0;
        boolean mic = audio && micTrack;
        List<String> a = new ArrayList<>(List.of("-hide_banner", "-loglevel", "error", "-nostdin"));
        boolean queue = audio && inputQueue;
        if (queue) a.addAll(List.of("-thread_queue_size", String.valueOf(INPUT_QUEUE)));
        a.addAll(List.of("-f", "rawvideo", "-pix_fmt", "rgba", "-s", w + "x" + h, "-r", String.valueOf(fps), "-i", "-"));
        if (audio) {
            if (queue) a.addAll(List.of("-thread_queue_size", String.valueOf(INPUT_QUEUE)));
            a.addAll(List.of("-f", "s16le", "-ar", "48000", "-ac", mic ? String.valueOf(MIC_INPUT_CHANNELS) : "2",
                "-i", "tcp://127.0.0.1:" + audioPort, "-map", "0:v:0", "-map", "1:a:0"));
            if (mic) a.addAll(List.of("-map", "1:a:0"));
        }
        a.addAll(List.of(
            "-vf", "vflip",
            "-c:v", "libx264"));
        if (saveBandwidth) a.addAll(List.of("-preset", SAVE_BANDWIDTH_PRESET));
        else a.addAll(List.of("-preset", "veryfast", "-tune", "zerolatency"));
        a.addAll(List.of(
            "-pix_fmt", "yuv420p",
            "-threads", String.valueOf(saveBandwidth ? SAVE_BANDWIDTH_THREADS : ENCODER_THREADS),
            "-b:v", kbps + "k", "-maxrate", kbps + "k"));
        a.addAll(rateControlArgs(kbps, constantBitrate && constantBitrate(kbps, cadence.segmentSeconds())));
        a.addAll(List.of(
            "-g", String.valueOf(gop), "-keyint_min", String.valueOf(gop), "-sc_threshold", "0",
            "-force_key_frames", "expr:gte(t,n_forced*" + cadence.keyframeSeconds() + ")"));
        if (mic) {
            a.addAll(List.of("-filter:a:0", "pan=stereo|c0=c0|c1=c1", "-filter:a:1", "pan=stereo|c0=c2|c1=c3"));
        }
        if (audio) a.addAll(List.of("-c:a", "aac", "-b:a", AUDIO_KBPS + "k", "-ar", "48000", "-ac", "2"));
        if (resume != null) {
            a.addAll(List.of("-output_ts_offset", String.format(Locale.ROOT, "%.3f", Math.max(0, resume.tsOffsetSeconds()))));
        }
        a.addAll(List.of(
            "-f", "hls", "-hls_time", String.valueOf(cadence.segmentSeconds()), "-hls_list_size", String.valueOf(cadence.listSize()),
            // program_date_time: each segment carries its wall-clock start, so a player can tell how far
            // behind the streamer it is (hls.js playingDate). Every reader ignores the tag otherwise.
            "-hls_flags", "delete_segments+independent_segments+temp_file+program_date_time" + (resume != null ? "+append_list" : ""),
            "-hls_segment_filename", dir.resolve("seg%05d.ts").toString(),
            dir.resolve(LivePlaylist.FILE_NAME).toString()));
        return a.toArray(new String[0]);
    }

    /**
     * Whether the stream holds its bitrate through calm pictures too (Kick takes a constant bitrate only).
     * Not when a padded segment would pass the relay's size cap: it would be refused every time, where
     * an unpadded one only is in a busy scene.
     */
    static boolean constantBitrate(int kbps, int segmentSeconds) {
        return (long) kbps * segmentSeconds <= MAX_CONSTANT_SEGMENT_KBIT;
    }

    /** Constant: a floor at the bitrate and a one second buffer. Else only the cap, over two seconds. */
    private static List<String> rateControlArgs(int kbps, boolean constant) {
        if (!constant) return List.of("-bufsize", (kbps * 2) + "k");
        return List.of("-minrate", kbps + "k", "-bufsize", kbps + "k", "-x264-params", CONSTANT_BITRATE_X264_PARAMS);
    }

    /** The video bitrate actually sent: {@code bitrateKbps}, or its save-bandwidth share (never under {@value #MIN_BITRATE_KBPS}). */
    static int effectiveBitrateKbps(int bitrateKbps, boolean saveBandwidth) {
        if (!saveBandwidth) return bitrateKbps;
        return Math.max(MIN_BITRATE_KBPS, (int) Math.round(bitrateKbps * SAVE_BANDWIDTH_BITRATE_FACTOR));
    }

    /** Upload the sound takes: one AAC track, or two with a mic track. */
    public static int audioKbps(boolean micTrack) {
        return micTrack ? 2 * AUDIO_KBPS : AUDIO_KBPS;
    }

    /** The video bitrate this encoder sends, kbit/s. */
    public int videoKbps() {
        return videoKbps;
    }

    /** Seconds of stream this encoder has been fed: where a {@link Resume} after it starts. */
    public double secondsWritten() {
        return framesWritten.get() / (double) fps;
    }

    /** Whether this encoder runs in save-bandwidth mode; a restart keeps the mode it started in. */
    public boolean saveBandwidth() {
        return saveBandwidth;
    }

    /** Whether this encoder was asked for a constant bitrate; a restart keeps it. */
    public boolean constantBitrate() {
        return constantBitrate;
    }

    /** The ffmpeg process, for the {@code [live]} perf line's CPU sample. */
    Process process() {
        return process;
    }

    /** Video frames written to ffmpeg so far: the clock the stream's sound is paced against. */
    public long framesWritten() {
        return framesWritten.get();
    }

    /** True once ffmpeg exited on its own (bad binary, disk full…). The controller stops the stream. */
    public boolean died() {
        return died;
    }

    private void writeLoop() {
        long periodNs = 1_000_000_000L / fps;
        long next = System.nanoTime();
        ByteBuffer last = null;
        try (OutputStream raw = process.getOutputStream(); WritableByteChannel out = Channels.newChannel(raw)) {
            while (running) {
                ByteBuffer fresh = grabber.latest();
                if (fresh != null) {
                    if (last != null) grabber.recycle(last);
                    last = fresh;
                }
                if (last != null) {
                    last.position(0);
                    while (last.hasRemaining()) out.write(last);
                    framesWritten.incrementAndGet();
                    LivePerfStats.encoderWrote(fresh != null);
                }
                next += periodNs;
                long sleep = next - System.nanoTime();
                if (sleep > 0) TimeUnit.NANOSECONDS.sleep(sleep); else next = System.nanoTime();
                if (!process.isAlive()) { died = true; break; }
            }
        } catch (IOException e) {
            if (running) { LOGGER.warn("[DungeonTrain] live encoder pipe closed: {}", e.toString()); died = true; }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            if (last != null) grabber.recycle(last);
        }
    }

    /** How long close() waits for the writer thread to hand its last frame back. */
    private static final long WRITER_JOIN_MS = 1_000;

    /**
     * Stop feeding, let ffmpeg finish the last segment (it writes ENDLIST), then kill it — with the
     * {@link #ASYNC_GRACE_MS} grace, for a teardown off the render thread. Blocks for seconds — never
     * call it on the render or tick thread. Joins the writer last, so the frame it held is back with
     * the grabber before the grabber is closed.
     */
    @Override
    public void close() {
        close(ASYNC_GRACE_MS);
    }

    /**
     * {@link #close()} with {@code graceMs} for ffmpeg to drain its input queue and write the last
     * segment and ENDLIST: a CPU-starved streamer can have many seconds of frames still queued
     * ({@link #INPUT_QUEUE}), so only game shutdown, with its own deadline, uses the short grace.
     */
    public void close(long graceMs) {
        running = false;
        writer.interrupt();
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
            // already closed
        }
        try {
            if (!process.waitFor(Math.max(0, graceMs), TimeUnit.MILLISECONDS)) process.destroyForcibly();
            writer.join(WRITER_JOIN_MS);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
