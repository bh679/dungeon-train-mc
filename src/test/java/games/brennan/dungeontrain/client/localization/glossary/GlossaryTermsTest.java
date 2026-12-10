package games.brennan.dungeontrain.client.localization.glossary;

import games.brennan.dungeontrain.client.localization.edit.OverlayLanguage;
import net.minecraft.locale.Language;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading the glossary files, and the game filling linked lines from them. */
class GlossaryTermsTest {

    private static final String TERMS = """
        { "terms": {
            "drifting_carriage": { "kind": "concept",
              "mentions": ["drifting carriage", "drifting carriages"], "about": "Built by another player." },
            "Bad Id": { "mentions": ["x"] }
        } }""";

    private static final String FORMS = """
        { "forms": { "pl_pl": [
            { "id": "on", "label": "na / w" },
            { "id": "one", "label": "plural trap" },
            { "id": "plural", "label": "already there" }
        ] } }""";

    private static GlossaryTerms.Index index() {
        return GlossaryTerms.parse(new StringReader(TERMS), new StringReader(FORMS));
    }

    @Test
    @DisplayName("terms parse; a bad id is skipped")
    void parsesTerms() {
        GlossaryTerms.Index index = index();
        assertEquals(Set.of("drifting_carriage"), index.byId().keySet());
        assertEquals("drifting carriage", index.byId().get("drifting_carriage").englishName());
    }

    @Test
    @DisplayName("every language has Basic and Plural; plural-category and duplicate ids are refused")
    void forms() {
        GlossaryTerms.Index index = index();
        assertEquals(List.of("", "plural", "on"),
            index.formsFor("pl_pl").stream().map(GlossaryTerms.Form::id).toList());
        assertEquals(List.of("", "plural"),
            index.formsFor("de_de").stream().map(GlossaryTerms.Form::id).toList());
    }

    @Test
    @DisplayName("an English line uses a term when it names it as a whole word, any case")
    void usedIn() {
        GlossaryTerms.Term term = index().byId().get("drifting_carriage");
        assertTrue(term.isUsedIn("Stand on a drifting carriage to report it."));
        assertTrue(term.isUsedIn("Drifting carriages pass by."));
        assertFalse(term.isUsedIn("A drifting carriageway"));
    }

    @Test
    @DisplayName("templates keep only linked lines; a plain override beats the shipped template")
    void effectiveTemplates() {
        Map<String, String> shipped = TermTemplates.parse(new StringReader(
            "{\"a\": \"Na {{drifting_carriage:on}}\", \"b\": \"plain\", \"c\": \"{{echo}}\"}"));
        assertEquals(Set.of("a", "c"), shipped.keySet());
        Map<String, String> live = TermTemplates.effective(shipped, Set.of("c"),
            Map.of("d", "{{Echo}}!", "e", "no tokens"));
        assertEquals(Set.of("a", "d"), live.keySet());
    }

    @Test
    @DisplayName("the language overlay fills linked lines with the current term words")
    void overlayFills() {
        Language overlay = new OverlayLanguage(Language.getInstance(),
            Map.of("term.dungeontrain.drifting_carriage", "dryfujący wagon",
                "term.dungeontrain.drifting_carriage.form.on", "dryfującym wagonie"),
            Map.of("report", "Stań na {{drifting_carriage:on}}. {{Drifting_carriage}}!"));
        assertEquals("Stań na dryfującym wagonie. Dryfujący wagon!", overlay.getOrDefault("report", "x"));
        assertTrue(overlay.has("report"));
    }
}
