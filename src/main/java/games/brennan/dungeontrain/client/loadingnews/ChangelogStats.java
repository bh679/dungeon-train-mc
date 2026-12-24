package games.brennan.dungeontrain.client.loadingnews;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * How much the changelog held when this jar was built: its changes, the months they span and the
 * average a day. Written by the {@code generateChangelogStats} build step, so the loading story
 * about the changelog tells the truth without going online.
 */
public record ChangelogStats(int changes, int months, int perDay) {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RESOURCE = "/assets/dungeontrain/changelog_stats.json";

    /** This jar's numbers, read once; empty when they are missing or make no sense. */
    public static Optional<ChangelogStats> get() {
        return Holder.STATS;
    }

    /** {@link #changes} grouped the way {@code languageCode} (a Minecraft one, like {@code de_de}) writes it. */
    public String changesText(String languageCode) {
        Locale locale = Locale.forLanguageTag(languageCode.replace('_', '-'));
        // French and Russian group with no-break spaces, which the game's own font does not have.
        return NumberFormat.getIntegerInstance(locale).format(changes).replace('\u202f', ' ').replace('\u00a0', ' ');
    }

    /** Throws when a number is missing or below one. */
    static ChangelogStats parse(String body) {
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        return new ChangelogStats(positive(json, "changes"), positive(json, "months"), positive(json, "per_day"));
    }

    private static int positive(JsonObject json, String name) {
        if (!json.has(name)) throw new IllegalArgumentException("no " + name);
        int value = json.get(name).getAsInt();
        if (value < 1) throw new IllegalArgumentException(name + " is " + value);
        return value;
    }

    private static Optional<ChangelogStats> load() {
        try (InputStream in = ChangelogStats.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LOGGER.warn("[DungeonTrain] {} missing from the jar; the changelog loading story is skipped", RESOURCE);
                return Optional.empty();
            }
            return Optional.of(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] could not read {}; the changelog loading story is skipped", RESOURCE, e);
            return Optional.empty();
        }
    }

    private static final class Holder {
        private static final Optional<ChangelogStats> STATS = load();
    }
}
