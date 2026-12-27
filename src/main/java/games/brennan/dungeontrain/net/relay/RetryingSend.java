package games.brennan.dungeontrain.net.relay;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Sends a relay request again after a failure, a 429 or a 5xx, waiting before each retry. Only for requests
 * the relay takes twice without harm (a claim that carries the same nonce or claim id every time).
 */
final class RetryingSend {

    private RetryingSend() {}

    /**
     * Run {@code attempt} until it gets an answer worth keeping or {@code delays} (the wait before each retry)
     * run out. The future completes once, off-thread, with the last answer or the last error, unwrapped.
     *
     * @param attempt   sends the request once. A {@link RuntimeException} from it (thrown or in its future)
     *                  means the request could not be built, so it is final
     * @param alsoRetry an answer that is worth another try whatever its status; must not throw
     */
    static CompletableFuture<HttpResponse<String>> send(Supplier<CompletableFuture<HttpResponse<String>>> attempt,
                                                        Predicate<HttpResponse<String>> alsoRetry, List<Duration> delays) {
        CompletableFuture<HttpResponse<String>> result = new CompletableFuture<>();
        run(attempt, alsoRetry, delays, 0, result);
        return result;
    }

    private static void run(Supplier<CompletableFuture<HttpResponse<String>>> attempt,
                            Predicate<HttpResponse<String>> alsoRetry, List<Duration> delays, int retries,
                            CompletableFuture<HttpResponse<String>> result) {
        CompletableFuture<HttpResponse<String>> sent;
        try {
            sent = attempt.get();
        } catch (RuntimeException e) {
            result.completeExceptionally(e);
            return;
        }
        sent.whenComplete((resp, err) -> {
            Throwable cause = RelayConnection.unwrap(err);
            boolean retryable = cause != null ? !(cause instanceof RuntimeException)
                : resp.statusCode() == 429 || resp.statusCode() >= 500 || alsoRetry.test(resp);
            if (retryable && retries < delays.size()) {
                CompletableFuture.delayedExecutor(delays.get(retries).toMillis(), TimeUnit.MILLISECONDS)
                    .execute(() -> run(attempt, alsoRetry, delays, retries + 1, result));
            } else if (cause != null) {
                result.completeExceptionally(cause);
            } else {
                result.complete(resp);
            }
        });
    }
}
