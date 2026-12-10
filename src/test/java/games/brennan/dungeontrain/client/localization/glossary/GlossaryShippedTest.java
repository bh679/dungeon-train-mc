package games.brennan.dungeontrain.client.localization.glossary;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The glossary files the jar ships: readable, consistent with the lang files, no traps. */
class GlossaryShippedTest {

    private static final Path DIR = RepoPaths.root().resolve("src/main/resources/assets/dungeontrain/glossary");
    private static final Path LANG = RepoPaths.root().resolve("src/main/resources/assets/dungeontrain/lang");

    private static GlossaryTerms.Index index() throws IOException {
        try (Reader terms = Files.newBufferedReader(DIR.resolve("terms.json"), StandardCharsets.UTF_8);
             Reader forms = Files.newBufferedReader(DIR.resolve("forms.json"), StandardCharsets.UTF_8)) {
            return GlossaryTerms.parse(terms, forms);
        }
    }

    private static JsonObject lang(String locale) throws IOException {
        try (Reader r = Files.newBufferedReader(LANG.resolve(locale + ".json"), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r).getAsJsonObject();
        }
    }

    @Test
    @DisplayName("every term parses, has a name, and no English spelling belongs to two terms")
    void termsParse() throws IOException {
        GlossaryTerms.Index index = index();
        assertFalse(index.byId().isEmpty());
        Map<String, String> owner = new HashMap<>();
        for (GlossaryTerms.Term term : index.byId().values()) {
            assertFalse(term.mentions().isEmpty(), term.id() + " has no English spelling");
            for (String mention : term.mentions()) {
                assertNull(owner.put(mention.toLowerCase(java.util.Locale.ROOT), term.id()),
                    "\"" + mention + "\" belongs to two terms");
            }
        }
    }

    @Test
    @DisplayName("a term's own key and its Basic glossary key exist in English")
    void englishWords() throws IOException {
        JsonObject english = lang("en_us");
        for (GlossaryTerms.Term term : index().byId().values()) {
            String basic = term.key().isEmpty() ? TermTemplate.basicKey(term.id()) : term.key();
            assertTrue(english.has(basic), basic + " missing from en_us");
            if (english.has(TermTemplate.formKey(term.id(), GlossaryTerms.PLURAL))) {
                continue;
            }
            // Plural is optional in English only for names that never take one.
            assertEquals(1, term.mentions().size(), term.id() + " needs a plural word in en_us");
        }
    }

    @Test
    @DisplayName("no language's extra form collides with a plural category or with Plural")
    void formsAreSafe() throws IOException {
        String raw = Files.readString(DIR.resolve("forms.json"));
        JsonObject forms = JsonParser.parseString(raw).getAsJsonObject().getAsJsonObject("forms");
        forms.entrySet().forEach(entry -> entry.getValue().getAsJsonArray().forEach(item -> {
            String id = item.getAsJsonObject().get("id").getAsString();
            assertTrue(GlossaryTerms.isUsableFormId(id), entry.getKey() + " form " + id);
        }));
    }

    @Test
    @DisplayName("every shipped template is for a real line, uses known terms and forms, and its "
        + "language's lang file carries it filled in")
    void templatesMatchLangFiles() throws IOException {
        GlossaryTerms.Index index = index();
        List<Path> files;
        try (Stream<Path> s = Files.list(DIR.resolve("templates"))) {
            files = s.filter(p -> p.toString().endsWith(".json")).toList();
        }
        for (Path file : files) {
            String locale = file.getFileName().toString().replace(".json", "");
            JsonObject lang = lang(locale);
            Map<String, String> templates;
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                templates = TermTemplates.parse(r);
            }
            List<String> forms = index.formsFor(locale).stream().map(GlossaryTerms.Form::id).toList();
            templates.forEach((key, template) -> {
                assertTrue(lang.has(key), locale + ": template for unknown line " + key);
                for (TermTemplate.Token token : TermTemplate.tokens(template)) {
                    assertTrue(index.byId().containsKey(token.termId()),
                        locale + " " + key + ": unknown term " + token.termId());
                    assertTrue(forms.contains(token.form()),
                        locale + " " + key + ": " + locale + " has no form " + token.form());
                }
                String filled = TermTemplate.fill(template, (term, form) -> {
                    String k = formKeyIn(index, term, form);
                    return lang.has(k) ? lang.get(k).getAsString() : null;
                });
                assertEquals(filled, lang.get(key).getAsString(), locale + " " + key
                    + " is out of date: run scripts/localization/glossary.py render");
            });
        }
    }

    private static String formKeyIn(GlossaryTerms.Index index, String termId, String form) {
        GlossaryTerms.Term term = index.byId().get(termId);
        if (form.isEmpty() && term != null && !term.key().isEmpty()) {
            return term.key();
        }
        return TermTemplate.formKey(termId, form);
    }
}
