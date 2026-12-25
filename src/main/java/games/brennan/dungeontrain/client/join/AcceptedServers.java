package games.brennan.dungeontrain.client.join;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The servers whose internet use this player accepted on the join card, by server id, so each server
 * asks once. A small file of its own in the config folder: it is a list that grows, not a setting.
 *
 * <p>Only an acceptance is ever stored. An unreadable file reads as "accepted nothing", so the worst a
 * damaged file does is show the card again.</p>
 */
public final class AcceptedServers {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String FILE_NAME = "dungeontrain-accepted-servers.json";
    /** Oldest are dropped past this; nobody plays on this many servers. */
    static final int MAX_SERVERS = 500;

    private AcceptedServers() {}

    public static boolean has(String serverId) {
        return !serverId.isEmpty() && read(file()).contains(serverId);
    }

    public static void add(String serverId) {
        if (serverId.isEmpty()) return;
        Path file = file();
        write(file, with(read(file), serverId));
    }

    /** A new set with {@code serverId} added last, the oldest dropped past {@link #MAX_SERVERS}. */
    static Set<String> with(Set<String> current, String serverId) {
        Set<String> next = new LinkedHashSet<>(current);
        next.remove(serverId);
        next.add(serverId);
        while (next.size() > MAX_SERVERS) next.remove(next.iterator().next());
        return next;
    }

    static Set<String> read(Path file) {
        Set<String> out = new LinkedHashSet<>();
        try {
            if (!Files.isRegularFile(file)) return out;
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject() || !root.getAsJsonObject().has("accepted")) return out;
            for (JsonElement e : root.getAsJsonObject().getAsJsonArray("accepted")) {
                if (e.isJsonPrimitive() && out.size() < MAX_SERVERS) out.add(e.getAsString());
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not read {}: {}", FILE_NAME, e.toString());
            out.clear();
        }
        return out;
    }

    static void write(Path file, Set<String> servers) {
        JsonArray list = new JsonArray();
        servers.forEach(list::add);
        JsonObject root = new JsonObject();
        root.add("accepted", list);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, new Gson().toJson(root), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not save {}: {}", FILE_NAME, e.toString());
        }
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
    }
}
