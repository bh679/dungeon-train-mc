package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.core.Vec3i;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The relay's strangers' tribute rooms ({@code tribute-rooms.js}): draw some for this world, and ask which of the ones
 * standing in it were taken down since. Async and no-throw: a relay that can't be reached answers null.
 */
public final class TributeRoomClient {

    /**
     * One room as the relay sends it.
     *
     * @param blob   base64 gzip NBT {@code {snap, recap?}}: emptied and screened, never the owner's file
     * @param photos the pictures that may be shown, by hash, each with the name the relay serves it under
     */
    public record Drawn(int id, String owner, String name, String key, String blob, Map<String, String> photos) {}

    private TributeRoomClient() {}

    /** Up to {@code n} rooms of {@code key}'s worlds, none by {@code exclude} (dashless uuids). Null when the relay didn't answer. */
    public static CompletableFuture<List<Drawn>> draw(String key, Vec3i size, int n, boolean kidSafe, Collection<String> exclude) {
        JsonObject dims = new JsonObject();
        dims.addProperty("l", size.getX());
        dims.addProperty("h", size.getY());
        dims.addProperty("w", size.getZ());
        JsonArray skip = new JsonArray();
        exclude.forEach(skip::add);
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.add("dims", dims);
        body.addProperty("n", n);
        body.addProperty("kidSafe", kidSafe);
        body.add("exclude", skip);
        return SharedCarriageClient.post(DungeonTrain.relayBaseUrl(), "/tribute-rooms/draw", body)
            .thenApply(resp -> parseDrawn(SharedCarriageClient.okJson(resp)));
    }

    static List<Drawn> parseDrawn(JsonObject o) {
        if (o == null || !o.has("rooms") || !o.get("rooms").isJsonArray()) return null;
        List<Drawn> out = new ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("rooms")) {
            try {
                JsonObject r = el.getAsJsonObject();
                Map<String, String> photos = new LinkedHashMap<>();
                for (JsonElement p : r.getAsJsonArray("photos")) {
                    photos.put(p.getAsJsonObject().get("hash").getAsString(), p.getAsJsonObject().get("sha").getAsString());
                }
                out.add(new Drawn(r.get("id").getAsInt(), r.get("owner").getAsString(), r.get("name").getAsString(),
                    r.get("key").getAsString(), r.get("blob").getAsString(), Map.copyOf(photos)));
            } catch (RuntimeException e) {
                // One odd room costs that room.
            }
        }
        return out;
    }

    /** Which of {@code ids} nobody may meet any more. Null when the relay didn't answer. */
    public static CompletableFuture<Set<Integer>> gone(Collection<Integer> ids) {
        JsonArray asked = new JsonArray();
        ids.forEach(asked::add);
        JsonObject body = new JsonObject();
        body.add("ids", asked);
        return SharedCarriageClient.post(DungeonTrain.relayBaseUrl(), "/tribute-rooms/check", body).thenApply(resp -> {
            JsonObject o = SharedCarriageClient.okJson(resp);
            if (o == null || !o.has("gone") || !o.get("gone").isJsonArray()) return null;
            Set<Integer> gone = new HashSet<>();
            o.getAsJsonArray("gone").forEach(id -> gone.add(id.getAsInt()));
            return gone;
        });
    }

    /** Say whether others may meet {@code body}'s player's rooms; {@code body} carries their proof. True once the relay has it. */
    public static CompletableFuture<Boolean> share(JsonObject body) {
        return SharedCarriageClient.post(DungeonTrain.relayBaseUrl(), "/tribute-rooms/share", body)
            .thenApply(resp -> SharedCarriageClient.okJson(resp) != null);
    }
}
