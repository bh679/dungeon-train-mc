package games.brennan.dungeontrain.liveroom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.liveroom.LiveRoomTicketFetcher.Outcome;
import games.brennan.dungeontrain.liveroom.LiveRoomTicketFetcher.Reply;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Fetching a room ticket, with the relay, the timer and the clock played by hand. */
class LiveRoomTicketFetcherTest {

    private static final String BASE = "http://relay.test/dev";
    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final String TICKET = "dtr1.body.signature";
    private static final Reply OK = new Reply(200, "{\"ok\":true,\"ticket\":\"" + TICKET + "\",\"expiresAt\":900000}", null);
    private static final Reply NOT_PROVEN = new Reply(403, "{\"error\":\"not_proven\"}", null);
    private static final Reply CLOSED = new Reply(404, "{\"error\":\"live_rooms_closed\"}", null);
    private static final Reply UNAVAILABLE = new Reply(503, "{\"error\":\"tickets_unavailable\"}", null);

    /** A relay that answers from a script, a timer that fires when told, a clock that is set. */
    private static final class Rig {
        long now = 600_000;
        boolean wanted = true;
        String proof = "dtp1.pass";
        final ArrayDeque<Reply> answers = new ArrayDeque<>();
        final List<String> urls = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        final List<String> refusedProofs = new ArrayList<>();
        final List<Long> waits = new ArrayList<>();
        final ArrayDeque<Runnable> timers = new ArrayDeque<>();
        final LiveRoomTicketFetcher fetcher = new LiveRoomTicketFetcher(
            (url, body) -> {
                urls.add(url);
                bodies.add(body);
                Reply next = answers.poll();
                return next == null ? CompletableFuture.failedFuture(new java.io.IOException("no route"))
                    : CompletableFuture.completedFuture(next);
            },
            (delayMs, work) -> {
                waits.add(delayMs);
                timers.add(work);
            },
            () -> now);

        CompletableFuture<Outcome> fetch() {
            return fetcher.fetch(BASE, HOST, "Host", refused -> {
                refusedProofs.add(refused);
                return CompletableFuture.completedFuture(proof);
            }, () -> wanted);
        }

        /** Fire the one waiting timer. */
        void fire() {
            timers.remove().run();
        }
    }

    @Test
    @DisplayName("a ticket on the first ask: one call, to the pool's ticket path, with the proof")
    void firstAsk() {
        Rig rig = new Rig();
        rig.answers.add(OK);

        Outcome outcome = rig.fetch().join();

        assertTrue(outcome.issued());
        assertEquals(TICKET, outcome.ticket().text());
        assertEquals(900_000, outcome.ticket().expiresAtMs());
        assertEquals(List.of(BASE + "/live-room/ticket"), rig.urls);
        assertTrue(rig.bodies.get(0).contains("\"serverId\":\"dtp1.pass\""));
        assertFalse(outcome.toString().contains(TICKET), "a ticket must never be printed");
        assertTrue(rig.waits.isEmpty());
    }

    @Test
    @DisplayName("no answer is asked again after 1, 2 and 4 s, and the ticket then comes")
    void retriesThenIssued() {
        Rig rig = new Rig();
        rig.answers.add(UNAVAILABLE);
        rig.answers.add(Reply.none());
        rig.answers.add(new Reply(502, "<html>", null));
        rig.answers.add(OK);

        CompletableFuture<Outcome> fetch = rig.fetch();
        assertFalse(fetch.isDone());
        rig.fire();
        rig.fire();
        assertFalse(fetch.isDone());
        rig.fire();

        assertTrue(fetch.join().issued());
        assertEquals(List.of(1_000L, 2_000L, 4_000L), rig.waits);
        assertEquals(4, rig.urls.size());
    }

    @Test
    @DisplayName("four tries without an answer and it gives up, saying why")
    void givesUp() {
        Rig rig = new Rig();

        CompletableFuture<Outcome> fetch = rig.fetch();
        rig.fire();
        rig.fire();
        rig.fire();

        assertFalse(fetch.join().issued());
        assertEquals("the relay did not answer", fetch.join().why());
        assertEquals(LiveRoomTicketFetcher.MOST_TRIES, rig.urls.size());
        assertTrue(rig.timers.isEmpty());
    }

    @Test
    @DisplayName("a relay that cannot make tickets says so by its status")
    void givesUpOnUnavailable() {
        Rig rig = new Rig();
        for (int i = 0; i < 4; i++) rig.answers.add(UNAVAILABLE);

        CompletableFuture<Outcome> fetch = rig.fetch();
        rig.fire();
        rig.fire();
        rig.fire();

        assertEquals("the relay could not make a ticket (HTTP 503)", fetch.join().why());
    }

    @Test
    @DisplayName("asked too soon: waits what the relay says and asks again, twice at most")
    void busy() {
        Rig rig = new Rig();
        rig.answers.add(new Reply(429, "{\"error\":\"rate_limited\"}", "7"));
        rig.answers.add(OK);

        CompletableFuture<Outcome> fetch = rig.fetch();
        assertEquals(List.of(7_000L), rig.waits);
        rig.fire();
        assertTrue(fetch.join().issued());

        Rig stuck = new Rig();
        for (int i = 0; i < 3; i++) stuck.answers.add(new Reply(429, "", null));
        CompletableFuture<Outcome> never = stuck.fetch();
        stuck.fire();
        stuck.fire();
        assertEquals("the relay is busy", never.join().why());
        assertEquals(List.of(20_000L, 20_000L), stuck.waits);
    }

    @Test
    @DisplayName("a refused proof is proved afresh and asked once more")
    void provesAgain() {
        Rig rig = new Rig();
        rig.answers.add(NOT_PROVEN);
        rig.answers.add(OK);

        assertTrue(rig.fetch().join().issued());

        assertNull(rig.refusedProofs.get(0));
        assertEquals("dtp1.pass", rig.refusedProofs.get(1));
        assertTrue(rig.waits.isEmpty());
    }

    @Test
    @DisplayName("a proof refused twice ends the fetch")
    void refusedTwice() {
        Rig rig = new Rig();
        rig.answers.add(NOT_PROVEN);
        rig.answers.add(NOT_PROVEN);

        assertEquals("the relay did not accept this player's proof", rig.fetch().join().why());
        assertEquals(2, rig.urls.size());
    }

    @Test
    @DisplayName("a player with no proof is never sent to the relay")
    void noProof() {
        Rig rig = new Rig();
        rig.proof = "";

        assertEquals("this player could not be proven to the relay", rig.fetch().join().why());
        assertTrue(rig.urls.isEmpty());
    }

    @Test
    @DisplayName("a proof that fails or never starts is no proof")
    void proofFails() {
        Rig rig = new Rig();
        Outcome failed = rig.fetcher.fetch(BASE, HOST, "Host",
            refused -> CompletableFuture.failedFuture(new IllegalStateException("boom")), () -> true).join();
        Outcome threw = rig.fetcher.fetch(BASE, HOST, "Host", refused -> { throw new IllegalStateException("boom"); }, () -> true).join();
        Outcome nothing = rig.fetcher.fetch(BASE, HOST, "Host", refused -> null, () -> true).join();

        for (Outcome outcome : List.of(failed, threw, nothing)) {
            assertEquals("this player could not be proven to the relay", outcome.why());
        }
        assertTrue(rig.urls.isEmpty());
    }

    @Test
    @DisplayName("live rooms closed: given up at once, and the relay is left alone for five minutes")
    void closed() {
        Rig rig = new Rig();
        rig.answers.add(CLOSED);
        rig.answers.add(OK);

        assertEquals("live rooms are closed on the relay", rig.fetch().join().why());
        rig.now += LiveRoomTicketFetcher.CLOSED_FOR_MS - 1;
        assertEquals("live rooms are closed on the relay", rig.fetch().join().why());
        assertEquals(1, rig.urls.size());

        rig.now += 1;
        assertTrue(rig.fetch().join().issued());
        assertEquals(2, rig.urls.size());
    }

    @Test
    @DisplayName("any other refusal ends the fetch with the status and the relay's word, cut short and plain")
    void refused() {
        Rig rig = new Rig();
        rig.answers.add(new Reply(426, "{\"error\":\"version_mismatch\"}", null));
        assertEquals("the relay refused (HTTP 426 version_mismatch)", rig.fetch().join().why());

        rig.answers.add(new Reply(400, "{\"error\":\"<b>" + "x".repeat(80) + "\"}", null));
        String why = rig.fetch().join().why();
        assertEquals("the relay refused (HTTP 400 b" + "x".repeat(39) + ")", why);
        assertTrue(rig.waits.isEmpty());
    }

    @Test
    @DisplayName("a lookup cancelled while waiting stops the retries")
    void notWantedAnyMore() {
        Rig rig = new Rig();
        CompletableFuture<Outcome> fetch = rig.fetch();
        assertEquals(1, rig.urls.size());

        rig.wanted = false;
        rig.fire();

        assertFalse(fetch.join().issued());
        assertEquals(1, rig.urls.size());
        assertTrue(rig.timers.isEmpty());
    }

    @Test
    @DisplayName("two asks for one player at the same time share one fetch; the next ask is a new one")
    void oneAtATime() {
        Rig rig = new Rig();
        CompletableFuture<Outcome> first = rig.fetch();
        CompletableFuture<Outcome> second = rig.fetch();
        assertSame(first, second);
        assertEquals(1, rig.urls.size());

        rig.answers.add(OK);
        rig.fire();
        assertTrue(first.join().issued());

        rig.answers.add(OK);
        assertNotSame(first, rig.fetch());
    }

    @Test
    @DisplayName("two lookups share one fetch: the first no longer wanting it does not stop the second getting its ticket")
    void sharedFetchKeepsEachAskersOwnWish() {
        Rig rig = new Rig();
        rig.answers.add(UNAVAILABLE);
        rig.answers.add(OK);
        boolean[] firstWants = {true};
        boolean[] secondWants = {true};
        CompletableFuture<Outcome> first = rig.fetcher.fetch(BASE, HOST, "Host",
            refused -> CompletableFuture.completedFuture(rig.proof), () -> firstWants[0]);
        CompletableFuture<Outcome> second = rig.fetcher.fetch(BASE, HOST, "Host",
            refused -> CompletableFuture.completedFuture(rig.proof), () -> secondWants[0]);
        assertSame(first, second, "one fetch for both");
        assertEquals(1, rig.urls.size());

        firstWants[0] = false;   // the first lookup was cancelled; the second is still waiting
        rig.fire();
        assertEquals(2, rig.urls.size(), "asked again for the one who still wants it");
        assertTrue(second.join().issued(), second.join().why());
    }

    @Test
    @DisplayName("a shared fetch stops only when none of its askers wants it, and a later asker starts a new one")
    void sharedFetchStopsWhenNobodyWantsIt() {
        Rig rig = new Rig();
        rig.answers.add(UNAVAILABLE);
        boolean[] wants = {true, true};
        CompletableFuture<Outcome> first = rig.fetcher.fetch(BASE, HOST, "Host",
            refused -> CompletableFuture.completedFuture(rig.proof), () -> wants[0]);
        rig.fetcher.fetch(BASE, HOST, "Host", refused -> CompletableFuture.completedFuture(rig.proof), () -> wants[1]);
        wants[0] = false;
        wants[1] = false;
        rig.fire();
        assertEquals("nobody is waiting for it any more", first.join().why());
        assertEquals(1, rig.urls.size(), "no further call");

        rig.answers.add(OK);
        CompletableFuture<Outcome> later = rig.fetch();
        assertNotSame(first, later);
        assertTrue(later.join().issued());
        assertEquals(2, rig.urls.size());
    }
}
