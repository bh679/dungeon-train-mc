package games.brennan.dungeontrain.net.relay;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One Mojang join per session: {@link OwnerProofPass} holds the relay's pass, swaps it every 20 minutes,
 * catches up a missed swap on the next call, falls back to the serverId on an older relay, and joins again
 * only when the relay refuses the pass.
 */
class OwnerProofPassTest {

    private static final String BASE = "https://relay.test/cap";
    private static final UUID U = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private static final String NAME = "Builder";
    private static final long MIN = 60_000L;

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final AtomicInteger joins = new AtomicInteger();
    private final List<String> sent = new ArrayList<>();
    /** What the fake relay answers next; null = issue a pass. */
    private OwnerProofPass.Status next;
    private int issued;
    private OwnerProofPass pass;

    @BeforeEach
    void setUp() {
        next = null;
        pass = new OwnerProofPass(now::get, (base, uuid, name, value) -> {
            sent.add(value);
            if (next != null) return CompletableFuture.completedFuture(OwnerProofPass.Answer.of(next));
            return CompletableFuture.completedFuture(
                new OwnerProofPass.Answer(OwnerProofPass.Status.ISSUED, "dtp1.pass" + (++issued) + ".sig"));
        });
    }

    private final Supplier<CompletableFuture<String>> join = () -> {
        joins.incrementAndGet();
        return CompletableFuture.completedFuture("00000000" + "a".repeat(32));
    };

    private String prove() {
        return pass.obtain(U, NAME, BASE, join).join();
    }

    @Test
    void oneJoinThenThePassForEveryCaller() {
        assertEquals("dtp1.pass1.sig", prove());
        for (int i = 0; i < 20; i++) assertEquals("dtp1.pass1.sig", prove());
        assertEquals(1, joins.get());
        assertEquals(List.of("00000000" + "a".repeat(32)), sent, "only the serverId went to the relay");
    }

    @Test
    void refreshingEveryTwentyMinutesKeepsOneJoinPastADay() {
        prove();
        for (int i = 0; i < 80; i++) {   // ~26 h
            now.addAndGet(20 * MIN);
            pass.refreshDue();
            assertTrue(prove().startsWith("dtp1."));
        }
        assertEquals(1, joins.get());
        assertTrue(issued >= 80);
    }

    @Test
    void aMissedRefreshIsSentOnTheNextCall() {
        prove();
        next = OwnerProofPass.Status.FAILED;   // the relay can't be reached for two hours
        for (int i = 0; i < 6; i++) { now.addAndGet(20 * MIN); pass.refreshDue(); }
        assertEquals("", prove(), "past its hour the old pass is not offered");
        assertTrue(pass.has(BASE, U), "but it is kept, owed a swap");
        next = null;
        assertEquals("dtp1.pass2.sig", prove(), "back online: the old pass is swapped, not a new join");
        assertEquals("dtp1.pass1.sig", sent.get(sent.size() - 1));
        assertEquals(1, joins.get());
    }

    @Test
    void aFailedRefreshKeepsUsingTheOldPassWhileItWorks() {
        prove();
        next = OwnerProofPass.Status.FAILED;
        now.addAndGet(25 * MIN);
        assertEquals("dtp1.pass1.sig", prove());
        assertEquals(1, joins.get());
    }

    @Test
    void anOlderRelayFallsBackToTheServerId() {
        next = OwnerProofPass.Status.UNSUPPORTED;
        assertEquals("00000000" + "a".repeat(32), prove());
        assertFalse(pass.has(BASE, U));
    }

    @Test
    void aRefusedRefreshDropsThePassAndJoinsOnce() {
        prove();
        now.addAndGet(21 * MIN);
        next = OwnerProofPass.Status.REFUSED;
        String after = prove();   // refresh refused → join → pass call refused → the proven serverId
        assertEquals("00000000" + "a".repeat(32), after);
        assertEquals(2, joins.get());
    }

    @Test
    void aRouteRefusalSwapsThePassBeforeItIsOfferedAgain() {
        prove();
        pass.refused(BASE, U, "dtp1.old.sig");
        assertEquals("dtp1.pass1.sig", prove(), "a stale refusal can't touch the held pass");
        pass.refused(BASE, U, "dtp1.pass1.sig");
        assertTrue(pass.has(BASE, U), "the chain is kept: the relay still swaps a pass past its hour");
        assertEquals("dtp1.pass2.sig", prove());
        assertEquals("dtp1.pass1.sig", sent.get(sent.size() - 1), "swapped, not joined");
        assertEquals(1, joins.get());
    }

    @Test
    void aRouteRefusalAfterASleepStillNeedsNoJoin() {
        prove();
        now.addAndGet(3 * 60 * MIN);   // the laptop slept; a retried market call lands before any refresh
        pass.refused(BASE, U, "dtp1.pass1.sig");
        assertEquals("dtp1.pass2.sig", prove());
        assertEquals(1, joins.get());
    }

    @Test
    void aRefusedPassWhoseSwapIsAlsoRefusedJoinsOnce() {
        prove();
        pass.refused(BASE, U, "dtp1.pass1.sig");
        next = OwnerProofPass.Status.REFUSED;
        prove();
        assertFalse(pass.has(BASE, U));
        assertEquals(2, joins.get());
    }

    @Test
    void relayAnswersMapToStatuses() {
        assertEquals(OwnerProofPass.Status.ISSUED, OwnerProofPass.answerOf(200, "dtp1.a.b").status());
        assertEquals("dtp1.a.b", OwnerProofPass.answerOf(200, "dtp1.a.b").pass());
        assertEquals(OwnerProofPass.Status.FAILED, OwnerProofPass.answerOf(200, "").status(), "no pass in an ok answer");
        assertEquals(OwnerProofPass.Status.FAILED, OwnerProofPass.answerOf(200, "abc").status());
        assertEquals(OwnerProofPass.Status.REFUSED, OwnerProofPass.answerOf(403, "").status());
        assertEquals(OwnerProofPass.Status.UNSUPPORTED, OwnerProofPass.answerOf(404, "").status(), "an older relay");
        assertEquals(OwnerProofPass.Status.UNSUPPORTED, OwnerProofPass.answerOf(405, "").status());
        assertEquals(OwnerProofPass.Status.FAILED, OwnerProofPass.answerOf(0, "").status(), "no answer");
        assertEquals(OwnerProofPass.Status.FAILED, OwnerProofPass.answerOf(503, "").status());
        assertEquals(OwnerProofPass.Status.FAILED, OwnerProofPass.answerOf(429, "").status());
    }

    @Test
    void passesAreKeptPerRelayAndAccount() {
        prove();
        assertEquals("dtp1.pass2.sig", pass.obtain(U, NAME, "https://relay.test/other", join).join());
        assertEquals(2, joins.get());
        assertEquals("", pass.obtain(null, NAME, BASE, join).join());
        assertEquals("", pass.obtain(U, "", BASE, join).join());
    }

    @Test
    void noJoinNoPass() {
        Supplier<CompletableFuture<String>> none = () -> CompletableFuture.completedFuture("");
        assertEquals("", pass.obtain(U, NAME, BASE, none).join());
        assertTrue(sent.isEmpty());
    }
}
