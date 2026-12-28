package games.brennan.dungeontrain.train.visits;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who has been aboard: one visit per player, what the relay still has to hear, and the order it reads in. */
class VisitLogTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final VisitLog.Visitor ANNA = new VisitLog.Visitor(A, "Anna"), BO = new VisitLog.Visitor(B, "Bo");

    private static VisitRecord only(VisitLog log) {
        List<VisitLog.Line> lines = log.lines(A);
        assertEquals(1, lines.size());
        return lines.getFirst().visit();
    }

    private static VisitRecord past(long ts, String uuid, String name) {
        return new VisitRecord("", ts, uuid, name, 0, 0, 0, 0, 0, false, "", "", "", "", "", "");
    }

    @Test
    void walkingInAndOutIsOneVisitFromTheFirstTime() {
        VisitLog log = new VisitLog();
        log.enter(ANNA, 100);
        log.enter(ANNA, 900);
        assertEquals(100, only(log).ts());
    }

    @Test
    void coalTakenBackIsNotCounted() {
        VisitLog log = new VisitLog();
        log.fuel(ANNA, 1, 5);
        log.fuel(ANNA, 2, -2);
        assertEquals(3, only(log).fuel());
        log.fuel(ANNA, 3, -10);
        assertEquals(0, only(log).fuel());
        log.fuel(ANNA, 4, 1);
        assertEquals(1, only(log).fuel());
    }

    @Test
    void anItemPutBackWasNeverTaken() {
        VisitLog log = new VisitLog();
        log.items(ANNA, 1, Map.of("minecraft:bread", -4, "minecraft:stick", 2));
        log.items(ANNA, 2, Map.of("minecraft:bread", 4));
        VisitRecord v = only(log);
        assertEquals(0, v.took());
        assertEquals("", v.tookItem());
        assertEquals(2, v.gave());
        assertEquals("minecraft:stick", v.gaveItem());
    }

    @Test
    void theAreaNeedsMostOfSeveralChanges() {
        VisitLog log = new VisitLog();
        for (int i = 0; i < 3; i++) log.block(ANNA, 1, true, "minecraft:oak_planks", "walls");
        assertEquals("", only(log).area());
        log.block(ANNA, 1, true, "minecraft:oak_planks", "walls");
        assertEquals("walls", only(log).area());
        for (int i = 0; i < 3; i++) log.block(ANNA, 1, true, "minecraft:torch", "");
        assertEquals("", only(log).area());
        assertEquals("minecraft:oak_planks", only(log).block());
    }

    @Test
    void sendsEachChangeOnceAndAgainAfterAFailedCall() {
        VisitLog log = new VisitLog();
        log.enter(ANNA, 1);
        JsonArray first = log.takeUnsent();
        assertEquals(1, first.size());
        assertTrue(log.takeUnsent().isEmpty());
        log.enter(ANNA, 2);
        assertTrue(log.takeUnsent().isEmpty(), "coming back aboard changes nothing");
        log.fuel(ANNA, 3, 2);
        log.putBack(first);
        JsonArray again = log.takeUnsent();
        assertEquals(1, again.size());
        assertEquals(first.get(0).getAsJsonObject().get("key"), again.get(0).getAsJsonObject().get("key"));
        assertEquals(2, again.get(0).getAsJsonObject().get("fuel").getAsInt());
    }

    @Test
    void aCallTakesNoMoreThanTheRelayDoes() {
        VisitLog log = new VisitLog();
        for (int i = 0; i < 40; i++) log.enter(new VisitLog.Visitor(new UUID(1, i), "P" + i), i);
        assertEquals(VisitLog.MAX_PER_CALL, log.takeUnsent().size());
        assertEquals(40 - VisitLog.MAX_PER_CALL, log.takeUnsent().size());
    }

    @Test
    void withoutConsentNobodyIsNamed() {
        VisitLog log = new VisitLog();
        log.enter(new VisitLog.Visitor(A, ""), 1);
        JsonObject sent = log.takeUnsent().get(0).getAsJsonObject();
        assertFalse(sent.has("uuid"));
        assertFalse(sent.has("name"));
        assertTrue(log.lines(A).getFirst().mine(), "their own line is still theirs on this server");
    }

    @Test
    void readsOldestFirstAcrossWorldsAndKeepsTheNewest() {
        VisitLog log = new VisitLog();
        log.seed(List.of(past(10, "0000000000000000000000000000000a", "Anna"), past(20, "", "")));
        log.enter(BO, 30);
        assertEquals(List.of(10L, 20L, 30L), log.lines(A).stream().map(l -> l.visit().ts()).toList());
        assertEquals(List.of(true, false, false), log.lines(A).stream().map(VisitLog.Line::mine).toList());

        List<VisitRecord> full = new ArrayList<>();
        for (int i = 0; i < VisitRecord.MAX_VISITS; i++) full.add(past(i, "", ""));
        log.seed(full);
        List<VisitLog.Line> lines = log.lines(B);
        assertEquals(VisitRecord.MAX_VISITS, lines.size());
        assertTrue(lines.stream().anyMatch(VisitLog.Line::mine));
        assertEquals(1, lines.getFirst().visit().ts());
    }

    @Test
    void parsesWhatARelaySends() {
        assertEquals(List.of(), VisitRecord.parseAll(new JsonObject()));
        List<VisitRecord> got = VisitRecord.parseAll(JsonParser.parseString("""
                {"visits":[{"ts":5,"uuid":"ab","name":"Anna","fuel":3,"placed":2,"block":"minecraft:chest"},
                 {"ts":6,"uuid":"","name":"","past":"death"},"junk",{"ts":"soon","fuel":-4,"block":"no id","died":null}]}""").getAsJsonObject());
        assertEquals(3, got.size());
        assertEquals(3, got.get(0).fuel());
        assertEquals("minecraft:chest", got.get(0).block());
        assertEquals(VisitRecord.PAST_DEATH, got.get(1).past());
        assertEquals(past(0, "", ""), got.get(2));
    }
}
