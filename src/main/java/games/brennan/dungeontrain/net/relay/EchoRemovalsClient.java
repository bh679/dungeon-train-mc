package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.util.StrictBase64;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Reads the relay's list of past lives that came with a shared copy of the game
 * ({@code GET /reincarnations/removals}). Anonymous: the request says nothing about the player. Any failure
 * means no list, and the next world start asks again.
 */
public final class EchoRemovalsClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    /** A life unpacks to about 14 KB at most. */
    private static final long MAX_LIFE_BYTES = 4L * 1024 * 1024;

    /** A listed life: whose it was, and its PlayerMob snapshot. */
    public record Life(UUID player, CompoundTag snapshot) {}

    private EchoRemovalsClient() {}

    /** Off-thread and no-throw; {@code onLives} runs on the HTTP thread, only for a list with something in it. */
    public static void fetch(Consumer<List<Life>> onLives) {
        try {
            HttpRequest req = HttpRequest.newBuilder(
                            URI.create(DungeonTrain.relayBaseUrl() + "/reincarnations/removals"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                try {
                    if (err != null) {
                        LOGGER.info("[DungeonTrain] past-life removal list unavailable: {}", err.toString());
                        return;
                    }
                    if (resp.statusCode() / 100 != 2) {
                        LOGGER.info("[DungeonTrain] past-life removal list -> HTTP {}", resp.statusCode());
                        return;
                    }
                    List<Life> lives = parse(resp.body());
                    if (!lives.isEmpty()) onLives.accept(lives);
                } catch (Throwable t) {
                    LOGGER.warn("[DungeonTrain] past-life removal list unusable", t);
                }
            });
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] past-life removal request failed to start", t);
        }
    }

    /** The readable entries of {@code body}; a broken entry is skipped, a broken body is an empty list. */
    static List<Life> parse(String body) {
        List<Life> out = new ArrayList<>();
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            for (JsonElement e : root.getAsJsonArray("lives")) {
                try {
                    JsonObject o = e.getAsJsonObject();
                    out.add(new Life(UUID.fromString(o.get("playerId").getAsString()),
                            decode(o.get("snapshot").getAsString())));
                } catch (IOException | RuntimeException bad) {
                    LOGGER.info("[DungeonTrain] skipped an unreadable past-life removal: {}", bad.toString());
                }
            }
        } catch (RuntimeException e) {
            LOGGER.info("[DungeonTrain] past-life removal list unreadable: {}", e.toString());
        }
        return List.copyOf(out);
    }

    /** A pool snapshot back to NBT: base64 of gzip, as Discord Presence uploads it. */
    private static CompoundTag decode(String snapshot) throws IOException {
        return NbtIo.readCompressed(new ByteArrayInputStream(StrictBase64.decode(snapshot)),
                NbtAccounter.create(MAX_LIFE_BYTES));
    }
}
