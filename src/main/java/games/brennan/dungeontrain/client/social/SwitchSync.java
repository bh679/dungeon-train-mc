package games.brennan.dungeontrain.client.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Brings this game's platform switches and the relay's together. Off wins: a switch the relay has off (turned off on
 * another computer or profile) stays off here too, and only one the player turned on <em>here</em> is turned back on
 * there, which the relay wants an owner proof for.
 */
final class SwitchSync {

    /**
     * @param relayOff what the relay has off now; null when it didn't answer
     * @param refused  a switch the player turned on stayed off, because they could not be confirmed
     */
    record Result(@Nullable List<String> relayOff, boolean refused) {}

    private SwitchSync() {}

    /**
     * @param off      the switches that are off here
     * @param turnedOn the switches the player turned back on here since the last sync
     * @param ask      sends a body; completes with the relay's answer, or an empty one
     * @param askProven the same with an owner proof added; an empty answer when there is none to give
     */
    static CompletableFuture<Result> run(String uuid, boolean on, Collection<String> off, Collection<String> turnedOn,
                                         Function<JsonObject, CompletableFuture<String>> ask,
                                         Function<JsonObject, CompletableFuture<String>> askProven) {
        return ask.apply(body(uuid, on, off)).thenCompose(answer -> {
            List<String> relayOff = parseOff(answer);
            if (relayOff == null || relayOff.stream().noneMatch(turnedOn::contains)) {
                return CompletableFuture.completedFuture(new Result(relayOff, false));
            }
            // Everything else the relay has off is named too, so only what the player turned on comes back.
            Set<String> keep = new LinkedHashSet<>(relayOff);
            keep.removeAll(turnedOn);
            keep.addAll(off);
            return askProven.apply(body(uuid, on, keep)).thenApply(second -> {
                List<String> after = parseOff(second);
                List<String> now = after != null ? after : relayOff;
                return new Result(now, now.stream().anyMatch(turnedOn::contains));
            });
        });
    }

    /** The switches as the relay takes them. */
    static JsonObject body(String uuid, boolean on, Collection<String> off) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("on", on);
        JsonArray list = new JsonArray();
        SocialSwitches.known(off).forEach(list::add);
        body.add("off", list);
        return body;
    }

    /** The {@code off} list of the relay's answer; null when there is none (no answer, or an older relay). */
    @Nullable
    static List<String> parseOff(String answer) {
        try {
            JsonElement root = JsonParser.parseString(answer);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("off")) return null;
            List<String> out = new ArrayList<>();
            root.getAsJsonObject().getAsJsonArray("off").forEach(e -> out.add(e.getAsString()));
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
