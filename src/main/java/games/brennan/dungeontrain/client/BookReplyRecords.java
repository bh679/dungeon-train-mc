package games.brennan.dungeontrain.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The records {@link BookReplyStore} keeps, and their file shape: replies signed per chain, and the reply
 * letters already held, oldest first. At {@link #MAX_HELD} the oldest held id makes room for the new one.
 * Pure: no files, no game.
 */
final class BookReplyRecords {

    static final int MAX_HELD = 10_000;

    final Map<Integer, Integer> counts = new LinkedHashMap<>();
    final Set<Integer> held = new LinkedHashSet<>();

    /** Parse a saved file. Throws on anything that is not the file's shape, so the caller can fall back. */
    static BookReplyRecords parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) throw new IllegalArgumentException("not an object");
        JsonObject o = root.getAsJsonObject();
        BookReplyRecords r = new BookReplyRecords();
        if (o.has("replies") && o.get("replies").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("replies").entrySet()) {
                int id = Integer.parseInt(e.getKey());
                int n = e.getValue().getAsInt();
                if (id > 0 && n > 0) r.counts.put(id, n);
            }
        }
        if (o.has("heldMail") && o.get("heldMail").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("heldMail")) r.markHeld(e.getAsInt());
        }
        return r;
    }

    String toJson() {
        JsonObject o = new JsonObject();
        JsonObject replies = new JsonObject();
        counts.forEach((k, v) -> replies.addProperty(Integer.toString(k), v));
        o.add("replies", replies);
        JsonArray arr = new JsonArray();
        held.forEach(arr::add);
        o.add("heldMail", arr);
        return o.toString();
    }

    /** True when {@code id} is newly held. Past the cap, the oldest held id is dropped. */
    boolean markHeld(int id) {
        if (id <= 0 || !held.add(id)) return false;
        Iterator<Integer> it = held.iterator();
        while (held.size() > MAX_HELD && it.hasNext()) {
            it.next();
            it.remove();
        }
        return true;
    }
}
