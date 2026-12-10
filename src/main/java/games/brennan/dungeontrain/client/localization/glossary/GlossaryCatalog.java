package games.brennan.dungeontrain.client.localization.glossary;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the glossary meets the translation editor's list of lines.
 *
 * <p>A term's Basic word and its Plural are ordinary English lang keys, so they reach the editor
 * like any other line. A language's extra forms (Polish "on / in"…) have no English key at all —
 * English has no such form — so they are added here, each with the English word it is a form of as
 * its source. They must be in the catalog: submitting walks the catalog, and a form not in it would
 * never reach the relay.</p>
 */
public final class GlossaryCatalog {

    private static final String TERM_PREFIX = "term.dungeontrain.";

    private GlossaryCatalog() {}

    /**
     * Every form key {@code locale} fills that English does not have, in term then form order,
     * mapped to the English it translates.
     */
    public static Map<String, String> extraFormKeys(GlossaryTerms.Index index, String locale,
                                                    Map<String, String> english) {
        Map<String, String> out = new LinkedHashMap<>();
        List<GlossaryTerms.Form> forms = index.formsFor(locale);
        for (GlossaryTerms.Term term : index.sorted()) {
            String basic = english.getOrDefault(basicKeyOf(term), term.englishName());
            // English's plural is the term's second spelling ("drifting carriages"); Plural is a
            // form every language may fill, not a key every language must carry.
            String plural = english.getOrDefault(
                TermTemplate.formKey(term.id(), GlossaryTerms.PLURAL),
                term.mentions().size() > 1 ? term.mentions().get(1) : basic);
            for (GlossaryTerms.Form form : forms) {
                if (form.id().isEmpty()) {
                    continue;
                }
                String key = TermTemplate.formKey(term.id(), form.id());
                if (!english.containsKey(key)) {
                    out.put(key, form.id().startsWith(GlossaryTerms.PLURAL) ? plural : basic);
                }
            }
        }
        return out;
    }

    /** The key holding a term's Basic word. */
    public static String basicKeyOf(GlossaryTerms.Term term) {
        return term.key().isEmpty() ? TermTemplate.basicKey(term.id()) : term.key();
    }

    /**
     * The term whose Basic word {@code key} is, or null. Only Basic keys: the Glossary list shows
     * one row per term, and that row opens every form at once.
     */
    public static GlossaryTerms.Term termOfBasicKey(GlossaryTerms.Index index, String key) {
        if (key == null) {
            return null;
        }
        for (GlossaryTerms.Term term : index.byId().values()) {
            if (key.equals(basicKeyOf(term))) {
                return term;
            }
        }
        return null;
    }

    /** Whether {@code key} holds any glossary word (Basic, Plural or an extra form). */
    public static boolean isTermKey(GlossaryTerms.Index index, String key) {
        return key != null && (key.startsWith(TERM_PREFIX) || termOfBasicKey(index, key) != null);
    }
}
