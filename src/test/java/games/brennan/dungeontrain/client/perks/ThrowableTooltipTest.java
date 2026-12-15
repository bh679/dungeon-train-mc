package games.brennan.dungeontrain.client.perks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a thrown-before item's hover text says. */
final class ThrowableTooltipTest {

    /** The number a line's effect shows, inside its unit when it has one. */
    private static Object shown(ThrowKind kind, int points) {
        Object arg = ((TranslatableContents) ThrowableTooltip.effect(kind, points).getContents()).getArgs()[0];
        return arg instanceof Component c ? ((TranslatableContents) c.getContents()).getArgs()[0] : arg;
    }

    @Test
    @DisplayName("the numbers are the throw's own at the points held")
    void numbers() {
        assertEquals("2", shown(ThrowKind.SNOWBALL, 1));
        assertEquals("3.5", shown(ThrowKind.SLIMEBALL, 3));
        assertEquals("3.5", shown(ThrowKind.MAGMA_CREAM, 3));
        assertEquals("1.5", shown(ThrowKind.FIRE_CHARGE, 3));
        assertEquals("24", shown(ThrowKind.EGG, 3));
    }

    @Test
    @DisplayName("damage is in hearts, a wind charge's with its own half heart")
    void damage() {
        assertEquals("2", ThrowableTooltip.hearts(ThrowKind.SNOWBALL, 1));
        assertEquals("2.5", ThrowableTooltip.hearts(ThrowKind.WIND_CHARGE, 1));
        assertEquals("4", ThrowableTooltip.hearts(ThrowKind.EGG, 3));
    }

    @Test
    @DisplayName("every throw has its three lines and its words")
    void words() throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
            .resolve("src/main/resources/assets/dungeontrain/lang/en_us.json"))).getAsJsonObject();
        for (ThrowKind kind : ThrowKind.values()) {
            assertEquals(3, ThrowableTooltip.lines(kind, 1).size());
            assertTrue(lang.has(ThrowableTooltip.KEY + kind.name().toLowerCase(Locale.ROOT)), kind.name());
        }
    }
}
