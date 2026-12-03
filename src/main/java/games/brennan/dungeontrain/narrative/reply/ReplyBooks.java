package games.brennan.dungeontrain.narrative.reply;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.narrative.SharedBookPool;
import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashMap;

/**
 * Reply books as the relay serves them: an ordinary {@link PoolBook} plus where it sits in its chain.
 *
 * <p>Every reply this server has heard about is remembered by pool id, so
 * {@link SharedBookPool#buildStack} can stamp its chain source ({@link ReplyTag#stampSource}) whichever
 * path builds the book: loot, the mailbox, or a portal shelf.</p>
 */
public final class ReplyBooks {

    /** A reply: its book, the book it answers, and the original its chain started from. */
    public record ReplyBook(PoolBook book, int replyTo, int rootId, String rootTitle, long ts) {
        public int id() {
            return book.id();
        }
    }

    /** Bounded: a long session hears about many replies, and each entry is small. */
    static final int MAX_KNOWN = 2000;

    /** Least recently used first: a full table drops its oldest entry, never the whole table. */
    private static final Map<Integer, ReplyBook> KNOWN = Collections.synchronizedMap(
        new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, ReplyBook> eldest) {
                return size() > MAX_KNOWN;
            }
        });

    private ReplyBooks() {}

    /** One reply from the relay's JSON, or null when it is not a well-formed reply. */
    static ReplyBook parse(JsonObject o) {
        PoolBook book = SharedBookPool.parseBook(o);
        if (book == null) return null;
        int replyTo = intField(o, "replyTo");
        int rootId = intField(o, "rootId");
        if (replyTo <= 0 || rootId <= 0) return null;
        String rootTitle = o.has("rootTitle") && o.get("rootTitle").isJsonPrimitive()
                ? o.get("rootTitle").getAsString() : "";
        long ts = 0L;
        if (o.has("ts") && o.get("ts").isJsonPrimitive()) {
            try {
                ts = o.get("ts").getAsLong();
            } catch (RuntimeException ignored) {
                // keep 0
            }
        }
        return new ReplyBook(book, replyTo, rootId, rootTitle, ts);
    }

    /** Whether {@code body} is a JSON object carrying a {@code books} array (the reply endpoints' shape). */
    static boolean hasBooksArray(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            return root.isJsonObject() && root.getAsJsonObject().has("books")
                    && root.getAsJsonObject().get("books").isJsonArray();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The {@code books} array of a relay response, parsed and remembered. Never throws. */
    static List<ReplyBook> parseResponse(String body) {
        List<ReplyBook> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("books")) return out;
            JsonArray arr = root.getAsJsonObject().getAsJsonArray("books");
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                ReplyBook r = parse(e.getAsJsonObject());
                if (r != null) out.add(r);
            }
        } catch (RuntimeException ignored) {
            // malformed body → nothing; the caller keeps what it had
        }
        remember(out);
        return out;
    }

    static void remember(List<ReplyBook> replies) {
        for (ReplyBook r : replies) KNOWN.put(r.id(), r);
    }

    static boolean isKnown(int bookId) {
        return KNOWN.containsKey(bookId);
    }

    static int knownCount() {
        return KNOWN.size();
    }

    /**
     * The mail answer's {@code next} cursor: pass it as {@code afterId} for the next page of the SAME pass;
     * 0 on the last page, or from a relay too old to page.
     */
    static int nextCursor(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            return root.isJsonObject() ? Math.max(0, intField(root.getAsJsonObject(), "next")) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** The peek answer's {@code digest}, or null when it has none. */
    static String digest(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return null;
            JsonElement d = root.getAsJsonObject().get("digest");
            return d != null && d.isJsonPrimitive() ? d.getAsString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Stamp {@code stack}'s chain source when {@code bookId} is a reply this server knows. */
    public static void stampIfReply(ItemStack stack, int bookId) {
        ReplyBook r = KNOWN.get(bookId);
        if (r != null) ReplyTag.stampSource(stack, r.rootId(), r.rootTitle());
    }

    static void clear() {
        KNOWN.clear();
    }

    private static int intField(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) return 0;
        try {
            return o.get(key).getAsInt();
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
