package games.brennan.dungeontrain.client.localization.edit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;

/**
 * Translators' notes on the lines the game ships, so the next translator of a line keeps the
 * reasoning behind it. Read from {@code assets/<ns>/localization_notes/<locale>.json}, which
 * {@code scripts/localization/import-approved-translations.py} writes when it imports an approved
 * translation that carried a note:
 *
 * <pre>{"lang": {"&lt;key&gt;": {"note": "…", "by": "…", "value_hash": "&lt;16 hex&gt;"}},
 *  "books": {"&lt;book#field&gt;": {…}}}</pre>
 *
 * <p>{@code value_hash} is the first 16 hex digits of the SHA-256 of the translation the note was
 * written about. A note is shown only while the line still reads that way: once anyone rewrites the
 * line, its old note describes text that is gone, so it falls silent on its own — no CI rule has to
 * chase every path that can change a lang value.</p>
 *
 * <p>Best-effort like {@link ProvenanceManifestRegistry}: a bad file means no notes from it.</p>
 */
public final class TranslatorNoteRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String DIR = "localization_notes";
    private static final String JSON_EXT = ".json";
    private static final int MAX_BY_CHARS = 48;

    /** One shipped note. */
    public record Entry(String note, String by, String valueHash) {}

    /** locale → ("lang|key" / "book|id") → note. Replaced whole on reload. */
    private static Map<String, Map<String, Entry>> byLocale = Map.of();

    private TranslatorNoteRegistry() {}

    /** Reload from the client {@link ResourceManager} (bundled + resource-pack overrides). */
    public static void load(ResourceManager resourceManager) {
        Map<String, Map<String, Entry>> next = new HashMap<>();
        Map<ResourceLocation, Resource> resources =
            resourceManager.listResources(DIR, rl -> rl.getPath().endsWith(JSON_EXT));
        int failed = 0;
        for (Map.Entry<ResourceLocation, Resource> res : resources.entrySet()) {
            String path = res.getKey().getPath();
            String locale = path.substring(path.lastIndexOf('/') + 1, path.length() - JSON_EXT.length())
                .toLowerCase(Locale.ROOT);
            try (InputStream in = res.getValue().open()) {
                Map<String, Entry> parsed = parse(JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8)));
                Map<String, Entry> merged = new HashMap<>(next.getOrDefault(locale, Map.of()));
                merged.putAll(parsed);
                next.put(locale, Map.copyOf(merged));
            } catch (Exception e) {
                LOGGER.warn("[DungeonTrain] Translator notes: failed to read {} — {}", res.getKey(), e.toString());
                failed++;
            }
        }
        synchronized (TranslatorNoteRegistry.class) {
            byLocale = Map.copyOf(next);
        }
        LOGGER.info("[DungeonTrain] Translator notes loaded — {} locale(s) (failed: {})", next.size(), failed);
    }

    /**
     * The shipped note on {@code unit} in {@code locale}, or null — also null once the line no
     * longer reads the way the note was written about.
     */
    public static Entry forUnit(String locale, TranslationUnit unit) {
        if (locale == null || unit == null) {
            return null;
        }
        Map<String, Entry> notes;
        synchronized (TranslatorNoteRegistry.class) {
            notes = byLocale.get(locale.toLowerCase(Locale.ROOT));
        }
        if (notes == null) {
            return null;
        }
        Entry entry = notes.get(TranslatorNoteDrafts.keyOf(unit));
        return entry != null && entry.valueHash().equals(valueHash(unit.shipped())) ? entry : null;
    }

    /** One file's notes. Package-private for tests; entries of the wrong shape are skipped. */
    static Map<String, Entry> parse(JsonElement root) {
        if (root == null || !root.isJsonObject()) {
            return Map.of();
        }
        Map<String, Entry> out = new HashMap<>();
        readBody(root.getAsJsonObject(), "lang", "lang|", out);
        readBody(root.getAsJsonObject(), "books", "book|", out);
        return Map.copyOf(out);
    }

    private static void readBody(JsonObject obj, String field, String prefix, Map<String, Entry> out) {
        if (!obj.has(field) || !obj.get(field).isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject(field).entrySet()) {
            if (!e.getValue().isJsonObject()) {
                continue;
            }
            JsonObject n = e.getValue().getAsJsonObject();
            String note = TranslatorNoteDrafts.clean(stringOf(n, "note"));
            String hash = stringOf(n, "value_hash");
            if (note.isEmpty() || hash.isEmpty()) {
                continue;
            }
            String by = TranslatorNoteDrafts.clean(stringOf(n, "by"));
            out.put(prefix + e.getKey(), new Entry(note,
                by.length() > MAX_BY_CHARS ? by.substring(0, MAX_BY_CHARS) : by, hash));
        }
    }

    private static String stringOf(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() ? el.getAsString() : "";
    }

    /**
     * First 16 hex digits of the SHA-256 of {@code value}'s UTF-8. Must match
     * {@code import-approved-translations.py}'s {@code note_value_hash}.
     */
    static String valueHash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (Exception e) {
            return "";
        }
    }
}
