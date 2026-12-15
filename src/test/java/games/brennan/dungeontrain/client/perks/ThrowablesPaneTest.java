package games.brennan.dungeontrain.client.perks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the Throwables screen says about each throw. */
final class ThrowablesPaneTest {

    private static double at(ThrowKind kind, int points) {
        return ((PerkStats.Num) ThrowablesPane.amount(kind, points)).value();
    }

    @Test
    @DisplayName("each throw's number is the one the throw uses")
    void numbers() {
        assertEquals(3.5, at(ThrowKind.SNOWBALL, 3), 1e-6);
        assertEquals(3.5, at(ThrowKind.MAGMA_CREAM, 3), 1e-6);
        assertEquals(1.5, at(ThrowKind.FIRE_CHARGE, 3), 1e-6);
        assertEquals(24.0, at(ThrowKind.EGG, 3), 1e-6);
        assertEquals(1.0, at(ThrowKind.WIND_CHARGE, 3), 1e-6);
        assertEquals(3.5, at(ThrowKind.CLAY_BALL, 3), 1e-6);
        assertEquals(3.5, at(ThrowKind.NETHER_BRICK, 3), 1e-6);
        assertEquals(1.5, at(ThrowKind.WITHER_SKULL, 3), 1e-6);
    }

    @Test
    @DisplayName("the pearl shows 2 hearts a point, the swap's own limit")
    void pearl() {
        for (int points : new int[] {1, 3, 20}) {
            PerkStats.Num shown = (PerkStats.Num) ThrowablesPane.pearlAmount(points);
            assertEquals(4.0 * points, shown.value(), 1e-6);
            assertEquals(PerkStats.Unit.HEARTS, shown.unit());
        }
    }

    @Test
    @DisplayName("every kind of throw has its word")
    void words() throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
            .resolve("src/main/resources/assets/dungeontrain/lang/en_us.json"))).getAsJsonObject();
        for (ThrowKind kind : ThrowKind.values()) {
            assertTrue(lang.has("gui.dungeontrain.perks.throws." + kind.name().toLowerCase(Locale.ROOT)), kind.name());
        }
        assertTrue(lang.has("gui.dungeontrain.perks.throws." + ThrowablesPane.PEARL));
    }

    @Test
    @DisplayName("the card's icons are the screen's throws, in its order, so pointing at one explains that one")
    void iconsMatchThrows() {
        assertEquals(PerkStats.icons("throwables").stream().map(Object::toString).toList(),
            ThrowablesPane.items().stream().map(i -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).toString()).toList());
    }

    @Test
    @DisplayName("every throw's details use words that exist, at any points")
    void details() throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
            .resolve("src/main/resources/assets/dungeontrain/lang/en_us.json"))).getAsJsonObject();
        for (ThrowKind kind : ThrowKind.values()) {
            for (int points : new int[]{1, 3, 10, 100}) {
                var lines = new java.util.ArrayList<>(ThrowablesPane.details(kind, points));
                lines.addAll(ThrowablesPane.pearlDetails(points));
                assertTrue(!lines.isEmpty(), kind.name());
                for (var line : lines) {
                    String key = ((net.minecraft.network.chat.contents.TranslatableContents) line.getContents()).getKey();
                    assertTrue(lang.has(key), key);
                }
            }
        }
    }
}
