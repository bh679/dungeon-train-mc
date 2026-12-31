package games.brennan.dungeontrain.liveroom;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Gets a room ticket from the website relay ({@link LiveRoomTicketRoute}). Nothing here waits:
 * {@link #fetch} returns a future at once, and the asking, the waiting and the retries all happen on
 * other threads. The future never fails: it ends with a ticket, or with a few words on why not.
 *
 * <ul>
 *   <li>No answer, a timeout or a 5xx: asked again after 1, 2 and 4 s, four tries in all.</li>
 *   <li>Asked too soon (429): waits as long as the relay says (30 s at most), twice at most.</li>
 *   <li>Proof not taken (403): proved afresh and asked once more.</li>
 *   <li>Live rooms closed (404): given up, and not asked again for five minutes.</li>
 *   <li>Anything else: given up.</li>
 * </ul>
 *
 * <p>The network, the clock and the timer are passed in, so tests turn them by hand. A ticket is a
 * secret while it lasts: nothing here logs one.</p>
 */
public final class LiveRoomTicketFetcher {

    static final int MOST_TRIES = 4;
    static final int MOST_BUSY_WAITS = 2;
    static final long CLOSED_FOR_MS = 5 * 60_000L;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(10);

    /** One HTTP answer. {@code status} 0 means nothing came back. */
    public record Reply(int status, String body, String retryAfter) {
        public static Reply none() {
            return new Reply(0, "", null);
        }
    }

    /** POST {@code body} as JSON to {@code url}. */
    @FunctionalInterface
    public interface Http {
        CompletableFuture<Reply> post(String url, String body);
    }

    /** Run {@code work} after {@code delayMs}, on any thread. */
    @FunctionalInterface
    public interface Timer {
        void after(long delayMs, Runnable work);
    }

    /**
     * The player's proof for the relay: what goes in {@code serverId}. Empty or null when there is none.
     * {@code refused} is the proof the relay just turned down (so a cached copy of it must not come
     * back), or null on the first ask.
     */
    @FunctionalInterface
    public interface Proof {
        CompletableFuture<String> obtain(String refused);
    }

    /** A ticket and when it stops working (the relay's clock, unix ms). */
    public record Ticket(String text, long expiresAtMs) {
        /** Without the ticket: it must never reach a log. */
        @Override public String toString() {
            return "Ticket[expiresAtMs=" + expiresAtMs + "]";
        }
    }

    /** How a fetch ended: {@code ticket} non-null, or {@code why} says in a few words what stopped it. */
    public record Outcome(Ticket ticket, String why) {
        static Outcome of(Ticket ticket) {
            return new Outcome(ticket, "");
        }

        static Outcome none(String why) {
            return new Outcome(null, why);
        }

        public boolean issued() {
            return ticket != null;
        }
    }

    private final Http http;
    private final Timer timer;
    private final LongSupplier clockMs;
    /** Per relay address: when live rooms were found closed there. */
    private final Map<String, Long> closedAt = new ConcurrentHashMap<>();
    /** Per relay and player: the fetch running now, shared by anyone else who asks meanwhile. */
    private final Map<String, Attempt> running = new ConcurrentHashMap<>();

    public LiveRoomTicketFetcher(Http http, Timer timer, LongSupplier clockMs) {
        this.http = http;
        this.timer = timer;
        this.clockMs = clockMs;
    }

    /** A fetcher on the real network and the real clock. */
    public static LiveRoomTicketFetcher overHttp() {
        HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // the relay is HTTP/1.1; also keeps a local cleartext one working
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
        Http http = (url, body) -> {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(ANSWER_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
            return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(answer -> new Reply(answer.statusCode(), answer.body(),
                    answer.headers().firstValue("Retry-After").orElse(null)));
        };
        Timer timer = (delayMs, work) -> CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS).execute(work);
        return new LiveRoomTicketFetcher(http, timer, System::currentTimeMillis);
    }

    /**
     * Ask for a ticket for one player.
     *
     * @param baseUrl the relay's address for this build's pool, no trailing slash
     * @param wanted  asked before every wait and retry: false means this asker no longer needs it (its
     *                lookup was cancelled). A fetch shared by several askers stops only when none of them
     *                wants it
     */
    public CompletableFuture<Outcome> fetch(String baseUrl, UUID uuid, String name, Proof proof, BooleanSupplier wanted) {
        Long closed = closedAt.get(baseUrl);
        if (closed != null) {
            if (clockMs.getAsLong() - closed < CLOSED_FOR_MS) {
                return CompletableFuture.completedFuture(Outcome.none("live rooms are closed on the relay"));
            }
            closedAt.remove(baseUrl, closed);
        }
        String key = baseUrl + "|" + uuid;
        while (true) {
            Attempt mine = new Attempt(baseUrl, uuid, name, proof, wanted, new CompletableFuture<>());
            Attempt already = running.putIfAbsent(key, mine);
            if (already == null) {
                mine.done.whenComplete((outcome, error) -> running.remove(key, mine));
                mine.ask(null);
                return mine.done;
            }
            if (already.join(wanted)) return already.done;
            // That one has just given up because nobody wanted it. This asker does: start afresh.
            running.remove(key, already);
        }
    }

    /** One fetch, from the first ask to its outcome. Its steps never overlap, so plain fields do. */
    private final class Attempt {
        private final String baseUrl;
        private final UUID uuid;
        private final String name;
        private final Proof proof;
        /** Everyone sharing this fetch, each with their own "still wanted?". Guarded by this. */
        private final List<BooleanSupplier> askers = new ArrayList<>();
        /** Set once the fetch has stopped because nobody wanted it: too late to join. Guarded by this. */
        private boolean givenUp;
        private final CompletableFuture<Outcome> done;
        private final LiveRoomBackoff backoff = new LiveRoomBackoff();
        private int tries;
        private int busyWaits;
        private boolean provedAgain;

        Attempt(String baseUrl, UUID uuid, String name, Proof proof, BooleanSupplier wanted, CompletableFuture<Outcome> done) {
            this.baseUrl = baseUrl;
            this.uuid = uuid;
            this.name = name;
            this.proof = proof;
            this.askers.add(wanted);
            this.done = done;
        }

        /** Share this fetch. False when it has already stopped for want of anyone waiting. */
        synchronized boolean join(BooleanSupplier wanted) {
            if (givenUp) return false;
            askers.add(wanted);
            return true;
        }

        /** Does anyone sharing this fetch still want it? */
        private synchronized boolean wanted() {
            for (BooleanSupplier asker : askers) {
                if (asker.getAsBoolean()) return true;
            }
            givenUp = true;
            return false;
        }

        void ask(String refusedProof) {
            try {
                if (!wanted()) {
                    done.complete(Outcome.none("nobody is waiting for it any more"));
                    return;
                }
                tries++;
                safe(() -> proof.obtain(refusedProof)).whenComplete((held, error) -> {
                    if (error != null || held == null || held.isEmpty()) {
                        done.complete(Outcome.none("this player could not be proven to the relay"));
                        return;
                    }
                    safe(() -> http.post(baseUrl + LiveRoomTicketRoute.PATH, LiveRoomTicketRoute.body(uuid, name, held)))
                        .whenComplete((reply, failed) -> answered(failed != null || reply == null ? Reply.none() : reply, held));
                });
            } catch (RuntimeException e) {
                done.complete(Outcome.none("the ticket request failed (" + e.getClass().getSimpleName() + ")"));
            }
        }

        private void answered(Reply reply, String held) {
            try {
                switch (LiveRoomTicketRoute.read(reply.status(), reply.body(), reply.retryAfter())) {
                    case LiveRoomTicketRoute.Issued issued ->
                        done.complete(Outcome.of(new Ticket(issued.ticket(), issued.expiresAtMs())));
                    case LiveRoomTicketRoute.NotAllowed notAllowed -> {
                        if (provedAgain) {
                            done.complete(Outcome.none("the relay did not accept this player's proof"));
                        } else {
                            provedAgain = true;
                            tries--; // A refused proof is not a relay that did not answer.
                            ask(held);
                        }
                    }
                    case LiveRoomTicketRoute.Closed closed -> {
                        closedAt.put(baseUrl, clockMs.getAsLong());
                        done.complete(Outcome.none("live rooms are closed on the relay"));
                    }
                    case LiveRoomTicketRoute.Busy busy -> {
                        if (busyWaits >= MOST_BUSY_WAITS) {
                            done.complete(Outcome.none("the relay is busy"));
                        } else {
                            busyWaits++;
                            tries--;
                            timer.after(busy.waitSeconds() * 1_000L, () -> ask(null));
                        }
                    }
                    case LiveRoomTicketRoute.TryLater later -> {
                        if (tries >= MOST_TRIES) {
                            done.complete(Outcome.none(later.status() == 0
                                ? "the relay did not answer" : "the relay could not make a ticket (HTTP " + later.status() + ")"));
                        } else {
                            timer.after(backoff.next(), () -> ask(null));
                        }
                    }
                    case LiveRoomTicketRoute.Refused refused ->
                        done.complete(Outcome.none("the relay refused (HTTP " + refused.status() + shortened(refused.error()) + ")"));
                }
            } catch (RuntimeException e) {
                done.complete(Outcome.none("the ticket answer could not be handled (" + e.getClass().getSimpleName() + ")"));
            }
        }
    }

    /** The relay's own word for a refusal, kept short and plain so nothing odd reaches a log. */
    private static String shortened(String error) {
        if (error == null || error.isEmpty()) return "";
        String plain = error.replaceAll("[^A-Za-z0-9_ ]", "");
        return " " + (plain.length() > 40 ? plain.substring(0, 40) : plain);
    }

    /** {@code call}'s future, or a failed one when the call itself throws or hands back null. */
    private static <T> CompletableFuture<T> safe(Supplier<CompletableFuture<T>> call) {
        try {
            CompletableFuture<T> future = call.get();
            return future != null ? future : CompletableFuture.failedFuture(new IllegalStateException("no future"));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
