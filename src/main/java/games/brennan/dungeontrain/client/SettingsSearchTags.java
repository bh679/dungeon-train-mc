package games.brennan.dungeontrain.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.resources.language.I18n;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** A setting's hidden search tags: the player's language, and always the English ones too. */
final class SettingsSearchTags {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String ENGLISH = "/assets/dungeontrain/lang/en_us.json";

    /** Read once, the first time anyone searches. */
    private static final class English {
        static final Map<String, String> TAGS = load();
    }

    private SettingsSearchTags() {}

    /** {@code row}'s tags, folded and ready to compare; empty for a row that has none. */
    static List<String> of(ClientOptionsTab.Row row) {
        String key = row.tagsKey();
        if (key == null) return List.of();
        String english = English.TAGS.getOrDefault(key, "");
        return SettingsSearch.tags(I18n.exists(key) ? List.of(I18n.get(key), english) : List.of(english));
    }

    private static Map<String, String> load() {
        try (InputStream in = SettingsSearchTags.class.getResourceAsStream(ENGLISH)) {
            if (in == null) throw new IOException("missing from the jar");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject lang = JsonParser.parseReader(reader).getAsJsonObject();
                return lang.entrySet().stream().filter(e -> e.getKey().endsWith(ClientOptionsTab.TAGS_SUFFIX))
                        .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> asText(e.getValue())));
            }
        } catch (IOException | RuntimeException e) {
            // Search still works on names, hints, titles and the player's own language's tags.
            LOGGER.error("[DungeonTrain] Could not read the English search tags", e);
            return Map.of();
        }
    }

    private static String asText(JsonElement value) {
        return value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
