package games.brennan.dungeontrain.net.relay;

import games.brennan.dungeontrain.net.relay.LiveFeedClient.Result;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.nio.file.NoSuchFileException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveFeedClientRetryTest {

    private static final Result STALE = new Result(0, null, new CompletionException(new IOException("HTTP/1.1 header parser received no bytes")));

    /** Runs the retry with the given replies in order; returns the final result and counts attempts. */
    private static Result run(AtomicInteger attempts, int retries, Result... replies) {
        Queue<Result> q = new ArrayDeque<>(List.of(replies));
        AtomicInteger fresh = new AtomicInteger();
        return LiveFeedClient.withTransportRetry(client -> {
            attempts.incrementAndGet();
            return CompletableFuture.completedFuture(q.isEmpty() ? STALE : q.poll());
        }, retries, null, () -> { fresh.incrementAndGet(); return null; }).join();
    }

    @Test
    void staleConnectionIsRetriedAndSucceeds() {
        AtomicInteger n = new AtomicInteger();
        Result r = run(n, 2, STALE, new Result(200, null, null));
        assertEquals(200, r.status());
        assertEquals(2, n.get());
    }

    @Test
    void retriesStopAfterTheLimit() {
        AtomicInteger n = new AtomicInteger();
        Result r = run(n, 2, STALE, STALE, STALE, new Result(200, null, null));
        assertEquals(0, r.status());
        assertEquals(3, n.get());
    }

    @Test
    void httpStatusIsNeverRetried() {
        AtomicInteger n = new AtomicInteger();
        assertEquals(500, run(n, 2, new Result(500, null, null)).status());
        assertEquals(403, run(n, 2, new Result(403, null, null)).status());
        assertEquals(2, n.get());
    }

    @Test
    void whatCountsAsATransportFailure() {
        assertTrue(LiveFeedClient.isTransportFailure(STALE));
        assertTrue(LiveFeedClient.isTransportFailure(new Result(0, null, new HttpTimeoutException("request timed out"))));
        assertFalse(LiveFeedClient.isTransportFailure(new Result(0, null, new NoSuchFileException("seg00001.ts"))));
        assertFalse(LiveFeedClient.isTransportFailure(new Result(0, null, new IllegalArgumentException("bad uri"))));
        assertFalse(LiveFeedClient.isTransportFailure(new Result(0, null, null)));
        assertFalse(LiveFeedClient.isTransportFailure(new Result(503, null, null)));
    }

    @Test
    void aConnectionThatNeverOpenedIsNotRetried() {
        AtomicInteger n = new AtomicInteger();
        Result unreachable = new Result(0, null, new CompletionException(new java.net.http.HttpConnectTimeoutException("HTTP connect timed out")));
        assertEquals(0, run(n, 2, unreachable, new Result(200, null, null)).status());
        assertEquals(1, n.get());
    }

    @Test
    void cancellingStopsTheRunningAttemptAndAnyMore() {
        List<CompletableFuture<Result>> attempts = new java.util.ArrayList<>();
        CompletableFuture<Result> call = LiveFeedClient.withTransportRetry(client -> {
            CompletableFuture<Result> f = new CompletableFuture<>();
            attempts.add(f);
            return f;
        }, 2, null, () -> null);
        attempts.get(0).complete(STALE);
        assertEquals(2, attempts.size());
        call.cancel(true);
        assertTrue(attempts.get(1).isCancelled());
        assertEquals(2, attempts.size());
    }

    @Test
    void cancellingAnUploadDropsItsConnection() throws Exception {
        try (java.net.ServerSocket server = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))) {
            java.nio.file.Path file = java.nio.file.Files.createTempFile("seg", ".ts");
            try {
                java.nio.file.Files.write(file, new byte[8 << 20]); // more than the socket buffers take
                CompletableFuture<Result> call = LiveFeedClient.upload(new LiveFeedClient.SignedPut(
                    "http://127.0.0.1:" + server.getLocalPort() + "/files/a/seg00000.ts", java.util.Map.of(), 0), file);
                server.setSoTimeout(10_000);
                try (java.net.Socket s = server.accept()) {
                    s.setSoTimeout(10_000);
                    assertTrue(s.getInputStream().read() >= 0);
                    call.cancel(true);
                    long got = 0;
                    byte[] buf = new byte[64 << 10];
                    try {
                        for (int r; (r = s.getInputStream().read(buf)) >= 0; ) got += r;
                    } catch (java.net.SocketTimeoutException stillOpen) {
                        throw new AssertionError("the upload is still going", stillOpen);
                    } catch (IOException reset) {
                        // a reset is an end too
                    }
                    assertTrue(got < 8 << 20, "sent it all: " + got);
                }
                server.setSoTimeout(500);
                org.junit.jupiter.api.Assertions.assertThrows(java.net.SocketTimeoutException.class, server::accept, "no second try");
            } finally {
                java.nio.file.Files.deleteIfExists(file);
            }
        }
    }
}
