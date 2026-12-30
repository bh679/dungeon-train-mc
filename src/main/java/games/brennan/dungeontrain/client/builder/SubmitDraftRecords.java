package games.brennan.dungeontrain.client.builder;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.builder.relay.SubmitNote;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Submit for Review answers the relay has not confirmed yet, by the build's relay id, oldest first —
 * what {@link SubmitDraftStore} keeps, and its file shape.
 *
 * <p>An answer is put here the moment Submit is pressed and leaves when the relay is seen to hold it
 * ({@link #settled}). In between, it is what the question screen opens with ({@link #pick}), so a
 * submit the relay never received does not cost the author their writing.</p>
 *
 * <p>Immutable: every change returns a new instance, and the same instance when nothing changed, so
 * the store can tell whether there is anything to write. Pure: no files, no game.</p>
 */
final class SubmitDraftRecords {

    /** Builds remembered at once. Past it the oldest goes: a draft that old was abandoned. */
    static final int MAX_DRAFTS = 50;

    static final SubmitDraftRecords EMPTY = new SubmitDraftRecords(Map.of());

    private final Map<Integer, SubmitNote> drafts;

    private SubmitDraftRecords(Map<Integer, SubmitNote> drafts) {
        this.drafts = Collections.unmodifiableMap(drafts);
    }

    int size() {
        return drafts.size();
    }

    /** The saved answers for {@code relayId}, or null when there are none. */
    SubmitNote get(int relayId) {
        return drafts.get(relayId);
    }

    /** What the question screen should open with: the saved answers when there are any, else the relay's. */
    SubmitNote pick(int relayId, SubmitNote relayNote) {
        SubmitNote draft = drafts.get(relayId);
        if (draft != null) return draft;
        return relayNote == null ? SubmitNote.EMPTY : relayNote;
    }

    /**
     * Remember {@code note} for {@code relayId} as the newest draft. An empty note is nothing to lose,
     * so it removes whatever was saved instead.
     */
    SubmitDraftRecords with(int relayId, SubmitNote note) {
        if (relayId <= 0) return this;
        if (note == null || note.isEmpty()) return without(relayId);
        if (note.equals(drafts.get(relayId)) && isNewest(relayId)) return this;
        Map<Integer, SubmitNote> next = new LinkedHashMap<>(drafts);
        next.remove(relayId);
        next.put(relayId, note);
        Iterator<Integer> oldest = next.keySet().iterator();
        while (next.size() > MAX_DRAFTS && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
        return new SubmitDraftRecords(next);
    }

    SubmitDraftRecords without(int relayId) {
        if (!drafts.containsKey(relayId)) return this;
        Map<Integer, SubmitNote> next = new LinkedHashMap<>(drafts);
        next.remove(relayId);
        return new SubmitDraftRecords(next);
    }

    /**
     * The relay's listing says this about one build: drop its draft when the submit is seen to have
     * landed — the relay holds the same answers, or the build is out for review.
     */
    SubmitDraftRecords settled(int relayId, SubmitNote relayNote, boolean published) {
        SubmitNote draft = drafts.get(relayId);
        if (draft == null) return this;
        return published || draft.equals(relayNote) ? without(relayId) : this;
    }

    private boolean isNewest(int relayId) {
        Integer last = null;
        for (Integer id : drafts.keySet()) last = id;
        return last != null && last == relayId;
    }

    /** Parse a saved file. Throws on anything that is not the file's shape, so the caller can fall back. */
    static SubmitDraftRecords parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) throw new IllegalArgumentException("not an object");
        JsonObject o = root.getAsJsonObject();
        SubmitDraftRecords records = EMPTY;
        if (!o.has("drafts") || !o.get("drafts").isJsonObject()) return records;
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("drafts").entrySet()) {
            JsonObject d = e.getValue().getAsJsonObject();
            records = records.with(Integer.parseInt(e.getKey()),
                    new SubmitNote(text(d, "redstone"), text(d, "loot"), text(d, "notes")));
        }
        return records;
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    String toJson() {
        JsonObject all = new JsonObject();
        drafts.forEach((id, note) -> {
            JsonObject d = new JsonObject();
            d.addProperty("redstone", note.redstone());
            d.addProperty("loot", note.loot());
            d.addProperty("notes", note.notes());
            all.add(Integer.toString(id), d);
        });
        JsonObject o = new JsonObject();
        o.add("drafts", all);
        return o.toString();
    }
}
