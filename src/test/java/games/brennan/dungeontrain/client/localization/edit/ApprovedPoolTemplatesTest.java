package games.brennan.dungeontrain.client.localization.edit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Approved lines keep their glossary links when the relay sends them back. */
class ApprovedPoolTemplatesTest {

    private static final String WITH_TEMPLATES = """
        { "ok": true, "locale": "pl_pl",
          "overrides": { "lang": { "a": "Stań na dryfującym wagonie.", "b": "Przyjedź" }, "books": {} },
          "templates": { "lang": { "a": "Stań na {{drifting_carriage:loc}}.", "b": "no tokens here" } } }""";

    private static final String WITHOUT = """
        { "ok": true, "locale": "pl_pl",
          "overrides": { "lang": { "a": "Stań na dryfującym wagonie." }, "books": {} } }""";

    @Test
    @DisplayName("a relay template replaces the filled line; a template with no terms is ignored")
    void keepsLinks() {
        ApprovedPool pool = ApprovedTranslationsFetcher.parse("pl_pl", WITH_TEMPLATES, "1.0.0");
        assertEquals("Stań na {{drifting_carriage:loc}}.", pool.all().lang().get("a"));
        assertEquals("Przyjedź", pool.all().lang().get("b"));
    }

    @Test
    @DisplayName("a relay without templates still yields the plain, correct lines")
    void oldRelay() {
        ApprovedPool pool = ApprovedTranslationsFetcher.parse("pl_pl", WITHOUT, "1.0.0");
        assertEquals("Stań na dryfującym wagonie.", pool.all().lang().get("a"));
    }
}
