package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveReversalsTest {

    // Engine -> health -> armour -> totem, and Engine -> speed -> totem: totem has two ways in.
    private static final PerkTree TREE = PerkTreeLoader.parse(new StringReader("""
        {"v":1,
         "classes":[{"id":"c7","name":"Tank","color":"#e8956a"},{"id":"c8","name":"Speedster","color":"#7fb4f0"}],
         "perks":[
          {"id":"root","cls":null,"name":"The Engine","desc":"","x":400,"y":400},
          {"id":"health","cls":"c7","name":"Health","desc":"","tier":1,"x":460,"y":486},
          {"id":"armour","cls":"c7","name":"Armour","desc":"","tier":2,"x":479,"y":599},
          {"id":"totem","cls":"c7","name":"Totem","desc":"","tier":3,"x":520,"y":640},
          {"id":"speed","cls":"c8","name":"Speed","desc":"","tier":1,"x":336,"y":483}],
         "links":[
          {"a":"root","b":"health","kind":"req","oneWay":false},
          {"a":"root","b":"speed","kind":"req","oneWay":false},
          {"a":"health","b":"armour","kind":"req","oneWay":false},
          {"a":"armour","b":"totem","kind":"req","oneWay":false},
          {"a":"speed","b":"totem","kind":"req","oneWay":false}]}
        """));
    private static final Predicate<String> BUILT = id -> true;
    private static final Map<String, Integer> CHAIN = Map.of("health", 1, "armour", 1, "totem", 1);

    private static ArchiveRecord record(ArchiveResetPrice price, boolean open) {
        return new ArchiveRecord(open ? Set.of(ArchiveProgram.RESET_PERKS.id()) : Set.of(), Map.of(), Map.of(),
            ArchivePrintRequest.NONE, 0, 0, price, 0);
    }

    private static ArchiveResetPrice apples(int n) {
        return new ArchiveResetPrice(0, n, List.of());
    }

    @AfterEach
    void reset() {
        ArchiveStore.resetForTests();
    }

    // ---- which levels can come off ----

    @Test
    void oneLevelComesOffAndTheRestStay() {
        ArchiveReversals.Applied out = ArchiveReversals.apply(TREE, Map.of("health", 5, "speed", 1), List.of("health"), BUILT);
        assertEquals(Map.of("health", 4, "speed", 1), out.levels());
        assertEquals(0, out.failed());
    }

    @Test
    void theLastLevelLocksThePerk() {
        assertEquals(Map.of(), ArchiveReversals.apply(TREE, Map.of("speed", 1), List.of("speed"), BUILT).levels());
    }

    @Test
    void aPerkAnotherHangsOnKeepsItsLastLevel() {
        assertEquals("armour", ArchiveReversals.neededBy(TREE, CHAIN, "health", BUILT).orElseThrow().id());
        assertEquals("totem", ArchiveReversals.neededBy(TREE, CHAIN, "armour", BUILT).orElseThrow().id());
        assertTrue(ArchiveReversals.neededBy(TREE, CHAIN, "totem", BUILT).isEmpty());
        assertFalse(ArchiveReversals.allowed(TREE, CHAIN, "armour", BUILT));
        assertTrue(ArchiveReversals.allowed(TREE, Map.of("health", 1, "armour", 2, "totem", 1), "armour", BUILT), "not its last");
    }

    @Test
    void anotherWayInFreesThePerk() {
        Map<String, Integer> both = Map.of("health", 1, "armour", 1, "totem", 1, "speed", 1);
        assertTrue(ArchiveReversals.allowed(TREE, both, "armour", BUILT));
        assertTrue(ArchiveReversals.allowed(TREE, both, "speed", BUILT));
    }

    @Test
    void aPerkAlreadyCutOffHoldsNothingBack() {
        assertTrue(ArchiveReversals.allowed(TREE, Map.of("health", 1, "totem", 1), "health", BUILT));
    }

    @Test
    void aChainComesOffFromTheEnd() {
        assertEquals(Map.of("health", 1), ArchiveReversals.apply(TREE, CHAIN, List.of("totem", "armour"), BUILT).levels());
        ArchiveReversals.Applied wrongWay = ArchiveReversals.apply(TREE, CHAIN, List.of("armour", "totem"), BUILT);
        assertEquals(Map.of("health", 1, "armour", 1), wrongWay.levels());
        assertEquals(1, wrongWay.failed());
    }

    @Test
    void lockedUnknownAndEnginePerksCantBeReversed() {
        assertFalse(ArchiveReversals.allowed(TREE, CHAIN, "speed", BUILT));
        assertFalse(ArchiveReversals.allowed(TREE, Map.of("gone", 2), "gone", BUILT));
        assertFalse(ArchiveReversals.allowed(TREE, Map.of("root", 1), "root", BUILT));
        assertFalse(ArchiveReversals.allowed(TREE, Map.of("health", 1), "health", id -> false), "not in this build");
    }

    // ---- booking one ----

    @Test
    void aBookingSpendsOneApple() {
        ArchiveResetPrice after = ArchiveResetEvents.reversalRecord(record(apples(3), true), false, TREE, CHAIN, "totem", BUILT)
            .orElseThrow().reset();
        assertEquals(2, after.apples());
        assertEquals(List.of("totem"), after.reversals());
        assertFalse(after.booked());
    }

    @Test
    void aBookingIsRefusedWhenItMayNotBeMade() {
        assertTrue(ArchiveResetEvents.reversalRecord(record(apples(0), true), false, TREE, CHAIN, "totem", BUILT).isEmpty(), "no apple");
        assertTrue(ArchiveResetEvents.reversalRecord(record(apples(3), false), false, TREE, CHAIN, "totem", BUILT).isEmpty(), "locked");
        assertTrue(ArchiveResetEvents.reversalRecord(record(apples(3), true), true, TREE, CHAIN, "totem", BUILT).isEmpty(), "Free Play");
        assertTrue(ArchiveResetEvents.reversalRecord(record(apples(3), true), false, TREE, CHAIN, "armour", BUILT).isEmpty(), "needed");
        ArchiveResetPrice all = new ArchiveResetPrice(1, 3, List.of(), true, 40);
        assertTrue(ArchiveResetEvents.reversalRecord(record(all, true), false, TREE, CHAIN, "totem", BUILT).isEmpty(), "all booked");
    }

    @Test
    void aBookingCountsTheOnesBeforeIt() {
        ArchiveRecord one = ArchiveResetEvents.reversalRecord(record(apples(3), true), false, TREE, CHAIN, "totem", BUILT).orElseThrow();
        assertTrue(ArchiveResetEvents.reversalRecord(one, false, TREE, CHAIN, "totem", BUILT).isEmpty(), "its only level is going");
        assertEquals(List.of("totem", "armour"), ArchiveResetEvents.reversalRecord(one, false, TREE, CHAIN, "armour", BUILT)
            .orElseThrow().reset().reversals());
    }

    // ---- the apples ----

    @Test
    void bookingEverythingGivesTheReversalsApplesBack() {
        ArchiveResetPrice two = apples(6).withReversal("totem").withReversal("health");
        assertEquals(4, two.apples());
        ArchiveResetPrice all = two.withBooked(40);
        assertTrue(all.booked());
        assertEquals(List.of(), all.reversals());
        assertEquals(2, all.apples(), "4 paid for the reset, the 2 reversals' come back");
    }

    @Test
    void onlyFailedReversalsGiveTheirAppleBackAtDeath() {
        ArchiveResetPrice two = apples(2).withReversal("totem").withReversal("health");
        assertEquals(0, two.afterReversals(0).apples());
        assertEquals(1, two.afterReversals(1).apples());
        assertEquals(List.of(), two.afterReversals(1).reversals());
        assertSame(ArchiveResetPrice.NONE, ArchiveResetPrice.NONE.afterReversals(1));
    }

    @Test
    void handingInMoreKeepsWhatIsBooked() {
        ArchiveResetPrice one = apples(1).withReversal("totem");
        assertEquals(List.of("totem"), one.withApples(2).reversals());
        assertSame(one, one.withReversal("health"), "no apple left");
    }

    @Test
    void anOlderCopyNeverBringsApplesOrReversalsBack() {
        ArchiveResetPrice paid = apples(1);
        ArchiveResetPrice booked = paid.withReversal("totem");
        ArchiveResetPrice settled = booked.afterReversals(0);
        assertEquals(booked, paid.newerOf(booked));
        assertEquals(booked, booked.newerOf(paid));
        assertEquals(settled, booked.newerOf(settled));
        assertEquals(settled, settled.newerOf(booked));
    }

    @Test
    void reversalsSurviveSavingAndTheScreensPacket(@TempDir Path dir) {
        ArchiveStore.useDirectoryForTests(dir);
        UUID id = UUID.randomUUID();
        ArchiveResetPrice price = apples(3).withReversal("totem").withReversal("totem");
        ArchiveStore.save(id, record(price, true));
        ArchiveStore.flush();
        ArchiveStore.evict(id);
        assertEquals(price, ArchiveStore.read(id).reset());

        ArchiveState.Reset sent = new ArchiveState.Reset(40, 1, 4, 0, 1, List.of(), false, false, 1, price.reversals());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sent.write(buf);
        assertEquals(sent, ArchiveState.Reset.read(buf));
        assertEquals(0, buf.readableBytes());
    }
}
