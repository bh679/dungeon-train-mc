package games.brennan.dungeontrain.client.links;

import games.brennan.dungeontrain.client.ClientOptionsTab;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * The address of one Options setting, {@code https://dungeon.training/options/?general/difficulty}: what the
 * relay's {@code /options} command sends. In game it draws as a link straight to the setting; anywhere else it
 * is a page saying where to find it.
 *
 * <p>Only {@link #settings listed} settings count. The list is baked into {@code options_catalog.json}, which the
 * relay copies for its autocomplete and its public page, so rows a player isn't told about stay out of it.</p>
 *
 * <p>Pure: no Minecraft on any path.</p>
 */
public final class SettingsAddress {

    public static final String BASE = "https://dungeon.training/options/?";

    /** A setting, or a whole tab when {@code row} is null. */
    public record Target(ClientOptionsTab tab, @Nullable ClientOptionsTab.Row row) {}

    private SettingsAddress() {}

    /**
     * The settings on {@code tab} that can be linked, in the order the screen shows them: not the headings,
     * the rows built on the spot (no name of their own), the Chinese-only row, or the dev build's, the perks' and the creative-only ones.
     */
    public static List<ClientOptionsTab.Row> settings(ClientOptionsTab tab) {
        return ClientOptionsTab.rowsFor(tab, false, true, true, false, false, false).stream()
            .filter(row -> row.captionKey() != null && !ClientOptionsTab.isHeading(row)).toList();
    }

    /** A tab's or setting's name in an address: {@code DEATH_RECORDING} is {@code death-recording}. */
    public static String slug(Enum<?> name) {
        return name.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** What {@code uri} points at, or null when it isn't the address of a listed setting. The host is the caller's check. */
    @Nullable
    static Target parse(URI uri) {
        String path = uri.getRawPath();
        String query = uri.getRawQuery();
        if (query == null || uri.getRawFragment() != null || !("/options/".equals(path) || "/options".equals(path))) return null;
        String[] parts = query.toLowerCase(Locale.ROOT).split("/", -1);
        if (parts.length > 2) return null;
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            if (!slug(tab).equals(parts[0])) continue;
            if (parts.length == 1) return new Target(tab, null);
            for (ClientOptionsTab.Row row : settings(tab)) {
                if (slug(row).equals(parts[1])) return new Target(tab, row);
            }
        }
        return null;
    }
}
