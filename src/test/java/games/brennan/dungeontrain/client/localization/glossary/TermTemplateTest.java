package games.brennan.dungeontrain.client.localization.glossary;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a linked line is filled in with a language's glossary words. */
class TermTemplateTest {

    private static final Map<String, String> POLISH = Map.of(
        "term.dungeontrain.drifting_carriage", "dryfujący wagon",
        "term.dungeontrain.drifting_carriage.form.on", "dryfującym wagonie",
        "term.dungeontrain.echo", "echo");

    private static final TermTemplate.Words WORDS =
        (term, form) -> POLISH.get(TermTemplate.formKey(term, form));

    @Test
    @DisplayName("a form token is filled with that form of the term")
    void fillsForm() {
        assertEquals("Stań na dryfującym wagonie, aby go zgłosić.",
            TermTemplate.fill("Stań na {{drifting_carriage:on}}, aby go zgłosić.", WORDS));
    }

    @Test
    @DisplayName("a form the language has not filled falls back to Basic, never shows raw")
    void fallsBackToBasic() {
        assertEquals("Do dryfujący wagon",
            TermTemplate.fill("Do {{drifting_carriage:into}}", WORDS));
    }

    @Test
    @DisplayName("a term with no words reads as its id with spaces")
    void unknownTerm() {
        assertEquals("a riding trader", TermTemplate.fill("a {{riding_trader}}", WORDS));
    }

    @Test
    @DisplayName("a capitalised token capitalises the word for the start of a sentence")
    void capitalises() {
        assertEquals("Echo idzie. Dryfujący wagon płynie.",
            TermTemplate.fill("{{Echo}} idzie. {{Drifting_carriage}} płynie.", WORDS));
        assertEquals("Élan", TermTemplate.capitalise("élan"));
    }

    @Test
    @DisplayName("plain text, %s and single braces are left alone")
    void plain() {
        assertEquals("Hello %s {name} {{", TermTemplate.fill("Hello %s {name} {{", WORDS));
        assertFalse(TermTemplate.hasTokens("{{Not a token}}"));
        assertEquals("", TermTemplate.fill(null, WORDS));
    }

    @Test
    @DisplayName("tokens report term, form and capitalisation, and write back the same way")
    void tokens() {
        List<TermTemplate.Token> tokens = TermTemplate.tokens("{{Echo}} on {{drifting_carriage:on}}");
        assertEquals(2, tokens.size());
        assertEquals("echo", tokens.get(0).termId());
        assertTrue(tokens.get(0).capitalised());
        assertEquals("on", tokens.get(1).form());
        assertEquals("{{Echo}}", TermTemplate.Token.write("echo", "", true));
        assertEquals("{{drifting_carriage:on}}", TermTemplate.Token.write("drifting_carriage", "on", false));
    }

    @Test
    @DisplayName("form keys sit under the Basic key")
    void keys() {
        assertEquals("term.dungeontrain.perk", TermTemplate.formKey("perk", ""));
        assertEquals("term.dungeontrain.perk.form.plural", TermTemplate.formKey("perk", "plural"));
    }
}
