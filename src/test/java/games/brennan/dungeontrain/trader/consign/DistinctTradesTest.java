package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DistinctTradesTest {

    private static JsonObject row(String id, String item, int count, String ask, String book) {
        String askJson = ask == null ? "null" : "[{\"id\":\"" + ask + "\",\"count\":12,\"hash\":\"1\"}]";
        String bookJson = book == null ? "null" : "\"" + book + "\"";
        return JsonParser.parseString("{\"id\":\"" + id + "\",\"item\":{\"id\":\"" + item + "\",\"count\":" + count
            + ",\"hash\":\"7\"},\"ask\":" + askJson + ",\"book\":" + bookJson + "}").getAsJsonObject();
    }

    private static List<String> ids(List<JsonObject> rows) {
        List<String> out = new ArrayList<>();
        for (JsonObject r : rows) out.add(r.get("id").getAsString());
        return out;
    }

    @Test
    void identicalTradesShowOnceInOrder() {
        List<JsonObject> rows = List.of(
            row("a", "minecraft:diamond_sword", 1, "minecraft:diamond", null),
            row("b", "minecraft:golden_apple", 3, "minecraft:emerald", null),
            row("c", "minecraft:diamond_sword", 1, "minecraft:diamond", null),
            row("d", "minecraft:golden_apple", 2, "minecraft:emerald", null));
        assertEquals(List.of("a", "b", "d"), ids(DistinctTrades.of(rows, null, 10)));
    }

    @Test
    void aDifferentNoteOrAskIsADifferentTrade() {
        List<JsonObject> rows = List.of(
            row("a", "minecraft:bow", 1, null, "anything shiny"),
            row("b", "minecraft:bow", 1, null, "food please"),
            row("c", "minecraft:bow", 1, "minecraft:emerald", "anything shiny"),
            row("d", "minecraft:bow", 1, null, "anything shiny"));
        assertEquals(List.of("a", "b", "c"), ids(DistinctTrades.of(rows, null, 10)));
    }

    @Test
    void theSelectedCopyStaysAndTheLimitHolds() {
        List<JsonObject> rows = List.of(
            row("a", "minecraft:bow", 1, null, "x"),
            row("b", "minecraft:bow", 1, null, "x"),
            row("c", "minecraft:arrow", 1, null, "x"),
            row("d", "minecraft:stick", 1, null, "x"));
        assertEquals(List.of("a", "b", "c"), ids(DistinctTrades.of(rows, "b", 3)));
        assertEquals(List.of("a", "c"), ids(DistinctTrades.of(rows, null, 2)));
    }

    @Test
    void theSelectedRowIsKeptWhenItComesAfterTheLimit() {
        List<JsonObject> rows = List.of(
            row("a", "minecraft:bow", 1, null, "x"),
            row("b", "minecraft:arrow", 1, null, "x"),
            row("c", "minecraft:stick", 1, null, "x"),
            row("d", "minecraft:apple", 1, null, "x"));
        assertEquals(List.of("a", "b", "d"), ids(DistinctTrades.of(rows, "d", 3)));
        assertEquals(List.of("a", "b", "c"), ids(DistinctTrades.of(rows, "zz", 3)));
    }

    @Test
    void aSelectedDuplicatePastTheLimitIsKept() {
        List<JsonObject> rows = List.of(
            row("a", "minecraft:bow", 1, null, "x"),
            row("b", "minecraft:arrow", 1, null, "x"),
            row("c", "minecraft:bow", 1, null, "x"));
        assertEquals(List.of("a", "c"), ids(DistinctTrades.of(rows, "c", 2)));
    }

    @Test
    void noRoomMeansNoRows() {
        assertEquals(List.of(), ids(DistinctTrades.of(List.of(row("a", "minecraft:bow", 1, null, "x")), "a", 0)));
    }

    @Test
    void reportReasonsMatchTheRelay() {
        assertEquals(List.of("scam", "spam", "sexual", "self_harm", "pii", "violence", "hate", "harassment",
            "illicit", "profanity"), ListingReportReason.ALL);
        assertEquals(false, ListingReportReason.isValid("other"));
        assertEquals(false, ListingReportReason.isValid(""));
        assertEquals(true, ListingReportReason.isValid("scam"));
    }
}
