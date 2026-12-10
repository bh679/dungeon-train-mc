package games.brennan.dungeontrain.client.localization.glossary;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The shipped linked lines for one language: lang key → the line with term tokens.
 *
 * <p>{@code assets/dungeontrain/glossary/templates/<locale>.json}. The language's own lang file
 * carries the same lines already filled in ({@code scripts/localization/glossary.py render}
 * writes it, and CI checks they agree), so everything that reads lang files raw — the dedicated
 * server, Discord posts, the relay, the website — sees plain text. The game reads the template only
 * to refill a line when the player's glossary words differ from the shipped ones.</p>
 */
public final class TermTemplates {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TermTemplates() {}

    /** The template file's location for {@code locale}. */
    static ResourceLocation fileFor(String locale) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID,
            "glossary/templates/" + locale.toLowerCase(Locale.ROOT) + ".json");
    }

    /** The shipped templates for {@code locale}, or an empty map. Never throws. */
    public static Map<String, String> shipped(ResourceManager resourceManager, String locale) {
        if (resourceManager == null || locale == null || locale.isBlank()) {
            return Map.of();
        }
        Optional<Resource> resource = resourceManager.getResource(fileFor(locale));
        if (resource.isEmpty()) {
            return Map.of();
        }
        try (InputStream in = resource.get().open()) {
            return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOGGER.error("[DungeonTrain] Glossary: failed to read templates for {} — {}", locale, e.toString());
            return Map.of();
        }
    }

    /** Key → template, keeping only string values that link at least one term. */
    public static Map<String, String> parse(Reader reader) {
        JsonElement root = JsonParser.parseReader(reader);
        if (root == null || !root.isJsonObject()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject().entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonPrimitive() && TermTemplate.hasTokens(value.getAsString())) {
                out.put(entry.getKey(), value.getAsString());
            }
        }
        return Map.copyOf(out);
    }

    /**
     * The templates that should fill lines live: the shipped ones, minus any line the player or the
     * relay replaced with plain text (their wording wins), plus any they linked themselves.
     *
     * @param shipped        from the jar
     * @param plainOverrides keys whose value is overridden — their shipped template no longer applies
     * @param linked         templates from the player's own edits and relay approvals, newest wins
     */
    public static Map<String, String> effective(Map<String, String> shipped,
                                                java.util.Set<String> plainOverrides,
                                                Map<String, String> linked) {
        Map<String, String> out = new LinkedHashMap<>(shipped);
        out.keySet().removeAll(plainOverrides);
        linked.forEach((key, template) -> {
            if (TermTemplate.hasTokens(template)) {
                out.put(key, template);
            }
        });
        return Map.copyOf(out);
    }
}
