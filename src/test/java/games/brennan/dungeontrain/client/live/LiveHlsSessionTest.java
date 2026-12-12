package games.brennan.dungeontrain.client.live;

import org.junit.jupiter.api.Test;

import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LiveHlsSessionTest {

    @Test
    void aCleanExitAfterFramesOnAnEndlistPlaylistIsTheEndOfTheStream() {
        assertTrue(LiveHlsSession.reachedEnd(0, 120, false, true), "ffmpeg played the playlist to its ENDLIST");
    }

    @Test
    void aCleanExitOnAVanishedPlaylistIsRetried() {
        // ffmpeg exits 0 after a live playlist starts answering 404: the stream vanished, it did not end.
        assertFalse(LiveHlsSession.reachedEnd(0, 120, false, false));
    }

    @Test
    void errorsAndEmptyRunsAreRetried() {
        assertFalse(LiveHlsSession.reachedEnd(8, 120, false, true), "a 404 or network drop exits non-zero");
        assertFalse(LiveHlsSession.reachedEnd(0, 0, false, true), "nothing decoded: try again");
    }

    @Test
    void aReplayLoopNeverEnds() {
        assertFalse(LiveHlsSession.reachedEnd(0, 120, true, true));
    }

    @Test
    void onlyAPresentPlaylistWithEndlistMeansEnded() {
        String live = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10.0,\nseg00041.ts\n";
        assertTrue(LiveHlsSession.isEndlist(200, live + "#EXT-X-ENDLIST\n"));
        assertFalse(LiveHlsSession.isEndlist(200, live), "still live, just between segments");
        assertFalse(LiveHlsSession.isEndlist(404, null), "deleted, expired or never uploaded");
        assertFalse(LiveHlsSession.isEndlist(403, "#EXT-X-ENDLIST"), "an error page is not a playlist");
    }

    @Test
    void aLiveRunWithNoFrameForTheStallWindowIsStalled() {
        long last = 1_000_000L;
        assertFalse(LiveHlsSession.stalled(last, last + LiveHlsSession.STALL_MS - 1, false, 300),
            "waiting on the next segment is normal");
        assertTrue(LiveHlsSession.stalled(last, last + LiveHlsSession.STALL_MS, false, 300));
        assertTrue(LiveHlsSession.stalled(last, last + 120_000, false, 300));
    }

    @Test
    void noFrameYetOrAReplayIsNeverStalled() {
        long last = 1_000_000L;
        assertFalse(LiveHlsSession.stalled(last, last + 120_000, false, 0), "the waiting pattern is already up");
        assertFalse(LiveHlsSession.stalled(last, last + 120_000, true, 300), "a replay loops a finished segment");
    }

    @Test
    void theStallWindowCoversMoreThanOneSegment() {
        assertTrue(LiveHlsSession.STALL_MS >= 2 * 10_000L, "a viewer buffers up to one 10 s segment legitimately");
        assertTrue(LiveHlsSession.AUDIO_FRESH_MS >= 10_000L,
            "a wait for the next segment never ends the speaker (the ring plays silence through it)");
    }

    @Test
    void aSessionKeepsTheSourceAsItsIdentityWhileDecodingARendition() {
        LiveHlsSession s = new LiveHlsSession("https://x/main/s1/live.m3u8", "https://x/main/s1/r320/live.m3u8", 320, 180, false);
        try {
            assertEquals("https://x/main/s1/live.m3u8", s.playlistUrl(), "what status, playedToEnd and the own-broadcast check compare");
            assertEquals("https://x/main/s1/r320/live.m3u8", s.mediaUrl(), "what ffmpeg reads");
            LiveHlsSession plain = new LiveHlsSession("https://x/main/s1/live.m3u8", 640, 360, false);
            assertEquals(plain.playlistUrl(), plain.mediaUrl(), "without a rendition the two are one");
            plain.close();
        } finally {
            s.close();
        }
    }

    @Test
    void ffmpegPipesRgbaSoFramesNeedNoConversion() {
        List<String> live = List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true));
        assertTrue(live.contains("rgba"), "live frames arrive as RGBA");
        assertFalse(live.contains("rgb24"));
        assertTrue(String.join(" ", live).contains("-live_start_index -1"), "join at the newest segment");

        List<String> replay = List.of(LiveHlsSession.args("https://x/seg.ts", 640, 360, true, true));
        assertTrue(replay.contains("rgba"));
        assertFalse(String.join(" ", replay).contains("rgb24"), "the replay filter ends in rgba too");
    }

    @Test
    void liveRunsReconnectButNeverAsAStreamedInput() {
        for (boolean catchup : new boolean[] {true, false}) {
            for (int[] ports : new int[][] {{0, 0}, {41234, 0}, {41234, 41235}}) {
                String live = String.join(" ",
                    LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, catchup, ports[0], ports[1]));
                assertTrue(live.contains("-reconnect 1 "), "a dropped connection still reconnects: " + live);
                assertTrue(live.contains("-reconnect_delay_max 5"), live);
                // FFmpeg 9.1 loops forever on a chunked playlist with this flag and decodes nothing.
                assertFalse(live.contains("-reconnect_streamed"), live);
            }
        }
        String replay = String.join(" ", LiveHlsSession.args("https://x/seg.ts", 640, 360, true, true));
        assertFalse(replay.contains("-reconnect"), "a replay loops its own segment: " + replay);
    }

    @Test
    void withSoundTheFirstAudioTrackGoesToTheLoopbackPortAsMonoPcm() {
        for (boolean replay : new boolean[] {false, true}) {
            List<String> a = List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, replay, true, 41234));
            String s = String.join(" ", a);
            assertFalse(a.contains("-an"), "sound is decoded: " + s);
            assertTrue(s.contains("-map 0:a:0 -vn -ac 1 -ar 24000 -f s16le tcp://127.0.0.1:41234 -map 0:v:0"),
                "track 0 named, never ffmpeg's pick (a mic stream's game + mic mix): " + s);
            assertTrue(a.indexOf("-map") > a.indexOf("-i"), "output options follow the input");
            assertTrue(s.contains("-thread_type slice") && a.indexOf("-thread_type") < a.indexOf("-i"),
                "slice-threaded decode, so the picture is not held back behind the sound: " + s);
            assertEquals(List.of("-f", "image2pipe", "-c:v", "pam", "-pix_fmt", "rgba", "-"), a.subList(a.size() - 7, a.size()),
                "the picture output is unchanged and last");
        }
    }

    @Test
    void withAMicPortTheSecondTrackGoesToItsOwnPortForTheLevelMeter() {
        List<String> a = List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true, 41234, 41235));
        String s = String.join(" ", a);
        assertTrue(s.contains("-map 0:a:0 -vn -ac 1 -ar 24000 -f s16le tcp://127.0.0.1:41234 "
            + "-map 0:a:1 -vn -ac 1 -ar 24000 -f s16le tcp://127.0.0.1:41235 -map 0:v:0"),
            "the sound first, the game-only track second, the picture last: " + s);
        assertEquals(a, List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true, 41234, 41235)));
        assertFalse(String.join(" ", LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true, 41234, 0)).contains("0:a:1"),
            "no mic port, no second output");
        assertTrue(List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true, 0, 41235)).contains("-an"),
            "no sound port: nothing, mic port or not");
    }

    @Test
    void aStreamWithNoMicTrackIsRecognisedFromFfmpegsError() {
        assertTrue(LiveHlsSession.micTrackMissing("Failed to set value '0:a:1' for option 'map': Invalid argument"));
        assertTrue(LiveHlsSession.micTrackMissing("Stream map '0:a:1' matches no streams."));
        assertFalse(LiveHlsSession.micTrackMissing("Stream map '0:a:0' matches no streams."));
        assertFalse(LiveHlsSession.micTrackMissing("Stream map '' matches no streams."), "unnamed: the next line says which");
    }

    @Test
    void withoutSoundTheRunStaysPictureOnly() {
        assertTrue(List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true, 0)).contains("-an"));
        assertTrue(List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true)).contains("-an"));
        assertTrue(List.of(LiveHlsSession.localArgs("/tmp/clip.mp4", 640, 360)).contains("-an"), "the death clip loops silent");
    }

    @Test
    void aStreamWithNoAudioTrackIsRecognisedFromFfmpegsError() {
        assertTrue(LiveHlsSession.audioMissing("Stream map '0:a:0' matches no streams."));
        // ffmpeg 8: the map is unnamed in the first line and named in the second.
        assertTrue(LiveHlsSession.audioMissing("Stream map '' matches no streams."));
        assertTrue(LiveHlsSession.audioMissing("Failed to set value '0:a:0' for option 'map': Invalid argument"));
        assertFalse(LiveHlsSession.audioMissing("Connection timed out"));
        assertTrue(LiveHlsSession.audioOutputFailed("Error opening output tcp://127.0.0.1:54544: Connection refused"),
            "a sound output that will not open falls back to the picture alone");
        assertFalse(LiveHlsSession.audioOutputFailed("Error opening input https://x/live.m3u8"));
        assertFalse(LiveHlsSession.audioMissing("Stream map '0:v:0' matches no streams."));
    }

    private static String joined(String url, boolean replay, boolean catchup) {
        return String.join(" ", LiveHlsSession.args(url, 640, 360, replay, catchup));
    }

    @Test
    void ffmpegMaySpeakOnlyHttpsUnlessThePlaylistItselfIsPlainHttp() {
        assertTrue(joined("https://x/live.m3u8", false, true).contains("-protocol_whitelist https,tls,tcp "));
        assertTrue(joined("https://x/seg00001.ts", true, true).contains("-protocol_whitelist https,tls,tcp "), "the replay too");
        assertTrue(joined("http://127.0.0.1:3412/live.m3u8", false, true).contains("-protocol_whitelist http,https,tls,tcp "),
            "a local relay's stand-in bucket");
    }

    @Test
    void everyReadTimesOut() {
        assertTrue(joined("https://x/live.m3u8", false, true).contains("-rw_timeout " + LiveHlsSession.RW_TIMEOUT_US + " "));
        assertTrue(joined("https://x/seg00001.ts", true, false).contains("-rw_timeout "));
        assertEquals(15_000_000L, LiveHlsSession.RW_TIMEOUT_US, "microseconds");
    }

    @Test
    void aLiveRunPacesWithCatchUpWhenFfmpegCanElseRe() {
        List<String> live = List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true));
        assertFalse(live.contains("-re"), "-re never catches up after a stall");
        assertTrue(String.join(" ", live).contains("-readrate 1 -readrate_catchup 2"));
        // The options precede the input they apply to.
        assertTrue(live.indexOf("-readrate") < live.indexOf("-i"));

        List<String> old = List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, false));
        assertTrue(old.contains("-re"), "an ffmpeg before 7.1 has no -readrate_catchup");
        assertFalse(old.contains("-readrate_catchup"));
    }

    @Test
    void theReplayLoopKeepsRe() {
        List<String> replay = List.of(LiveHlsSession.args("https://x/seg00004.ts", 640, 360, true, true));
        assertTrue(replay.contains("-re"), "-stream_loop would spin through the clip without it");
        assertTrue(replay.indexOf("-re") < replay.indexOf("-i"));
        assertTrue(String.join(" ", replay).contains("-stream_loop -1"));
        assertFalse(replay.contains("-readrate_catchup"));
    }

    @Test
    void aPlaylistOfOurOwnSegmentsIsSafe() {
        String encoder = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n#EXT-X-MEDIA-SEQUENCE:40\n"
            + "#EXTINF:10.000000,\nseg00040.ts\n#EXTINF:10.000000,\nseg00041.ts\n";
        assertTrue(LiveHlsSession.safePlaylist(encoder));
        assertTrue(LiveHlsSession.safePlaylist(encoder + "#EXT-X-ENDLIST\n"));
        assertTrue(LiveHlsSession.safePlaylist(encoder.replace("\n", "\r\n")), "CRLF");
        assertTrue(LiveHlsSession.safePlaylist("#EXTM3U\n#EXT-X-TARGETDURATION:10\n"), "no segment yet");
    }

    @Test
    void aPlaylistPointingAnywhereElseIsRefused() {
        String head = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10.0,\n";
        assertFalse(LiveHlsSession.safePlaylist(head + "https://evil.example/seg00001.ts\n"), "an absolute URL");
        assertFalse(LiveHlsSession.safePlaylist(head + "http://127.0.0.1:8080/seg00001.ts\n"));
        assertFalse(LiveHlsSession.safePlaylist(head + "//evil.example/seg00001.ts\n"), "scheme-relative");
        assertFalse(LiveHlsSession.safePlaylist(head + "../other/seg00001.ts\n"), "a path");
        assertFalse(LiveHlsSession.safePlaylist(head + "seg1.ts\n"), "another name");
        assertFalse(LiveHlsSession.safePlaylist(head + "seg00001.ts?x=1\n"));
        assertFalse(LiveHlsSession.safePlaylist(head + "file:///etc/passwd\n"));
        assertFalse(LiveHlsSession.safePlaylist("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"https://evil.example/k\"\n"
            + "#EXTINF:10.0,\nseg00001.ts\n"), "a key fetched from elsewhere");
        assertFalse(LiveHlsSession.safePlaylist("#EXTM3U\n#EXT-X-MAP:uri=\"init.mp4\"\n"), "a map");
        assertFalse(LiveHlsSession.safePlaylist("<html>not a playlist</html>"));
        assertFalse(LiveHlsSession.safePlaylist(null));
    }

    @Test
    void aFullFrameIsReadyToCopyFromItsStart() throws Exception {
        // publish() copies from MemoryUtil.memAddress(frame), which is the address plus the position: a
        // buffer left at its end would copy from one past the frame (a SIGBUS in the dev client).
        byte[] two = {1, 2, 3, 4, 5, 6, 7, 8};
        java.nio.ByteBuffer frame = java.nio.ByteBuffer.allocateDirect(4);
        java.nio.channels.ReadableByteChannel ch = java.nio.channels.Channels.newChannel(new java.io.ByteArrayInputStream(two));
        assertTrue(LiveHlsSession.readFully(ch, frame));
        assertEquals(0, frame.position());
        assertEquals(1, frame.get(0));
        assertTrue(LiveHlsSession.readFully(ch, frame), "the next frame overwrites from the start");
        assertEquals(0, frame.position());
        assertEquals(5, frame.get(0));
        assertFalse(LiveHlsSession.readFully(ch, frame), "end of stream");
    }

    @Test
    void closeDuringTheRetryBackoffDoesNotWaitItOut() throws Exception {
        // An "ffmpeg" that fails at once, like a 404 before the first segment: the reader then sleeps 2 s.
        Path fails = Path.of("/usr/bin/false");
        assumeTrue(Files.isExecutable(fails), "needs /usr/bin/false");
        LiveHlsSession session = new LiveHlsSession("http://127.0.0.1:9/live.m3u8", 16, 9);
        session.touch(new FFmpeg(fails, fails));
        Thread.sleep(500);
        assertTrue(session.decoding(), "the reader is in its backoff");

        long start = System.nanoTime();
        session.close();
        long closeMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(closeMs < 100, "close() runs on the render thread; took " + closeMs + " ms");

        for (int i = 0; i < 50 && session.decoding(); i++) Thread.sleep(10);
        assertFalse(session.decoding(), "the interrupt ends the reader instead of leaving it asleep");
    }

    @Test
    void everyDecoderKeepsTheStreamsShapeAndSendsItsSize() {
        String cover = "scale=640:360:force_original_aspect_ratio=increase";
        assertEquals(cover, LiveHlsSession.cover(640, 360));
        List<String> live = List.of(LiveHlsSession.args("https://x/live.m3u8", 640, 360, false, true));
        assertEquals(cover, live.get(live.indexOf("-vf") + 1), "scaled in its own shape, not stretched or cropped: " + live);
        List<String> replay = List.of(LiveHlsSession.args("https://x/seg.ts", 640, 360, true, true));
        assertTrue(replay.get(replay.indexOf("-vf") + 1).startsWith(cover + ","), "replay too: " + replay);
        List<String> local = List.of(LiveHlsSession.localArgs("/tmp/clip.mp4", 640, 360));
        assertEquals(cover, local.get(local.indexOf("-vf") + 1), "the local loop too: " + local);
        for (List<String> a : List.of(live, replay, local)) {
            assertEquals(List.of("-f", "image2pipe", "-c:v", "pam", "-pix_fmt", "rgba", "-"), a.subList(a.size() - 7, a.size()),
                "PAM frames carry their own size: " + a);
        }
    }

    @Test
    void aTvCropsTheCentreOfATallerOrWiderFrame() {
        // A 4:3 frame (640×480) on a 16:9 screen (640×360): 60 rows off the top and bottom.
        assertArrayEquals(new int[] {0, 60, 0, 0, 640, 360}, LiveHlsSession.centreOffsets(640, 480, 640, 360));
        // A 21:9 frame (840×360): 100 columns off each side.
        assertArrayEquals(new int[] {100, 0, 0, 0, 640, 360}, LiveHlsSession.centreOffsets(840, 360, 640, 360));
        // A smaller frame sits centred.
        assertArrayEquals(new int[] {0, 0, 10, 0, 620, 360}, LiveHlsSession.centreOffsets(620, 360, 640, 360));
    }
}
