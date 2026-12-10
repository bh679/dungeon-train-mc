package games.brennan.dungeontrain.client.localization.glossary;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The glossary: Dungeon Train's own names for things, each translated once per language.
 *
 * <p>Two hand-written files under {@code assets/dungeontrain/glossary/}:</p>
 * <ul>
 *   <li>{@code terms.json} — every term: its kind, the English spellings that find it in English
 *       lines ({@code mentions}, matched as whole words like a character's), and a player-level
 *       "About" and translator note. Everything here is read by players: say only what a player
 *       sees.</li>
 *   <li>{@code forms.json} — the extra forms each language adds beyond Basic and Plural (Polish
 *       "on / in", "of / into"…). A language not listed has Basic and Plural only.</li>
 * </ul>
 *
 * <p>The words themselves are ordinary lang keys ({@link TermTemplate#formKey}), so they are
 * translated, reviewed and credited like any other line. Fails soft: a missing or malformed file
 * leaves the glossary empty and changes nothing else.</p>
 */
public final class GlossaryTerms {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final ResourceLocation TERMS_FILE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "glossary/terms.json");
    private static final ResourceLocation FORMS_FILE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "glossary/forms.json");

    /** Every language has these two; {@code ""} is Basic. */
    public static final String PLURAL = "plural";

    /**
     * Plural-category names. A form called one of these would be read by the plural system
     * ({@code TranslationPluralForms}, {@code plural_forms.py}) as a count form and rewritten per
     * language, so the glossary refuses them.
     */
    static final Set<String> RESERVED_FORM_IDS = Set.of("one", "two", "few", "many", "other");

    private static final Pattern ID = Pattern.compile(TermTemplate.ID);

    /**
     * One term. Text fields are {@code ""} when not written.
     *
     * @param key the lang key that already names this thing (an item's name, say), used as its
     *            Basic word so the name is still translated in one place; {@code ""} for the
     *            glossary's own {@code term.dungeontrain.<id>}
     */
    public record Term(String id, String kind, String key, List<String> mentions, String about,
                       String notes) {
        public Term {
            kind = kind == null ? "" : kind.trim();
            key = key == null ? "" : key.trim();
            about = about == null ? "" : about.trim();
            notes = notes == null ? "" : notes.trim();
            mentions = mentions == null ? List.of() : List.copyOf(mentions);
        }

        /** The name shown in the editor: the first English spelling, else the id with spaces. */
        public String englishName() {
            return mentions.isEmpty() ? id.replace('_', ' ') : mentions.get(0);
        }

        /** Whether {@code text} uses this term: any mention as a whole word, case ignored. */
        public boolean isUsedIn(String text) {
            if (text == null || text.isEmpty()) {
                return false;
            }
            String lower = text.toLowerCase(Locale.ROOT);
            for (String mention : mentions) {
                if (containsWord(lower, mention.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
            return false;
        }

        private static boolean containsWord(String text, String word) {
            if (word.isEmpty()) {
                return false;
            }
            for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
                int end = at + word.length();
                boolean startOk = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
                boolean endOk = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
                if (startOk && endOk) {
                    return true;
                }
            }
            return false;
        }
    }

    /** One extra form a language adds; {@code label} is written for that language's translators. */
    public record Form(String id, String label) {}

    /** The parsed files. */
    public record Index(Map<String, Term> byId, Map<String, List<Form>> formsByLocale) {
        static final Index EMPTY = new Index(Map.of(), Map.of());

        /** Every term, by English name. */
        public List<Term> sorted() {
            List<Term> out = new ArrayList<>(byId.values());
            out.sort(Comparator.comparing(t -> t.englishName().toLowerCase(Locale.ROOT)));
            return out;
        }

        /** The forms {@code locale} fills, Basic ({@code ""}) and Plural first. */
        public List<Form> formsFor(String locale) {
            List<Form> out = new ArrayList<>();
            out.add(new Form("", ""));
            out.add(new Form(PLURAL, ""));
            out.addAll(formsByLocale.getOrDefault(locale == null ? "" : locale.toLowerCase(Locale.ROOT),
                List.of()));
            return out;
        }

        /** Every term an English line uses. */
        public List<Term> usedIn(String english) {
            List<Term> out = new ArrayList<>();
            for (Term term : sorted()) {
                if (term.isUsedIn(english)) {
                    out.add(term);
                }
            }
            return out;
        }
    }

    private static volatile Index index = Index.EMPTY;

    private GlossaryTerms() {}

    public static Index index() {
        return index;
    }

    /**
     * The lang key holding one form of a term: a term with its own {@link Term#key} uses that for
     * Basic; every other form, and every term without one, lives under
     * {@link TermTemplate#formKey}.
     */
    public static String keyFor(String termId, String form) {
        if (form == null || form.isEmpty()) {
            Term term = byId(termId);
            if (term != null && !term.key().isEmpty()) {
                return term.key();
            }
        }
        return TermTemplate.formKey(termId, form);
    }

    /** One term by id, or null. */
    public static Term byId(String id) {
        return id == null ? null : index.byId().get(id);
    }

    /** Reload both files from the client resources; a missing file means an empty glossary. */
    public static void load(ResourceManager resourceManager) {
        try {
            Optional<Resource> terms = resourceManager.getResource(TERMS_FILE);
            Optional<Resource> forms = resourceManager.getResource(FORMS_FILE);
            if (terms.isEmpty()) {
                index = Index.EMPTY;
                LOGGER.info("[DungeonTrain] Glossary: no {} present — the glossary is empty.", TERMS_FILE);
                return;
            }
            try (InputStream termsIn = terms.get().open()) {
                Reader formsReader = null;
                InputStream formsIn = forms.isPresent() ? forms.get().open() : null;
                try {
                    if (formsIn != null) {
                        formsReader = new InputStreamReader(formsIn, StandardCharsets.UTF_8);
                    }
                    index = parse(new InputStreamReader(termsIn, StandardCharsets.UTF_8), formsReader);
                } finally {
                    if (formsIn != null) {
                        formsIn.close();
                    }
                }
            }
            LOGGER.info("[DungeonTrain] Glossary loaded — {} term(s), extra forms for {} language(s).",
                index.byId().size(), index.formsByLocale().size());
        } catch (Exception e) {
            index = Index.EMPTY;
            LOGGER.error("[DungeonTrain] Glossary: failed to read the glossary — {}", e.toString());
        }
    }

    /**
     * Parse both files. Free of Minecraft types so tests can run it on the repo's copies; bad
     * entries are logged and skipped, never thrown.
     *
     * @param forms the forms file, or null when there is none
     */
    public static Index parse(Reader terms, Reader forms) {
        Map<String, Term> byId = new LinkedHashMap<>();
        JsonObject termsRoot = object(JsonParser.parseReader(terms), "terms");
        if (termsRoot == null) {
            LOGGER.error("[DungeonTrain] Glossary: no \"terms\" object.");
            return Index.EMPTY;
        }
        for (Map.Entry<String, JsonElement> entry : termsRoot.entrySet()) {
            String id = entry.getKey();
            if (!ID.matcher(id).matches() || !entry.getValue().isJsonObject()) {
                LOGGER.warn("[DungeonTrain] Glossary: term {} is not a valid id or object — skipped.", id);
                continue;
            }
            JsonObject o = entry.getValue().getAsJsonObject();
            byId.put(id, new Term(id, string(o, "kind"), string(o, "key"), strings(o, "mentions"),
                string(o, "about"), string(o, "notes")));
        }
        Map<String, List<Form>> formsByLocale = new LinkedHashMap<>();
        JsonObject formsRoot = forms == null ? null : object(JsonParser.parseReader(forms), "forms");
        if (formsRoot != null) {
            for (Map.Entry<String, JsonElement> entry : formsRoot.entrySet()) {
                List<Form> list = parseForms(entry.getKey(), entry.getValue());
                if (!list.isEmpty()) {
                    formsByLocale.put(entry.getKey().toLowerCase(Locale.ROOT), List.copyOf(list));
                }
            }
        }
        return new Index(Map.copyOf(byId), Map.copyOf(formsByLocale));
    }

    private static List<Form> parseForms(String locale, JsonElement value) {
        List<Form> out = new ArrayList<>();
        if (!value.isJsonArray()) {
            return out;
        }
        for (JsonElement item : value.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                continue;
            }
            String id = string(item.getAsJsonObject(), "id");
            if (!isUsableFormId(id)) {
                LOGGER.warn("[DungeonTrain] Glossary: {} form \"{}\" is not a usable id — skipped.", locale, id);
                continue;
            }
            out.add(new Form(id, string(item.getAsJsonObject(), "label")));
        }
        return out;
    }

    /** A form id a language may add: valid, not Plural (always there) and not a plural category. */
    static boolean isUsableFormId(String id) {
        return id != null && ID.matcher(id).matches() && !PLURAL.equals(id)
            && !RESERVED_FORM_IDS.contains(id);
    }

    private static JsonObject object(JsonElement root, String field) {
        if (root == null || !root.isJsonObject()) {
            return null;
        }
        JsonElement value = root.getAsJsonObject().get(field);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static String string(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static List<String> strings(JsonObject object, String field) {
        JsonElement value = object.get(field);
        List<String> out = new ArrayList<>();
        if (value != null && value.isJsonArray()) {
            for (JsonElement item : (JsonArray) value) {
                if (item.isJsonPrimitive() && !item.getAsString().isBlank()) {
                    out.add(item.getAsString().trim());
                }
            }
        }
        return out;
    }
}
