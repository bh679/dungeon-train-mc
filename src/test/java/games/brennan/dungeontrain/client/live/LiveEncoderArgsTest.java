package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveEncoderArgsTest {

    @Test
    void twoSecondKeyframesAndSessionScopedOutputs() {
        List<String> a = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, Path.of("/tmp/live/abc")));
        int g = a.indexOf("-g");
        assertEquals("40", a.get(g + 1), "GOP = fps * 2 s: Twitch needs a keyframe every <= 4 s on a copied stream");
        assertEquals("40", a.get(a.indexOf("-keyint_min") + 1));
        assertEquals("expr:gte(t,n_forced*2)", a.get(a.indexOf("-force_key_frames") + 1));
        assertEquals("10", a.get(a.indexOf("-hls_time") + 1), "segments stay 10 s (a multiple of the keyframe cadence)");
        assertEquals("1280x720", a.get(a.indexOf("-s") + 1));
        assertTrue(a.contains("vflip"), "GL frames are bottom-up");
        assertTrue(a.get(a.size() - 1).endsWith("abc/live.m3u8"));
        assertTrue(a.get(a.indexOf("-hls_segment_filename") + 1).endsWith("abc/seg%05d.ts"));
        assertTrue(a.get(a.indexOf("-hls_flags") + 1).contains("temp_file"), "the playlist must only ever name finished segments");
        int t = a.indexOf("-threads");
        assertEquals("2", a.get(t + 1), "libx264's default thread army competes with the game for cores");
        assertTrue(t > a.indexOf("-i"), "-threads must be an output (encoder) option, not an input one");
        assertFalse(a.contains("-c:a"), "no port, no sound: the stream stays video-only");
        assertFalse(a.contains("tcp://127.0.0.1:0"));
    }

    @Test
    void theWindowHoldsAMinuteWhateverTheSegmentLength() {
        List<String> ten = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, Path.of("/tmp/live/abc")));
        assertEquals("6", ten.get(ten.indexOf("-hls_list_size") + 1));
        Path dir = Path.of("/tmp/live/abc");
        List<String> quick = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, LiveEncoder.Cadence.of(2), dir, 0, false));
        assertEquals("2", quick.get(quick.indexOf("-hls_time") + 1), "Quicker Streams: 2 s segments");
        assertEquals("30", quick.get(quick.indexOf("-hls_list_size") + 1), "30 x 2 s keeps the ~60 s window the Twitch pushers read");
        assertEquals("40", quick.get(quick.indexOf("-g") + 1), "still a keyframe every 2 s: one per segment");
        assertEquals(6, LiveEncoder.listSizeFor(10));
        assertEquals(30, LiveEncoder.listSizeFor(2));
        assertEquals(20, LiveEncoder.listSizeFor(3));
        assertEquals(6, LiveEncoder.listSizeFor(30), "never below 6");
        assertTrue(ten.get(ten.indexOf("-hls_flags") + 1).contains("program_date_time"),
            "each segment carries its wall-clock start, so players can tell how far behind they are");
    }

    @Test
    void keyframesFollowTheClaimedCadence() {
        Path dir = Path.of("/tmp/live/abc");
        List<String> three = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, LiveEncoder.Cadence.of(3, 20, 3), dir, 0, false));
        assertEquals("3", three.get(three.indexOf("-hls_time") + 1));
        assertEquals("20", three.get(three.indexOf("-hls_list_size") + 1));
        assertEquals("60", three.get(three.indexOf("-g") + 1), "3 s keyframes at 20 fps: one per 3 s segment");
        assertEquals("60", three.get(three.indexOf("-keyint_min") + 1));
        assertEquals("expr:gte(t,n_forced*3)", three.get(three.indexOf("-force_key_frames") + 1));
        // Unset: 3 s segments cannot open on a 2 s grid, so they get 3 s keyframes by themselves.
        assertEquals(new LiveEncoder.Cadence(3, 20, 3), LiveEncoder.Cadence.of(3));
        assertEquals(new LiveEncoder.Cadence(10, 6, 2), LiveEncoder.Cadence.of(10));
        assertEquals(new LiveEncoder.Cadence(10, 6, 1), LiveEncoder.Cadence.of(10, 0, 1), "the relay may ask for 1 s");
        assertEquals(2, LiveEncoder.keyframeFor(10, 3), "3 does not divide 10: the default");
        assertEquals(2, LiveEncoder.keyframeFor(10, 5), "over Twitch's 4 s: the default");
        assertEquals(4, LiveEncoder.keyframeFor(4, 4));
        assertEquals(1, LiveEncoder.keyframeFor(5, 0));
        assertEquals(1, LiveEncoder.keyframeFor(3, 1));
    }

    @Test
    void soundIsASecondInputAndThePictureIsUnchanged() {
        Path dir = Path.of("/tmp/live/abc");
        List<String> video = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, dir));
        List<String> a = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, dir, 51234));
        int sound = a.indexOf("tcp://127.0.0.1:51234");
        assertTrue(sound > 0, "ffmpeg reads the sound from the loopback port");
        assertEquals(List.of("-f", "s16le", "-ar", "48000", "-ac", "2", "-i"), a.subList(sound - 7, sound));
        assertFalse(a.contains("-itsoffset"), "the mpegts muxer swallows it; LiveAudioPump delays the sound itself");
        assertTrue(a.indexOf("-i") < sound, "the picture stays input 0 (stdin)");
        assertEquals("0:v:0", a.get(a.indexOf("-map") + 1));
        assertEquals("1:a:0", a.get(a.lastIndexOf("-map") + 1));
        assertEquals("aac", a.get(a.indexOf("-c:a") + 1));
        assertEquals("96k", a.get(a.indexOf("-b:a") + 1));
        assertTrue(a.indexOf("-c:a") < a.indexOf("hls"), "audio codec options belong to the HLS output");
        // Twitch copies the video: everything from -vf to the playlist is what it was without sound,
        // apart from the one audio-codec block.
        List<String> tail = new java.util.ArrayList<>(a.subList(a.indexOf("-vf"), a.size()));
        int codec = tail.indexOf("-c:a");
        assertEquals(List.of("-c:a", "aac", "-b:a", "96k", "-ar", "48000", "-ac", "2"), tail.subList(codec, codec + 8));
        tail.subList(codec, codec + 8).clear();
        assertEquals(video.subList(video.indexOf("-vf"), video.size()), tail);
    }

    @Test
    void saveBandwidthCompressesHarderButKeepsKeyframesAndSegments() {
        Path dir = Path.of("/tmp/live/abc");
        List<String> off = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 0, false));
        List<String> a = Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 0, true));
        assertEquals(Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, dir)), off, "off is today's encoder");
        assertEquals("medium", a.get(a.indexOf("-preset") + 1));
        assertFalse(a.contains("-tune"), "no zerolatency: B-frames and lookahead are most of the saving");
        assertEquals("4", a.get(a.indexOf("-threads") + 1));
        assertEquals("1375k", a.get(a.indexOf("-b:v") + 1), "55% of the configured bitrate");
        assertEquals("1375k", a.get(a.indexOf("-maxrate") + 1));
        assertConstantBitrate(a, "1375k");
        for (String opt : List.of("-g", "-keyint_min", "-sc_threshold", "-force_key_frames", "-hls_time", "-hls_flags",
                "-hls_segment_filename", "-pix_fmt", "-c:v")) {
            assertEquals(off.get(off.lastIndexOf(opt) + 1), a.get(a.lastIndexOf(opt) + 1),
                    opt + " unchanged: Twitch copies the video and viewers join on segment boundaries");
        }
        assertEquals(off.get(off.size() - 1), a.get(a.size() - 1));
    }

    private static void assertConstantBitrate(List<String> a, String rate) {
        for (String opt : List.of("-b:v", "-minrate", "-maxrate", "-bufsize")) {
            assertEquals(rate, a.get(a.indexOf(opt) + 1), opt);
        }
        int x264 = a.indexOf("-x264-params");
        assertEquals("nal-hrd=cbr:force-cfr=1", a.get(x264 + 1), "without it x264 never pads a calm picture");
        assertTrue(x264 > a.lastIndexOf("-i"), "an encoder option, not an input one");
    }

    @Test
    void theBitrateIsHeldConstant() {
        Path dir = Path.of("/tmp/live/abc");
        assertConstantBitrate(Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, dir)), "2500k");
        assertConstantBitrate(Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 1550, LiveEncoder.Cadence.of(10), dir, 0, false,
            new LiveEncoder.Resume(123.45))), "1550k");
        assertConstantBitrate(Arrays.asList(LiveEncoder.encodeArgs(1920, 1080, 20, 5500, LiveEncoder.Cadence.of(10), dir, 4242, true, false, null)), "5500k");
    }

    @Test
    void switchedOffTheBitrateIsOnlyCapped() {
        Path dir = Path.of("/tmp/live/abc");
        for (boolean save : new boolean[] {false, true}) {
            List<String> a = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 0, false, save, null, true, false));
            assertFalse(a.contains("-minrate"));
            assertFalse(a.contains("-x264-params"));
            assertEquals("2500k", a.get(a.indexOf("-maxrate") + 1));
            assertEquals("5000k", a.get(a.indexOf("-bufsize") + 1));
        }
    }

    @Test
    void aSegmentTooBigForTheRelayIsNotPadded() {
        assertTrue(LiveEncoder.constantBitrate(6000, 10));
        assertFalse(LiveEncoder.constantBitrate(6001, 10));
        assertTrue(LiveEncoder.constantBitrate(8000, 3), "Quicker Streams' short segments always fit");
        List<String> a = Arrays.asList(LiveEncoder.args(1920, 1080, 20, 8000, 10, Path.of("/tmp/live/abc")));
        assertFalse(a.contains("-minrate"));
        assertFalse(a.contains("-x264-params"));
        assertEquals("8000k", a.get(a.indexOf("-maxrate") + 1), "still capped");
        assertEquals("16000k", a.get(a.indexOf("-bufsize") + 1));
    }

    @Test
    void saveBandwidthBitrateHasAFloor() {
        assertEquals(2500, LiveEncoder.effectiveBitrateKbps(2500, false));
        assertEquals(1375, LiveEncoder.effectiveBitrateKbps(2500, true));
        assertEquals(500, LiveEncoder.effectiveBitrateKbps(600, true));
        assertEquals(4400, LiveEncoder.effectiveBitrateKbps(8000, true));
    }

    @Test
    void aResumeAppendsToThePlaylistOnTheSameClock() {
        Path dir = Path.of("/tmp/live/abc");
        List<String> fresh = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 1550, LiveEncoder.Cadence.of(10), dir, 0, false, null));
        List<String> resumed = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 1550, LiveEncoder.Cadence.of(10), dir, 0, false,
            new LiveEncoder.Resume(123.45)));
        assertTrue(fresh.contains("1550k"), "the bitrate is sent as given");
        assertFalse(fresh.contains("-output_ts_offset"));
        assertFalse(String.join(" ", fresh).contains("append_list"));
        int offset = resumed.indexOf("-output_ts_offset");
        assertTrue(offset > 0 && offset < resumed.lastIndexOf("-f"), "an output option, before the muxer");
        assertEquals("123.450", resumed.get(offset + 1));
        assertTrue(resumed.get(resumed.indexOf("-hls_flags") + 1).endsWith("+append_list"));
        assertEquals(fresh.get(fresh.indexOf("-g") + 1), resumed.get(resumed.indexOf("-g") + 1), "keyframes unchanged");
    }

    @Test
    void theOldEntryPointStillAppliesSaveBandwidth() {
        Path dir = Path.of("/tmp/live/abc");
        assertEquals(Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, LiveEncoder.effectiveBitrateKbps(2500, true),
                LiveEncoder.Cadence.of(10), dir, 0, true, null)),
            Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 0, true)));
    }

    @Test
    void aMicTrackReadsFourChannelsAndWritesTwoAacTracksMixFirst() {
        Path dir = Path.of("/tmp/live/abc");
        List<String> one = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 51234, false, null));
        assertEquals(one, Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 51234, false, false, null)),
            "no mic track: exactly today's one-track arguments");
        assertEquals("2", one.get(one.indexOf("-ac") + 1));
        assertFalse(one.contains("-filter:a:0"));

        List<String> a = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 51234, true, false, null));
        assertEquals("4", a.get(a.indexOf("-ac") + 1), "the pump's four-channel frame");
        assertEquals(2, a.stream().filter("1:a:0"::equals).count(), "the sound input mapped twice: two tracks");
        assertEquals("pan=stereo|c0=c0|c1=c1", a.get(a.indexOf("-filter:a:0") + 1), "track 0 = game + mic");
        assertEquals("pan=stereo|c0=c2|c1=c3", a.get(a.indexOf("-filter:a:1") + 1), "track 1 = game only");
        assertEquals("96k", a.get(a.indexOf("-b:a") + 1), "each track at the one-track rate");
        assertEquals("2", a.get(a.lastIndexOf("-ac") + 1), "both tracks stereo");
        assertTrue(a.contains("vflip"), "the picture's own filter is untouched");
        assertFalse(a.contains("-filter_complex"));

        List<String> silent = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, LiveEncoder.Cadence.of(10), dir, 0, true, false, null));
        assertEquals(Arrays.asList(LiveEncoder.args(1280, 720, 20, 2500, 10, dir)), silent, "a mic track needs the sound input");
        assertEquals(192, LiveEncoder.audioKbps(true));
        assertEquals(96, LiveEncoder.audioKbps(false));
    }

    @Test
    void ffmpegNineGetsNoInputQueueButKeepsItsSound() {
        Path dir = Path.of("/tmp/live/abc");
        LiveEncoder.Cadence c = LiveEncoder.Cadence.of(3);
        List<String> queued = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, c, dir, 4242, true, false, null, true));
        List<String> bare = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, c, dir, 4242, true, false, null, false));
        assertEquals(queued, Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, c, dir, 4242, true, false, null)),
            "the old overload keeps the old arguments: FFmpeg up to 8 sees no change");
        assertEquals(2, queued.stream().filter("-thread_queue_size"::equals).count(), "one queue per input where FFmpeg takes it");
        assertFalse(bare.contains("-thread_queue_size"), "FFmpeg 9 makes it output-only and exits on it as an input option");
        assertTrue(bare.contains("tcp://127.0.0.1:4242"), "the sound input stays");
        assertTrue(bare.contains("-c:a"), "and it is still encoded as AAC");
        assertEquals(2, bare.stream().filter("1:a:0"::equals).count(), "mic track layout unchanged");
        List<String> expected = queued.stream().toList();
        List<String> stripped = new java.util.ArrayList<>(expected);
        for (int k = stripped.indexOf("-thread_queue_size"); k >= 0; k = stripped.indexOf("-thread_queue_size")) {
            stripped.remove(k + 1);
            stripped.remove(k);
        }
        assertEquals(stripped, bare, "the queue pairs are the only difference");
        List<String> silent = Arrays.asList(LiveEncoder.encodeArgs(1280, 720, 20, 2500, c, dir, 0, false, false, null, true));
        assertFalse(silent.contains("-thread_queue_size"), "no sound, one input: never a queue");
    }

    @Test
    void theInputQueueProbeIsOneQuietThrowawayRun() {
        List<String> a = Arrays.asList(FfmpegSupport.inputQueueProbeArgs());
        assertTrue(a.indexOf("-thread_queue_size") < a.indexOf("-i"), "asks about the option exactly where the encoders use it");
        assertEquals("null", a.get(a.size() - 2));
        assertEquals("-", a.get(a.size() - 1));
        assertTrue(a.contains("-nostdin"));
    }
}
