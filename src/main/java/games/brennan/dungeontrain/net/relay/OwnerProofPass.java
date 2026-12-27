package games.brennan.dungeontrain.net.relay;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The relay's proof pass for this client's signed-in account: proven through Mojang once soon after launch,
 * then kept for the whole session so the market and every other owner-proof feature keep working after the
 * launcher's access token can no longer join Mojang (it lasts about 24 h and the game cannot renew it).
 *
 * <p>The relay ({@code owner-proof-pass.js}) issues a signed pass for a proven serverId; it works for an
 * hour and is sent in the same {@code serverId} field a challenge id goes in, so every caller and route
 * already carries it. This client swaps it for a fresh one every {@link #REFRESH_AFTER_MS}, with no Mojang
 * call. A swap the network lost is owed: the next {@link #obtain} swaps first, and the relay takes a pass
 * past its hour for that, so a client that slept or lost the relay picks up where it left off.</p>
 *
 * <p>Memory only, never written anywhere, never logged. Keyed by the relay base URL (which names the cap a
 * pass is bound to) and uuid. Against a relay too old to issue passes, {@link #obtain} hands back the
 * proven serverId, exactly as before.</p>
 *
 * <p>Plain Java with an injectable clock and relay call, so it is unit-tested and safe to load on a
 * dedicated server (which never proves).</p>
 */
public final class OwnerProofPass {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Swap a pass for a fresh one once it is this old. The relay's passes work for an hour. */
    public static final long REFRESH_AFTER_MS = 20L * 60_000L;
    /**
     * How long a pass is offered as proof without a swap. Under the relay's hour by more than the 9 minutes
     * callers cache a proof for ({@code RelayOwnerProof}, {@code BackupProof}), plus clock skew.
     */
    static final long USABLE_MS = 45L * 60_000L;

    /** The relay's answer to {@code POST /carriages/owner-proof/pass}. */
    public record Answer(Status status, String pass) {
        public static Answer of(Status status) { return new Answer(status, ""); }
    }

    public enum Status {
        /** A pass came back. */
        ISSUED,
        /** The relay refused (403): the serverId isn't proven, or the pass is forged, foreign or its chain is over. */
        REFUSED,
        /** The relay has no such route (404/405): an older relay, so the serverId itself is the proof. */
        UNSUPPORTED,
        /** No answer worth acting on: network, timeout, 5xx. */
        FAILED
    }

    /**
     * The relay's HTTP answer to {@code /carriages/owner-proof/pass} as an {@link Answer}: {@code status} 0 is
     * no answer at all; {@code pass} is the body's {@code pass} field of a 2xx {@code ok} answer, else "".
     */
    public static Answer answerOf(int status, String pass) {
        if (status == 0 || status / 100 == 5) return Answer.of(Status.FAILED);
        if (status == 404 || status == 405) return Answer.of(Status.UNSUPPORTED);
        if (status == 403) return Answer.of(Status.REFUSED);
        if (status / 100 == 2 && pass != null && pass.startsWith("dtp1.") && pass.length() <= 512) {
            return new Answer(Status.ISSUED, pass);
        }
        return Answer.of(Status.FAILED);
    }

    /** The relay call: swap {@code serverIdOrPass} for a pass. Never completes exceptionally. */
    @FunctionalInterface
    public interface Relay {
        CompletableFuture<Answer> request(String baseUrl, UUID uuid, String name, String serverIdOrPass);
    }

    private record Held(String pass, String name, long obtainedAt) {}

    private static final OwnerProofPass SHARED = new OwnerProofPass(System::currentTimeMillis,
        (base, uuid, name, value) -> SharedCarriageClient.ownerProofPass(uuid.toString(), name, value, base));

    private final LongSupplier clock;
    private final Relay relay;
    private final Map<String, Held> held = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<String>> pending = new ConcurrentHashMap<>();

    OwnerProofPass(LongSupplier clock, Relay relay) {
        this.clock = clock;
        this.relay = relay;
    }

    /** The one store this client shares. */
    public static OwnerProofPass shared() {
        return SHARED;
    }

    private static String key(String baseUrl, UUID uuid) {
        return baseUrl + "|" + uuid;
    }

    /** Whether a pass is held for this account and relay (fresh, or owed a swap). */
    public boolean has(String baseUrl, UUID uuid) {
        return baseUrl != null && uuid != null && held.containsKey(key(baseUrl, uuid));
    }

    /**
     * Proof for {@code uuid} on {@code baseUrl}: the held pass while it is fresh; else a swap for a new one;
     * else, with no pass (or one the relay refused), {@code join} (the relay challenge plus the Mojang join)
     * and a pass for the serverId it proved. Completes with the value to send as {@code serverId}, or ""
     * when there is none. Never completes exceptionally. Callers for the same key share one attempt.
     */
    public CompletableFuture<String> obtain(UUID uuid, String name, String baseUrl,
                                            Supplier<CompletableFuture<String>> join) {
        if (uuid == null || baseUrl == null || name == null || name.isEmpty()) return CompletableFuture.completedFuture("");
        String k = key(baseUrl, uuid);
        Held h = held.get(k);
        if (h != null && h.name().equals(name) && age(h) < REFRESH_AFTER_MS) return CompletableFuture.completedFuture(h.pass());
        return single(k, () -> {
            Held cur = held.get(k);
            if (cur != null && !cur.name().equals(name)) { held.remove(k, cur); cur = null; }
            if (cur != null && age(cur) < REFRESH_AFTER_MS) return CompletableFuture.completedFuture(cur.pass());
            if (cur != null) {
                Held stale = cur;
                return swap(k, stale, baseUrl, uuid).thenCompose(v -> v != null ? CompletableFuture.completedFuture(v)
                    : held.get(k) == null ? viaJoin(k, baseUrl, uuid, name, join) : CompletableFuture.completedFuture(""));
            }
            return viaJoin(k, baseUrl, uuid, name, join);
        });
    }

    /**
     * Swap a stale pass. The new pass on success; the old one while it is still usable when the network
     * failed (the swap stays owed); null when the relay refused (the pass is dropped, so a join follows)
     * or when the old pass is past use and the swap failed (kept for the next try, nothing to send now).
     */
    private CompletableFuture<String> swap(String k, Held stale, String baseUrl, UUID uuid) {
        return ask(baseUrl, uuid, stale.name(), stale.pass()).thenApply(a -> {
            switch (a.status()) {
                case ISSUED -> {
                    held.put(k, new Held(a.pass(), stale.name(), clock.getAsLong()));
                    return a.pass();
                }
                case REFUSED, UNSUPPORTED -> {
                    held.remove(k, stale);
                    LOGGER.info("[DungeonTrain] Relay owner proof: pass refused on refresh; proving again");
                    return null;
                }
                default -> {
                    return age(stale) < USABLE_MS ? stale.pass() : "";
                }
            }
        }).thenApply(v -> v == null || !v.isEmpty() ? v : null);
    }

    private CompletableFuture<String> viaJoin(String k, String baseUrl, UUID uuid, String name,
                                              Supplier<CompletableFuture<String>> join) {
        return safe(join).thenCompose(serverId -> {
            if (serverId == null || serverId.isEmpty()) return CompletableFuture.completedFuture("");
            return ask(baseUrl, uuid, name, serverId).thenApply(a -> {
                if (a.status() == Status.ISSUED && a.pass() != null && !a.pass().isEmpty()) {
                    held.put(k, new Held(a.pass(), name, clock.getAsLong()));
                    LOGGER.info("[DungeonTrain] Relay owner proof: pass held for this session");
                    return a.pass();
                }
                return serverId;   // an older relay, or the pass call failed: the proven serverId still works
            });
        });
    }

    /**
     * Swap every held pass that is due (the 20-minute refresh). Called from the client tick; does nothing
     * for passes still fresh or already being swapped.
     */
    public void refreshDue() {
        for (Map.Entry<String, Held> e : held.entrySet()) {
            Held h = e.getValue();
            if (age(h) < REFRESH_AFTER_MS || pending.containsKey(e.getKey())) continue;
            int bar = e.getKey().lastIndexOf('|');
            UUID uuid;
            try { uuid = UUID.fromString(e.getKey().substring(bar + 1)); } catch (RuntimeException ex) { continue; }
            String baseUrl = e.getKey().substring(0, bar);
            single(e.getKey(), () -> {
                Held cur = held.get(e.getKey());
                if (cur == null || age(cur) < REFRESH_AFTER_MS) return CompletableFuture.completedFuture("");
                return swap(e.getKey(), cur, baseUrl, uuid).thenApply(v -> v == null ? "" : v);
            });
        }
    }

    /**
     * A relay route refused {@code value} for {@code uuid} (a pass past its hour, or a key the relay
     * rotated): if it is the pass held, it must be swapped before it is offered again. The pass itself is
     * kept, because the relay still swaps a pass past its hour; only a refused swap drops it (and a Mojang
     * join follows). A pass that has already replaced it is left alone.
     */
    public void refused(String baseUrl, UUID uuid, String value) {
        if (baseUrl == null || uuid == null || value == null) return;
        long stale = clock.getAsLong() - USABLE_MS;
        held.computeIfPresent(key(baseUrl, uuid),
            (k, h) -> value.equals(h.pass()) ? new Held(h.pass(), h.name(), Math.min(h.obtainedAt(), stale)) : h);
    }

    private long age(Held h) {
        return clock.getAsLong() - h.obtainedAt();
    }

    private CompletableFuture<String> single(String k, Supplier<CompletableFuture<String>> start) {
        CompletableFuture<String> slot = new CompletableFuture<>();
        CompletableFuture<String> existing = pending.putIfAbsent(k, slot);
        if (existing != null) return existing;
        CompletableFuture<String> run;
        try {
            run = start.get();
        } catch (Throwable t) {
            run = null;
        }
        if (run == null) run = CompletableFuture.completedFuture("");
        run.whenComplete((v, t) -> {
            pending.remove(k, slot);
            slot.complete(t == null && v != null ? v : "");
        });
        return slot;
    }

    private CompletableFuture<Answer> ask(String baseUrl, UUID uuid, String name, String value) {
        return safe(() -> relay.request(baseUrl, uuid, name, value)).thenApply(a -> a == null ? Answer.of(Status.FAILED) : a);
    }

    private static <T> CompletableFuture<T> safe(Supplier<CompletableFuture<T>> call) {
        try {
            CompletableFuture<T> f = call.get();
            if (f == null) return CompletableFuture.completedFuture(null);
            return f.exceptionally(t -> null);
        } catch (Throwable t) {
            return CompletableFuture.completedFuture(null);
        }
    }

    /** Test hook. */
    void clear() {
        held.clear();
        pending.clear();
    }
}
