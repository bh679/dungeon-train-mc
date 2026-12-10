package games.brennan.dungeontrain.client.localization.edit;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import games.brennan.dungeontrain.client.localization.glossary.GlossaryTerms;
import games.brennan.dungeontrain.client.localization.glossary.TermTemplate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The language the game just built, with the player's translation overrides layered on top.
 * Installed through {@link Language#inject} by {@link TranslationOverrides}.
 *
 * <p>A {@link Language} subclass rather than a mixin on {@code ClientLanguage#getOrDefault},
 * for a reason that is easy to miss: {@code TranslatableContents} caches its decomposed parts
 * against the <i>identity</i> of {@code Language.getInstance()} and only re-resolves when that
 * instance changes. Overriding the lookup in place would leave every already-rendered component
 * showing the old text until something else forced a reload — which is exactly the "my edit
 * didn't apply" bug this whole layer exists to avoid. Swapping the instance invalidates those
 * caches for free.</p>
 *
 * <p>Everything except the lookup delegates, including {@link #isDefaultRightToLeft()} and
 * {@link #getVisualOrder} — an override is a different string in the same language, so it must
 * keep that language's bidi handling.</p>
 *
 * <p>It also fills in glossary-linked lines ({@link TermTemplate}): a key with a template is read
 * as that template filled with this language's current term words — overrides first, so a
 * translator's new word for "drifting carriage" reaches every linked line at once. Filled lines are
 * cached for the life of this instance; any change to words or templates installs a new one.</p>
 */
public final class OverlayLanguage extends Language {

    private final Language delegate;
    private final Map<String, String> overrides;
    private final Map<String, String> templates;
    private final Map<String, String> filled = new ConcurrentHashMap<>();

    /** @param overrides key → replacement text; taken as an immutable copy. */
    public OverlayLanguage(Language delegate, Map<String, String> overrides) {
        this(delegate, overrides, Map.of());
    }

    /**
     * @param overrides key → replacement text; taken as an immutable copy
     * @param templates key → glossary-linked line, filled on lookup; taken as an immutable copy
     */
    public OverlayLanguage(Language delegate, Map<String, String> overrides,
                           Map<String, String> templates) {
        this.delegate = delegate;
        this.overrides = Map.copyOf(overrides);
        this.templates = Map.copyOf(templates);
    }

    /**
     * The language this one wraps. {@link TranslationOverrides} re-wraps the delegate rather than
     * the overlay when overrides change, so repeated edits can never stack overlays on overlays.
     */
    public Language delegate() {
        return delegate;
    }

    public int overrideCount() {
        return overrides.size();
    }

    public int templateCount() {
        return templates.size();
    }

    @Override
    public String getOrDefault(String key, String fallback) {
        String template = templates.get(key);
        if (template != null) {
            return filled.computeIfAbsent(key, k -> TermTemplate.fill(template, this::termWord));
        }
        return raw(key, fallback);
    }

    /** A term's word in this language, as overridden — never itself a template. */
    private String termWord(String termId, String form) {
        return raw(GlossaryTerms.keyFor(termId, form), null);
    }

    private String raw(String key, String fallback) {
        String override = overrides.get(key);
        return override != null ? override : delegate.getOrDefault(key, fallback);
    }

    @Override
    public boolean has(String key) {
        return overrides.containsKey(key) || templates.containsKey(key) || delegate.has(key);
    }

    @Override
    public boolean isDefaultRightToLeft() {
        return delegate.isDefaultRightToLeft();
    }

    @Override
    public FormattedCharSequence getVisualOrder(FormattedText text) {
        return delegate.getVisualOrder(text);
    }
}
