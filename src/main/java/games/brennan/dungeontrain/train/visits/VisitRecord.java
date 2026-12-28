package games.brennan.dungeontrain.train.visits;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * One player's visit to a drifting build, as facts: what they changed, left, took and fed it, and whether
 * they died there. The Logbook on its Drifting Engine Block turns it into a sentence ({@link VisitSentence})
 * in the reader's own language, so no written line is ever stored or sent.
 *
 * @param key      random id of the visit, so sending it again updates it; "" on one that came with a lease
 * @param ts       when they came aboard, epoch ms
 * @param uuid     dashless uuid, "" for a player without network consent
 * @param name     player name, "" alongside an empty uuid
 * @param fuel     coal they added and did not take back
 * @param area     {@code floor} / {@code walls} / {@code roof} when most of their changes were there, else ""
 * @param block    the block they placed (or broke) most, "" for none
 * @param gaveItem the item they left most of, {@code tookItem} the one they took most of
 * @param killer   entity type that killed them, "" when nothing did or it was a player
 * @param past     {@code edit} / {@code death} on a line from before visits were kept, else ""
 */
public record VisitRecord(String key, long ts, String uuid, String name, int fuel, int placed, int broken,
                          int gave, int took, boolean died, String area, String block, String gaveItem,
                          String tookItem, String killer, String past) {

    public static final String PAST_EDIT = "edit", PAST_DEATH = "death";
    /** The most visits a Logbook holds, the same number the relay keeps. */
    public static final int MAX_VISITS = 100;
    private static final int MAX_ID_LENGTH = 64;

    /** The form {@code /carriages/heartbeat} and {@code /carriages/return} take: zero and empty fields left out. */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("key", key);
        o.addProperty("ts", ts);
        put(o, "uuid", uuid);
        put(o, "name", name);
        put(o, "fuel", fuel);
        put(o, "placed", placed);
        put(o, "broken", broken);
        put(o, "gave", gave);
        put(o, "took", took);
        if (died) o.addProperty("died", true);
        put(o, "area", area);
        put(o, "block", block);
        put(o, "gaveItem", gaveItem);
        put(o, "tookItem", tookItem);
        put(o, "killer", killer);
        return o;
    }

    private static void put(JsonObject o, String field, String value) {
        if (!value.isEmpty()) o.addProperty(field, value);
    }

    private static void put(JsonObject o, String field, int value) {
        if (value > 0) o.addProperty(field, value);
    }

    /**
     * The {@code visits} list off a lease, oldest first. Forgiving: a relay too old to send one gives an empty
     * list, and an entry or field that makes no sense is dropped rather than shown.
     */
    public static List<VisitRecord> parseAll(JsonObject lease) {
        if (!lease.has("visits") || !lease.get("visits").isJsonArray()) return List.of();
        JsonArray visits = lease.getAsJsonArray("visits");
        List<VisitRecord> out = new ArrayList<>(visits.size());
        for (JsonElement el : visits) {
            if (el.isJsonObject()) out.add(parse(el.getAsJsonObject()));
        }
        return List.copyOf(out.subList(Math.max(0, out.size() - MAX_VISITS), out.size()));
    }

    private static VisitRecord parse(JsonObject o) {
        return new VisitRecord("", number(o, "ts"), text(o, "uuid"), text(o, "name"), count(o, "fuel"),
                count(o, "placed"), count(o, "broken"), count(o, "gave"), count(o, "took"),
                o.has("died") && o.get("died").isJsonPrimitive() && o.get("died").getAsBoolean(),
                text(o, "area"), id(o, "block"), id(o, "gaveItem"), id(o, "tookItem"), id(o, "killer"), text(o, "past"));
    }

    private static String text(JsonObject o, String field) {
        return o.has(field) && o.get(field).isJsonPrimitive() ? o.get(field).getAsString() : "";
    }

    private static String id(JsonObject o, String field) {
        return cleanId(text(o, field));
    }

    /** {@code id} when it can name something in the game, else "". */
    static String cleanId(String id) {
        return id.length() <= MAX_ID_LENGTH && id.indexOf(':') > 0 && ResourceLocation.tryParse(id) != null ? id : "";
    }

    private static int count(JsonObject o, String field) {
        return (int) Math.max(0, Math.min(9999, number(o, field)));
    }

    private static long number(JsonObject o, String field) {
        try {
            return o.has(field) && o.get(field).isJsonPrimitive() ? o.get(field).getAsLong() : 0;
        } catch (NumberFormatException e) {
            return 0; // not a number after all: the same as not sent
        }
    }
}
