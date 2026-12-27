package games.brennan.dungeontrain.net.relay;

import games.brennan.dungeontrain.net.relay.OwnerProofCooldown.Outcome;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A failed join holds every later proof back for a while: no relay challenge, no Mojang call. */
class OwnerProofCooldownTest {

    private static final String ID = "00000000" + "a".repeat(32);

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final OwnerProofCooldown cooldown = new OwnerProofCooldown(now::get);
    private final AtomicInteger challenges = new AtomicInteger();
    private final AtomicInteger joins = new AtomicInteger();

    private String prove(Outcome joinOutcome) throws Exception {
        return cooldown.prove(() -> {
            challenges.incrementAndGet();
            return CompletableFuture.completedFuture(ID);
        }, id -> {
            joins.incrementAndGet();
            return joinOutcome;
        }).get(5, TimeUnit.SECONDS);
    }

    @Test
    void aGoodJoinHandsBackTheServerId() throws Exception {
        assertEquals(ID, prove(Outcome.JOINED));
        assertFalse(cooldown.blocked());
    }

    @Test
    void aRefusalHoldsBackBothTheChallengeAndTheJoin() throws Exception {
        assertEquals("", prove(Outcome.REFUSED));
        assertTrue(cooldown.blocked());
        for (int i = 0; i < 50; i++) assertEquals("", prove(Outcome.JOINED));
        assertEquals(1, challenges.get());
        assertEquals(1, joins.get());
    }

    @Test
    void refusalsBackOffAndCap() {
        long[] expected = {2 * 60_000L, 5 * 60_000L, 15 * 60_000L, 15 * 60_000L};
        for (long wait : expected) {
            cooldown.record(Outcome.REFUSED);
            assertEquals(wait, cooldown.remainingMs());
            now.addAndGet(wait);
            assertFalse(cooldown.blocked());
        }
    }

    @Test
    void otherFailuresBackOffShortAndCap() {
        long wait = OwnerProofCooldown.FAILED_FIRST_MS;
        for (int i = 0; i < 12; i++) {
            cooldown.record(Outcome.FAILED);
            assertEquals(Math.min(wait, OwnerProofCooldown.FAILED_CAP_MS), cooldown.remainingMs());
            now.addAndGet(cooldown.remainingMs());
            wait *= 2;
        }
    }

    @Test
    void aSuccessResetsTheBackoff() throws Exception {
        cooldown.record(Outcome.REFUSED);
        now.addAndGet(cooldown.remainingMs());
        cooldown.record(Outcome.REFUSED);
        now.addAndGet(cooldown.remainingMs());
        assertEquals(ID, prove(Outcome.JOINED));
        cooldown.record(Outcome.REFUSED);
        assertEquals(OwnerProofCooldown.REFUSED_WAITS_MS[0], cooldown.remainingMs());
    }

    @Test
    void aFailureLandingWhileHeldBackNeitherExtendsNorEscalates() {
        cooldown.record(Outcome.REFUSED);
        now.addAndGet(30_000L);
        long left = cooldown.remainingMs();
        cooldown.record(Outcome.REFUSED);   // a second caller's join that was already in flight
        cooldown.record(Outcome.FAILED);
        assertEquals(left, cooldown.remainingMs());
        now.addAndGet(left);
        cooldown.record(Outcome.REFUSED);
        assertEquals(OwnerProofCooldown.REFUSED_WAITS_MS[1], cooldown.remainingMs());
    }

    @Test
    void localReasonsNeverArmIt() throws Exception {
        for (int i = 0; i < 5; i++) assertEquals("", prove(Outcome.SKIPPED));
        assertFalse(cooldown.blocked());
        assertEquals(5, joins.get());
    }

    @Test
    void noChallengeMeansNoJoinAndNoBrake() throws Exception {
        String got = cooldown.prove(() -> CompletableFuture.completedFuture(""), id -> {
            joins.incrementAndGet();
            return Outcome.JOINED;
        }).get(5, TimeUnit.SECONDS);
        assertEquals("", got);
        assertEquals(0, joins.get());
        assertFalse(cooldown.blocked());
    }

    @Test
    void aBrokenChallengeIsACleanFailure() throws Exception {
        assertEquals("", cooldown.prove(() -> CompletableFuture.failedFuture(new RuntimeException("down")),
            id -> Outcome.JOINED).get(5, TimeUnit.SECONDS));
        assertEquals("", cooldown.prove(() -> { throw new IllegalStateException("boom"); },
            id -> Outcome.JOINED).get(5, TimeUnit.SECONDS));
        assertEquals("", cooldown.prove(() -> null, id -> Outcome.JOINED).get(5, TimeUnit.SECONDS));
    }

    @Test
    void whileHeldBackTheAnswerIsImmediate() {
        cooldown.record(Outcome.REFUSED);
        CompletableFuture<String> f = cooldown.prove(() -> new CompletableFuture<>(), id -> Outcome.JOINED);
        assertTrue(f.isDone());
        assertEquals("", f.join());
    }

    @Test
    void onlyACredentialRefusalCountsAsRefused() {
        assertEquals(Outcome.REFUSED, OwnerProofCooldown.classify(
            new com.mojang.authlib.exceptions.InvalidCredentialsException("ForbiddenOperationException")));
        assertEquals(Outcome.FAILED, OwnerProofCooldown.classify(
            new com.mojang.authlib.exceptions.AuthenticationUnavailableException("Status: 503")));
        assertEquals(Outcome.FAILED, OwnerProofCooldown.classify(
            new com.mojang.authlib.exceptions.AuthenticationException("TooManyRequestsException")));
        assertEquals(Outcome.FAILED, OwnerProofCooldown.classify(new java.io.IOException("timeout")));
    }

    @Test
    void aRelayThatNeverAnswersIsNotTheAccountsFault() throws Exception {
        assertFalse(cooldown.accountUnconfirmed(), "nothing recorded yet");
        String got = cooldown.prove(() -> CompletableFuture.completedFuture(""), id -> Outcome.JOINED)
            .get(5, TimeUnit.SECONDS);
        assertEquals("", got);
        assertFalse(cooldown.accountUnconfirmed(), "no challenge: the relay's fault, still unreachable");
    }

    @Test
    void aRefusedJoinLeavesTheAccountUnconfirmedUntilAJoinWorks() throws Exception {
        prove(Outcome.REFUSED);
        assertTrue(cooldown.accountUnconfirmed());
        now.addAndGet(OwnerProofCooldown.REFUSED_WAITS_MS[0] + 1);
        assertFalse(cooldown.blocked());
        assertTrue(cooldown.accountUnconfirmed(), "a dead token stays dead after the brake lifts");
        prove(Outcome.JOINED);
        assertFalse(cooldown.accountUnconfirmed());
    }

    @Test
    void aFailedJoinCountsOnlyWhileTheBrakeIsOn() throws Exception {
        prove(Outcome.FAILED);
        assertTrue(cooldown.accountUnconfirmed());
        now.addAndGet(OwnerProofCooldown.FAILED_FIRST_MS + 1);
        assertFalse(cooldown.accountUnconfirmed(), "a passing Mojang blip is forgotten with the brake");
    }
}
