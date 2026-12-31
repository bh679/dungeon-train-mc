package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.nap.party.PartyRow;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/** Words shared by the host's list and the guests' requests. */
final class PartyText {

    static final String PREFIX = "gui.dungeontrain.party.";

    private PartyText() {}

    static Component of(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }

    /** "a bed", or what works there instead. */
    static Component place(PartyRow.Place place) {
        return of("place." + place.name().toLowerCase(Locale.ROOT));
    }

    /** "Alex, Kit and Robin". */
    static Component names(List<Component> names) {
        if (names.isEmpty()) return Component.empty();
        Component all = names.get(0);
        for (int i = 1; i < names.size(); i++) {
            all = i == names.size() - 1 ? of("and", all, names.get(i))
                : Component.empty().append(all).append(", ").append(names.get(i));
        }
        return all;
    }

    /** "1:42". */
    static String clock(int seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
