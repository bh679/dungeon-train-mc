package games.brennan.dungeontrain.hack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * One decision Brennan made on a hack incident the player reported, as the relay's {@code /hacks/outcomes}
 * returns it. {@code decision} is keep, remove, warn or dismiss; {@code fingerprint} may be empty.
 */
public record HackOutcome(long id, long incidentId, String decision, String fingerprint) {

    public boolean keep() {
        return "keep".equals(decision);
    }

    /** Parse {@code {"outcomes":[...]}}; bad entries are skipped. Pure. */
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
                if (id > 0 && !decision.isEmpty()) out.add(new HackOutcome(id, incident, decision, fp));
            } catch (RuntimeException ignored) {
                // a malformed entry never hides the others
            }
        }
        return out;
    }
}
