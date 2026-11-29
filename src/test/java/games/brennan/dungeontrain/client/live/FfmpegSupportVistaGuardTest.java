package games.brennan.dungeontrain.client.live;

import net.mehvahdjukaar.vista.client.web.ffmpeg.FFmpeg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Vista whose ffmpeg seam no longer links (5.6.6 removed getFFmpegFuture) must leave the Live Feed off, never crash. */
class FfmpegSupportVistaGuardTest {

    @AfterEach
    void reset() {
        FfmpegSupport.resetVistaSeams();
    }

    @Test
    void missingVistaMethodReadsAsOff() {
        AtomicInteger calls = new AtomicInteger();
        FfmpegSupport.futureSource = () -> {
            calls.incrementAndGet();
            throw new NoSuchMethodError("VistaModClient.getFFmpegFuture()");
        };
        assertEquals(FfmpegSupport.State.OFF, FfmpegSupport.state());
        assertNull(FfmpegSupport.get());
        FfmpegSupport.watch();
        assertTrue(FfmpegSupport.whenReady().isCompletedExceptionally());
        assertEquals(1, calls.get(), "a seam that failed to link is not asked again");
    }

    @Test
    void missingProgressMethodReadsAsUnknown() {
        FfmpegSupport.vistaProgressSource = () -> {
            throw new NoSuchMethodError("VistaModClient.getFFmpegDownloadProgress()");
        };
        assertEquals(-1, FfmpegSupport.downloadProgress());
    }

    @Test
    void pendingFutureIsDownloadingAndGetNeverBlocks() {
        CompletableFuture<FFmpeg> pending = new CompletableFuture<>();
        FfmpegSupport.futureSource = () -> pending;
        assertEquals(FfmpegSupport.State.DOWNLOADING, FfmpegSupport.state());
        assertNull(FfmpegSupport.get());
    }

    @Test
    void noFutureIsOff() {
        FfmpegSupport.futureSource = () -> null;
        assertEquals(FfmpegSupport.State.OFF, FfmpegSupport.state());
    }
}
