package games.brennan.dungeontrain.data.owner;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Death reports still waiting to be sent, read from disk before anything sends them. A report by a player who never
 * played in this folder came with somebody else's files, so it goes; every other waiting post stays.
 */
final class WaitingDeaths {

    /** The relay paths that report a death: {@code /telemetry/death}, {@code death-detail}, {@code death-inventory}… */
    private static final String DEATH_PATHS = "/telemetry/death";
    private static final String RUN_PATH = "/telemetry/run-summary";

    private WaitingDeaths() {}

    /** Dungeon Train's own waiting posts ({@code relay-outbox.json}). Returns how many went. */
    static int keepKnownReports(Path outbox, Path aside, Predicate<UUID> known) throws IOException {
        return keepKnown(outbox, "pending", WaitingDeaths::reportedPlayer, aside, known);
    }

    /** Discord Presence's waiting deaths. Returns how many went. */
    static int keepKnownEchoes(Path sent, Path aside, Predicate<UUID> known) throws IOException {
        return keepKnown(sent, "queue", item -> uuid(item, "playerId"), aside, known);
    }

    private static int keepKnown(Path file, String list, Function<JsonObject, UUID> player, Path aside,
                                 Predicate<UUID> known) throws IOException {
        JsonObject all = OwnerFiles.json(file);
        if (all == null || !all.has(list) || !all.get(list).isJsonArray()) return 0;
        JsonArray waiting = all.getAsJsonArray(list);
        JsonArray kept = new JsonArray();
        for (JsonElement item : waiting) {
            UUID who = item.isJsonObject() ? player.apply(item.getAsJsonObject()) : null;
            if (who == null || known.test(who)) kept.add(item);
        }
        int gone = waiting.size() - kept.size();
        if (gone == 0) return 0;
        Files.copy(file, OwnerFiles.free(aside, file.getFileName().toString()));
        all.add(list, kept);
        OwnerFiles.writeAtomically(file, all.toString());
        return gone;
    }

    /** Whose death a waiting post reports, or null when it reports none. */
    @Nullable
    private static UUID reportedPlayer(JsonObject item) {
        try {
            String path = item.get("path").getAsString();
            if (!path.startsWith(DEATH_PATHS) && !path.equals(RUN_PATH)) return null;
            return uuid(JsonParser.parseString(item.get("body").getAsString()).getAsJsonObject(), "uuid");
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static UUID uuid(JsonObject o, String key) {
        try {
            return UUID.fromString(o.get(key).getAsString());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
