package games.brennan.dungeontrain.hack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * One decision Brennan made on a hack incident the player reported, as the relay's {@code /hacks/outcomes}
 * returns it. {@code decision} is keep, remove, warn, dismiss, or reply (his written reply with no verdict);
 * {@code fingerprint} and {@code message} (his written reply, if any) may be empty. {@code detected}: the player
 * never reported it, the item was only detected on them, so the outcome only marks the item, silently.
 * {@code itemName}: the reported item's display name as the relay stored it, or empty (an older relay, or a report
 * of no particular item); shown in the verdict line so the player knows which item it is about.
 */
public record HackOutcome(long id, long incidentId, String decision, String fingerprint, String message,
                          boolean detected, String itemName) {

    public HackOutcome(long id, long incidentId, String decision, String fingerprint, String message,
                       boolean detected) {
        this(id, incidentId, decision, fingerprint, message, detected, "");
    }

    public HackOutcome(long id, long incidentId, String decision, String fingerprint, String message) {
        this(id, incidentId, decision, fingerprint, message, false);
    }

    public HackOutcome(long id, long incidentId, String decision, String fingerprint) {
        this(id, incidentId, decision, fingerprint, "", false);
    }

    public boolean keep() {
        return "keep".equals(decision);
    }

    /** A written reply with no verdict: no verdict line, nothing marked. */
    public boolean isReplyOnly() {
        return "reply".equals(decision);
    }

    /** Whether {@code body} is the relay's outcomes reply ({@code {"outcomes":[...]}}), even an empty one. */
    public static boolean isReply(String body) {
        try {
            if (body == null || body.isBlank()) return false;
            JsonElement root = JsonParser.parseString(body);
            return root.isJsonObject() && root.getAsJsonObject().has("outcomes")
                && root.getAsJsonObject().get("outcomes").isJsonArray();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Parse {@code {"outcomes":[...]}}; bad entries are skipped. Pure. */
    public static List<HackOutcome> parse(String body) {
        List<HackOutcome> out = new ArrayList<>();
        if (body == null || body.isBlank()) return out;
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return out;
        JsonElement arr = root.getAsJsonObject().get("outcomes");
        if (arr == null || !arr.isJsonArray()) return out;
        for (JsonElement el : (JsonArray) arr) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            try {
                long id = o.get("id").getAsLong();
                long incident = o.has("incidentId") ? o.get("incidentId").getAsLong() : 0L;
                String decision = o.has("decision") ? o.get("decision").getAsString() : "";
                String fp = o.has("fingerprint") && !o.get("fingerprint").isJsonNull() ? o.get("fingerprint").getAsString() : "";
                String message = o.has("message") && !o.get("message").isJsonNull() ? o.get("message").getAsString() : "";
                boolean detected = o.has("detected") && o.get("detected").isJsonPrimitive()
                    && o.get("detected").getAsBoolean();
                String itemName = o.has("itemName") && o.get("itemName").isJsonPrimitive()
                    ? o.get("itemName").getAsString() : "";
                if (id > 0 && !decision.isEmpty()) {
                    out.add(new HackOutcome(id, incident, decision, fp, message, detected, itemName));
                }
            } catch (RuntimeException ignored) {
                // a malformed entry never hides the others
            }
        }
        return out;
    }
}
