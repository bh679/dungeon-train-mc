package games.brennan.dungeontrain.client.links;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.ClientOptionsTab;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Where one Options setting is, in words: {@code Options / Dungeon Train / General / Difficulty}. It is what the
 * relay's {@code /options} command sends; {@link ChatLinks} draws it as a link to the setting, in the player's
 * language. Anywhere else (Discord, an older game) it still says where to look.
 *
 * <p>The words are the English names in {@code options_catalog.json}, the list the relay's command reads too.
 * Only {@link #settings listed} settings are in it, so rows a player isn't told about stay out. A setting this
 * build doesn't know links its tab.</p>
 */
public final class SettingsPath {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RESOURCE = "/assets/dungeontrain/options_catalog.json";
    private static final String SEPARATOR = " / ";

    /** How every path starts. */
    public static final String PREFIX = "Options / Dungeon Train / ";

    /** A setting, or a whole tab when {@code row} is null. */
    public record Target(ClientOptionsTab tab, @Nullable ClientOptionsTab.Row row) {}

    /** A path's words after {@link #PREFIX}, and what they point at. */
    record Entry(String words, Target target) {}

    /** Longest first: a tab's settings before the tab, "Backups per version" before "Backups". */
    private static final List<Entry> ENTRIES = load();

    private SettingsPath() {}

    /**
     * The settings on {@code tab} that can be linked, in the order the screen shows them: not the headings,
     * the rows built on the spot (no name of their own), the Chinese-only row, or the dev build's, the perks' and the creative-only ones.
     */
    public static List<ClientOptionsTab.Row> settings(ClientOptionsTab tab) {
        return ClientOptionsTab.rowsFor(tab, false, true, true, false, false, false).stream()
            .filter(row -> row.captionKey() != null && !ClientOptionsTab.isHeading(row)).toList();
    }

    /** A tab's or setting's id in the list: {@code DEATH_RECORDING} is {@code death-recording}. */
    public static String slug(Enum<?> name) {
        return name.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The longest path whose words stand at {@code from} in {@code text} (right after a {@link #PREFIX}), or null. */
    @Nullable
    static Entry at(String text, int from) {
        for (Entry e : ENTRIES) {
            int end = from + e.words().length();
            if (text.startsWith(e.words(), from) && (end == text.length() || !Character.isLetterOrDigit(text.charAt(end)))) return e;
        }
        return null;
    }

    private static List<Entry> load() {
        try (InputStream in = SettingsPath.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("missing from the jar");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return read(JsonParser.parseReader(reader).getAsJsonObject());
            }
        } catch (IOException | RuntimeException e) {
            // Chat still works; a setting's path just stays plain text.
            LOGGER.error("[DungeonTrain] Could not read {}", RESOURCE, e);
            return List.of();
        }
    }

    private static List<Entry> read(JsonObject root) {
        List<Entry> out = new ArrayList<>();
        JsonObject mod = root.getAsJsonArray("mods").get(0).getAsJsonObject();
        for (JsonElement t : mod.getAsJsonArray("tabs")) {
            JsonObject tab = t.getAsJsonObject();
            ClientOptionsTab target = ClientOptionsTab.valueOf(constant(tab));
            String words = tab.get("name").getAsString();
            out.add(new Entry(words, new Target(target, null)));
            for (JsonElement s : tab.getAsJsonArray("settings")) {
                JsonObject row = s.getAsJsonObject();
                out.add(new Entry(words + SEPARATOR + row.get("name").getAsString(),
                    new Target(target, ClientOptionsTab.Row.valueOf(constant(row)))));
            }
        }
        out.sort(Comparator.comparingInt((Entry e) -> e.words().length()).reversed());
        return List.copyOf(out);
    }

    private static String constant(JsonObject named) {
        return named.get("id").getAsString().toUpperCase(Locale.ROOT).replace('-', '_');
    }
}
