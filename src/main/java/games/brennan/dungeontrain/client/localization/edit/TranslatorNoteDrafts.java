package games.brennan.dungeontrain.client.localization.edit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The translator's own notes on lines they edited: why they chose the wording. One file per locale
 * at {@code <translations>/translator-notes/<locale>.json}, {@code {"notes": {"lang|<key>": "…"}}}.
 *
 * <p>Kept apart from {@link TranslationOverrideStore}'s layers on purpose: a note is not an
 * override, never applied, and files written before notes existed must load unchanged. The note
 * travels with its line in the next Submit ({@link TranslationSubmitScreen}) as {@code translatorNote}.
 * Not to be confused with {@link TranslationReviewNotes}, which is the REVIEWER's reply.</p>
 *
 * <p>Best-effort like the override store: a missing or corrupt file means no notes, and nothing
 * here throws into the render thread.</p>
 */
public final class TranslatorNoteDrafts {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Must match the relay's {@code MAX_TRANSLATOR_NOTE_CHARS}. */
    public static final int MAX_NOTE_CHARS = 2000;

    private static final String DIR = "translator-notes";
    private static final String NOTES_FIELD = "notes";
    private static final int MAX_ENTRIES = TranslationEdits.MAX_ENTRIES;

    /** locale → (unit key → note), loaded lazily. Each value is replaced, never mutated. */
    private static final Map<String, Map<String, String>> CACHE = new HashMap<>();

    private TranslatorNoteDrafts() {}

    /** The key a unit's note is stored under: {@code lang|<id>} or {@code book|<id>}. */
    static String keyOf(TranslationUnit unit) {
        return (unit.type() == TranslationUnit.Type.BOOK ? "book|" : "lang|") + unit.id();
    }

    /**
     * A note made storable: newlines collapsed to a space (it is one line everywhere it is shown),
     * trimmed and capped. {@code ""} for null or blank.
     */
    public static String clean(String note) {
        if (note == null) {
            return "";
        }
        String flat = note.replaceAll("\\s*[\\r\\n]+\\s*", " ").trim();
        return flat.length() > MAX_NOTE_CHARS ? flat.substring(0, MAX_NOTE_CHARS).trim() : flat;
    }

    /** This player's note on {@code unit}, or {@code ""}. */
    public static synchronized String get(String locale, TranslationUnit unit) {
        if (unit == null) {
            return "";
        }
        return notesFor(locale).getOrDefault(keyOf(unit), "");
    }

    /** Store (or, when blank, clear) the note on {@code unit}. Writes through to disk. */
    public static synchronized void set(String locale, TranslationUnit unit, String note) {
        if (unit == null || !TranslationOverrideStore.isLocaleCode(locale)) {
            return;
        }
        String cleaned = clean(note);
        Map<String, String> current = notesFor(locale);
        String key = keyOf(unit);
        if (cleaned.equals(current.getOrDefault(key, ""))) {
            return;
        }
        Map<String, String> next = new LinkedHashMap<>(current);
        if (cleaned.isEmpty()) {
            next.remove(key);
        } else if (next.size() < MAX_ENTRIES || next.containsKey(key)) {
            next.put(key, cleaned);
        }
        Map<String, String> frozen = Map.copyOf(next);
        CACHE.put(locale.toLowerCase(Locale.ROOT), frozen);
        save(locale, next);
    }

    private static Map<String, String> notesFor(String locale) {
        if (!TranslationOverrideStore.isLocaleCode(locale)) {
            return Map.of();
        }
        return CACHE.computeIfAbsent(locale.toLowerCase(Locale.ROOT), TranslatorNoteDrafts::load);
    }

    private static Path fileFor(String locale) {
        try {
            return TranslationOverrideStore.root().resolve(DIR)
                .resolve(locale.toLowerCase(Locale.ROOT) + ".json");
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] Translator notes: could not resolve the dir — {}", e.toString());
            return null;
        }
    }

    private static Map<String, String> load(String locale) {
        Path file = fileFor(locale);
        if (file == null || !Files.isRegularFile(file)) {
            return Map.of();
        }
        try {
            return parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Translator notes: failed to read {}; ignoring it — {}",
                file, e.toString());
            return Map.of();
        }
    }

    /** The notes in one file's text. Package-private for tests; never throws on bad JSON shapes. */
    static Map<String, String> parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has(NOTES_FIELD)
            || !root.getAsJsonObject().get(NOTES_FIELD).isJsonObject()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().getAsJsonObject(NOTES_FIELD).entrySet()) {
            if (out.size() >= MAX_ENTRIES) {
                break;
            }
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                String note = clean(e.getValue().getAsString());
                if (!note.isEmpty()) {
                    out.put(e.getKey(), note);
                }
            }
        }
        return Map.copyOf(out);
    }

    /** One file's text for {@code notes}. Package-private for tests. */
    static String serialize(Map<String, String> notes) {
        JsonObject body = new JsonObject();
        JsonObject obj = new JsonObject();
        notes.forEach(obj::addProperty);
        body.add(NOTES_FIELD, obj);
        return body.toString();
    }

    private static void save(String locale, Map<String, String> notes) {
        Path file = fileFor(locale);
        if (file == null) {
            return;
        }
        try {
            if (notes.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, serialize(notes), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Translator notes: failed to write {} — {}", file, e.toString());
        }
    }
}
