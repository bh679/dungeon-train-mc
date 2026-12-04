package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One row per trade in a trader's list: listings that sell the same item (id, count and components)
 * for the same ask and the same note are the same trade, whoever listed them, and only the first in
 * the trader's own order is shown. When it sells, the next copy takes its place. The row the viewer has
 * selected is always kept. Pure, for tests.
 */
public final class DistinctTrades {

    private DistinctTrades() {}

    /** The first {@code limit} distinct trades of {@code rows}, in order; {@code keepId}'s row is always kept. */
    public static List<JsonObject> of(List<JsonObject> rows, String keepId, int limit) {
        if (limit <= 0) return List.of();
        List<JsonObject> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JsonObject kept = null;
        for (JsonObject row : rows) {
            boolean keep = keepId != null && keepId.equals(ConsignmentView.str(row, "id"));
            boolean distinct = seen.add(key(row));
            if (keep) {
                kept = row;
                if (out.size() < limit) out.add(row);
            } else if (distinct && out.size() < limit) {
                out.add(row);
            }
        }
        // The kept row came after the list filled: it takes the last place that isn't it.
        if (kept != null && !out.contains(kept)) {
            out.set(out.size() - 1, kept);
        }
        return out;
    }

    /** What makes two listings the same trade. */
    static String key(JsonObject row) {
        StringBuilder k = new StringBuilder();
        k.append(stack(row.get("item"))).append('|').append(ConsignmentView.num(row, "price")).append('|');
        JsonElement ask = row.get("ask");
        if (ask != null && ask.isJsonArray()) {
            for (JsonElement e : (JsonArray) ask) k.append(stack(e)).append(',');
        }
        k.append('|').append(ConsignmentView.str(row, "book"));
        return k.toString();
    }

    private static String stack(JsonElement e) {
        if (e == null || !e.isJsonObject()) return "";
        JsonObject o = e.getAsJsonObject();
        return ConsignmentView.str(o, "id") + "x" + ConsignmentView.str(o, "count") + "#" + ConsignmentView.str(o, "hash");
    }
}
