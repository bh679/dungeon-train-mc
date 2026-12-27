package games.brennan.dungeontrain.compat.photo.album;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.IllegalFormatException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The credit caption ("Photo by Steve") written into an album page on the server. An album note is
 * plain text that the relay and other players' found albums carry as it is, so the caption is
 * written once, in the album owner's language, from DT's own lang file in the jar.
 */
public final class AlbumCaptionText {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String KEY = "album.dungeontrain.photo_by";
    static final String FALLBACK_LOCALE = "en_us";
    private static final String FALLBACK_TEMPLATE = "Photo by %s";
    /** Exposure's note box holds about this many characters; a longer name is cut to fit. */
    static final int MAX_LENGTH = 512;

    /** Template per locale; an absent entry means the locale has no file or no key. */
    private static final Map<String, Optional<String>> templates = new ConcurrentHashMap<>();

    private AlbumCaptionText() {}

    /** The caption crediting {@code name}, in {@code locale} (a Minecraft language code). */
    public static String photoBy(String locale, String name) {
        String template = template(clean(locale)).or(() -> template(FALLBACK_LOCALE)).orElse(FALLBACK_TEMPLATE);
        String text = format(template, name);
        return text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) : text;
    }

    static String format(String template, String name) {
        try {
            return String.format(Locale.ROOT, template, name);
        } catch (IllegalFormatException e) {
            return String.format(Locale.ROOT, FALLBACK_TEMPLATE, name);
        }
    }

    private static String clean(String locale) {
        if (locale == null) return FALLBACK_LOCALE;
        String lower = locale.toLowerCase(Locale.ROOT);
        return lower.matches("[a-z]{2,3}_[a-z0-9]{2,4}") ? lower : FALLBACK_LOCALE;
    }

    private static Optional<String> template(String locale) {
        return templates.computeIfAbsent(locale, AlbumCaptionText::load);
    }

    private static Optional<String> load(String locale) {
        String path = "/assets/dungeontrain/lang/" + locale + ".json";
        try (InputStream in = AlbumCaptionText.class.getResourceAsStream(path)) {
            if (in == null) return Optional.empty();
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonElement value = lang.get(KEY);
            return value == null || !value.isJsonPrimitive() ? Optional.empty() : Optional.of(value.getAsString());
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Album caption text for {} unreadable: {}", locale, e.toString());
            return Optional.empty();
        }
    }
}
