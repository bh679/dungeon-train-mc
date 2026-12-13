package games.brennan.dungeontrain.net.relay;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * One shared brake on relay owner proofs (the relay challenge, then the Mojang session join), so a
 * failed join is not retried straight away by every caller: the market, shared carriages, backups,
 * the market key and mod suggestions all prove through {@link #prove}.
 *
 * <p>Without it a refused join was forgotten at once, and each caller asked the relay for a new
 * challenge and joined again: one player's client hit Mojang twice every three seconds for a quarter
 * of an hour after its access token stopped being accepted. A refused token cannot recover inside the
 * same client session (the game holds no refresh token), so retrying only spends requests.</p>
 *
 * <p>Two tracks: Mojang refusing the credentials ({@link Outcome#REFUSED}) waits long; anything else
 * that went wrong on the way ({@link Outcome#FAILED}: a timeout, Mojang unavailable) waits short.
 * Both grow with each failure and reset on a success. Plain Java with an injectable clock, so it is
 * unit-tested and safe to load on a dedicated server (which never proves).</p>
 */
public final class OwnerProofCooldown {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** What one join attempt came to. Only REFUSED and FAILED arm the brake. */
    public enum Outcome {
        /** Mojang accepted the join. */
        JOINED,
        /** Mojang refused the access token (403 ForbiddenOperationException / 401). */
        REFUSED,
        /** Some other failure reaching Mojang: network, timeout, 5xx, an unexpected answer. */
        FAILED,
        /** Not attempted for a local reason (offline account, someone else's uuid, bad challenge). */
        SKIPPED
    }

    static final long[] REFUSED_WAITS_MS = {2 * 60_000L, 5 * 60_000L, 15 * 60_000L};
    static final long FAILED_FIRST_MS = 15_000L;
    static final long FAILED_CAP_MS = 5 * 60_000L;

    private static final OwnerProofCooldown SHARED = new OwnerProofCooldown(System::currentTimeMillis);

    private final LongSupplier clock;
    private long blockedUntil;
    private int refusedStreak;
    private int failedStreak;

    OwnerProofCooldown(LongSupplier clock) {
        this.clock = clock;
    }

    /** The one brake every caller in this client shares. */
    public static OwnerProofCooldown shared() {
        return SHARED;
    }

    /** Whether proofs are held back right now. */
    public synchronized boolean blocked() {
        return clock.getAsLong() < blockedUntil;
    }

    /**
     * Whether the last proof failure was this account's, not the relay's: Mojang refused the join and no
     * join has worked since, or the brake is on. A relay that never answered the challenge records nothing,
     * so it reads false here and the market still says it is unreachable.
     */
    public synchronized boolean accountUnconfirmed() {
        return refusedStreak > 0 || blocked();
    }

    /** How long proofs stay held back; 0 when they are not. */
    public synchronized long remainingMs() {
        return Math.max(0L, blockedUntil - clock.getAsLong());
    }

    /**
     * Note one attempt's outcome. A failure that lands while the brake is already on (a second caller's
     * join that was in flight with the first) neither extends nor escalates it, so one dead token arms
     * the brake once, not once per caller.
     */
    public synchronized void record(Outcome outcome) {
        switch (outcome) {
            case JOINED -> {
                refusedStreak = 0;
                failedStreak = 0;
                blockedUntil = 0L;
            }
            case REFUSED -> {
                if (blocked()) return;
                long wait = REFUSED_WAITS_MS[Math.min(refusedStreak, REFUSED_WAITS_MS.length - 1)];
                refusedStreak++;
                arm(wait, "Mojang refused this sign-in");
            }
            case FAILED -> {
                if (blocked()) return;
                long wait = Math.min(FAILED_CAP_MS, FAILED_FIRST_MS << Math.min(failedStreak, 10));
                failedStreak++;
                arm(wait, "the sign-in check failed");
            }
            case SKIPPED -> { /* local precondition: says nothing about Mojang */ }
        }
    }

    /**
     * What a {@code joinServer} exception means. authlib turns Mojang's 403 ForbiddenOperationException
     * (a token it no longer accepts) and 401 into {@code InvalidCredentialsException}; a 429 or anything
     * else arrives as some other exception, which is not a verdict on the token.
     */
    public static Outcome classify(Throwable t) {
        return t instanceof com.mojang.authlib.exceptions.InvalidCredentialsException ? Outcome.REFUSED : Outcome.FAILED;
    }

    private void arm(long waitMs, String why) {
        blockedUntil = clock.getAsLong() + waitMs;
        LOGGER.info("[DungeonTrain] Relay owner proof: {}; holding further attempts for {}s", why, waitMs / 1000L);
    }

    /**
     * Ask the relay for a challenge, then join it: both skipped while the brake is on. Completes with the
     * joined serverId, or "" for every kind of failure (never exceptionally), at once when held back.
     *
     * @param challenge the relay call that hands back a serverId ("" or null for none)
     * @param join      the blocking Mojang join for that serverId; run off the calling thread
     */
    public CompletableFuture<String> prove(Supplier<CompletableFuture<String>> challenge,
                                           Function<String, Outcome> join) {
        if (blocked()) return CompletableFuture.completedFuture("");
        CompletableFuture<String> issued;
        try {
            issued = challenge.get();
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture("");
        }
        if (issued == null) return CompletableFuture.completedFuture("");
        return issued.thenApplyAsync(serverId -> {
            if (serverId == null || serverId.isEmpty() || blocked()) return "";
            Outcome outcome = join.apply(serverId);
            record(outcome);
            return outcome == Outcome.JOINED ? serverId : "";
        }).exceptionally(t -> "");
    }
}
