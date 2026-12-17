package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A nap carries the market record of its world, and the world it wakes in goes on from it. */
class MarketHandOverTest {

    private static final UUID ALEX = UUID.fromString("11111111-2222-4333-8444-555555555555");

    /** One world's market: its ledger, a client on the relay, and the stamp on its player. */
    private final class World {
        final Path dir;
        final MarketLedger ledger;
        final MarketClient client;
        String stampWorld;
        long stampSeq;

        World(String name, MarketHandOver market, String stampWorld, long stampSeq) {
            dir = root.resolve(name).resolve("data");
            ledger = MarketLedger.load(dir, null, market == null ? null : new MarketHandOver.Carried(ALEX, market));
            client = new MarketClient(() -> url, ledger, () -> 0L, new long[0]);
            this.stampWorld = stampWorld;
            this.stampSeq = stampSeq;
            open.add(this);
        }

        /** Save the player, then send, as every trade does. */
        MarketClient.Reply trade(String idem) {
            return trade("list", idem);
        }

        MarketClient.Reply trade(String kind, String idem) {
            stampSeq = ledger.nextSeq(ALEX, stampSeq);
            stampWorld = ledger.worldId();
            ledger.record(ALEX, stampSeq);
            return send(kind, idem);
        }

        MarketClient.Reply send(String idem) {
            return send("list", idem);
        }

        MarketClient.Reply send(String kind, String idem) {
            JsonObject b = new JsonObject();
            b.addProperty("idem", idem);
            return client.mutate("/market/" + kind, b).join();
        }

        MarketLedger.Admission admission() {
            return ledger.admits(ALEX, stampWorld, stampSeq);
        }

        World wakeAs(String name) {
            return wake(name, ledger.handOver(ALEX));
        }

        World wake(String name, MarketHandOver market) {
            return new World(name, market, stampWorld, stampSeq);
        }
    }

    @TempDir Path root;
    private FakeMarketRelay relay;
    private String url;
    private final List<World> open = new ArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        relay = new FakeMarketRelay();
        url = relay.url();
    }

    @AfterEach
    void tearDown() {
        open.forEach(w -> {
            w.client.shutdown();
            w.ledger.close(java.time.Duration.ofSeconds(1));
        });
        relay.close();
    }

    private World first() {
        return new World("first", null, "", 0);
    }

    @Test
    void theMarketIsOpenAfterARestAndAnother() {
        World w = first();
        assertTrue(w.trade("a").ok());
        World second = w.wakeAs("second");
        assertEquals(MarketLedger.Admission.OPEN, second.admission());
        assertTrue(second.trade("b").ok());
        World third = second.wakeAs("third");
        assertEquals(MarketLedger.Admission.OPEN, third.admission());
        assertTrue(third.trade("c").ok());
        assertNotEquals(second.ledger.run(), third.ledger.run());
    }

    @Test
    void aPlayerWhoNeverTradedCanTradeAfterARest() {
        World second = first().wakeAs("second");
        assertEquals(MarketLedger.Admission.OPEN, second.admission());
        assertTrue(second.trade("a").ok());
    }

    @ParameterizedTest
    @CsvSource({"list,landed", "list,refused", "list,never arrived", "buy,landed", "buy,refused", "buy,never arrived",
        "offer,landed", "offer,refused", "offer,never arrived"})
    void aWaitingTradeSettlesOnce(String kind, String what) {
        World w = first();
        w.trade("before");
        relay.refusal = what.equals("refused") ? "no_listing" : null;
        if (what.equals("never arrived")) relay.loseNextRequest = true;
        else relay.loseNextAnswer = true;
        assertEquals(MarketEscrows.Verdict.KEEP, MarketEscrows.verdict(w.trade(kind, "waiting"), false));
        World woken = w.wakeAs("woken");
        assertEquals(MarketLedger.Admission.OPEN, woken.admission());
        assertEquals(what.equals("refused") ? MarketEscrows.Verdict.REFUND : MarketEscrows.Verdict.DROP,
            MarketEscrows.verdict(woken.send(kind, "waiting"), true));
        assertEquals(1, relay.timesRun("waiting"));
        relay.refusal = null;
        assertTrue(woken.trade("after").ok());
    }

    @Test
    void aSecondCopyCannotTradeHoweverMuchItCounts() {
        World w = first();
        w.trade("a");
        MarketHandOver nap = w.ledger.handOver(ALEX);
        World life = w.wake("life", nap);
        World copy = w.wake("copy", nap);
        assertTrue(life.trade("b").ok());
        for (int i = 0; i < 50; i++) copy.ledger.next(); // calls that never arrived
        assertTrue(copy.trade("c").worldClosed());
        assertEquals(0, relay.timesRun("c"));
        assertTrue(copy.ledger.isClosed());
        assertTrue(life.trade("d").ok(), "and the life it copied goes on");
    }

    @Test
    void theNappedWorldSendsNothingMore() throws Exception {
        World w = first();
        w.trade("a");
        MarketHandOver nap = w.ledger.handOver(ALEX);
        MarketClient.Reply r = w.send("late");
        assertTrue(r.retryable(), "no answer: the trade stays waiting, it is not refunded");
        assertEquals(0, relay.timesRun("late"));
        assertEquals(nap.counter(), w.ledger.counter());
        assertTrue(w.wake("woken", nap).trade("late").ok());
        assertTrue(Files.readString(w.dir.resolve(MarketLedger.FILE)).contains("\"closed\":false"));
    }

    @Test
    void aRestThatWasNotSavedLeavesTheMarketOpen() {
        World w = first();
        w.ledger.handOver(ALEX);
        w.ledger.takeBack();
        assertTrue(w.trade("a").ok());
    }

    @Test
    void wakingTwiceInOneWorldKeepsItsLedger() {
        World w = first();
        w.trade("a");
        MarketHandOver nap = w.ledger.handOver(ALEX);
        World woken = w.wake("woken", nap);
        woken.trade("b");
        MarketLedger again = MarketLedger.load(woken.dir, woken.ledger.worldId(), new MarketHandOver.Carried(ALEX, nap));
        assertEquals(woken.ledger.counter(), again.counter());
        assertEquals(woken.ledger.run(), again.run());
        assertEquals(woken.ledger.base(), again.base());
    }

    @Test
    void whatWasClosedStaysClosed() {
        World w = first();
        w.trade("a");
        long old = w.stampSeq;
        w.trade("b");
        w.stampSeq = old; // an older player file
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, w.admission());
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, w.wakeAs("second").admission());
        w.ledger.markClosed();
        assertEquals(MarketLedger.Admission.WORLD_CLOSED, w.wakeAs("third").admission());
        assertEquals(MarketLedger.Admission.WORLD_CLOSED, w.wake("fourth", MarketHandOver.SHUT).admission());
    }

    @Test
    void anOlderPlayerFileIsStillOlderAfterTheRest() {
        World w = first();
        w.trade("a");
        long old = w.stampSeq;
        w.trade("b");
        w.stampSeq = old;
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, w.wakeAs("second").admission());
    }

    @Test
    void itReadsBackAndAPartRecordIsClosed() {
        MarketHandOver m = new MarketHandOver("ab".repeat(16), 7, false, true, 3);
        assertEquals(m, MarketHandOver.fromTag(m.toTag()));
        assertEquals(MarketHandOver.SHUT, MarketHandOver.fromTag(MarketHandOver.SHUT.toTag()));
        for (String key : m.toTag().getAllKeys().stream().filter(k -> !k.toLowerCase().contains("closed")).toList()) {
            CompoundTag t = m.toTag();
            t.remove(key);
            assertEquals(MarketHandOver.SHUT, MarketHandOver.fromTag(t), key);
        }
    }

    @Test
    void aSaveFolderIsReadWithoutChangingIt() throws Exception {
        World w = first();
        w.trade("a");
        w.ledger.flush();
        Path level = w.dir.getParent();
        mark(level, w.ledger.worldId());
        String before = Files.readString(w.dir.resolve(MarketLedger.FILE));
        assertEquals(w.ledger.handOver(ALEX), MarketHandOver.read(level, ALEX));
        assertEquals(before, Files.readString(w.dir.resolve(MarketLedger.FILE)));

        mark(level, "cd".repeat(16));
        assertTrue(MarketHandOver.read(level, ALEX).closed(), "another world's ledger");
        Files.writeString(w.dir.resolve(MarketLedger.FILE), "{half");
        assertEquals(MarketHandOver.SHUT, MarketHandOver.read(level, ALEX));
        Files.delete(w.dir.resolve(MarketLedger.FILE));
        assertEquals(MarketHandOver.SHUT, MarketHandOver.read(level, ALEX));
        Files.delete(w.dir.resolve(MarketWorldMark.NAME + ".dat"));
        assertNull(MarketHandOver.read(level, ALEX), "a world that never ran the market");
        assertFalse(Files.exists(w.dir.resolve(MarketLedger.FILE)));
    }

    private static void mark(Path level, String id) throws IOException {
        CompoundTag data = new CompoundTag();
        data.putString("worldId", id);
        CompoundTag file = new CompoundTag();
        file.put("data", data);
        NbtIo.writeCompressed(file, level.resolve("data").resolve(MarketWorldMark.NAME + ".dat"));
    }
}
