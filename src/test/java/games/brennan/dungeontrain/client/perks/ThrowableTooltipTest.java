package games.brennan.dungeontrain.client.perks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.perks.effects.warlock.PerkThrow;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a thrown-before item's hover text says. */
final class ThrowableTooltipTest {

    @BeforeAll
    static void bootstrap() { // the newer throws name their potion effects
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static TranslatableContents contents(Component line) {
        return (TranslatableContents) line.getContents();
    }

    /** The number a line's effect shows, inside its unit when it has one. */
    private static Object shown(PerkThrow thrown, int points) {
        Object arg = contents(ThrowableTooltip.effects(thrown, points).get(0)).getArgs()[0];
        return arg instanceof Component c ? contents(c).getArgs()[0] : arg;
    }

    @Test
    @DisplayName("the numbers are the throw's own at the points held")
    void numbers() {
        assertEquals("2", shown(PerkThrow.SNOWBALL, 1));
        assertEquals("3.5", shown(PerkThrow.SLIMEBALL, 3));
        assertEquals("3.5", shown(PerkThrow.MAGMA_CREAM, 3));
        assertEquals("1.5", shown(PerkThrow.FIRE_CHARGE, 3));
        assertEquals("24", shown(PerkThrow.EGG, 3));
    }

    @Test
    @DisplayName("damage is in hearts, a wind charge's with its own half heart")
    void damage() {
        assertEquals("2", ThrowableTooltip.hearts(ThrowKind.SNOWBALL, 1));
        assertEquals("2.5", ThrowableTooltip.hearts(ThrowKind.WIND_CHARGE, 1));
        assertEquals("4", ThrowableTooltip.hearts(ThrowKind.EGG, 3));
    }

    @Test
    @DisplayName("a pearl says the most health it swaps at, and no damage")
    void pearl() {
        assertEquals("2 ♥", shown(PerkThrow.ENDER_PEARL, 1));
        assertEquals("20 ♥", shown(PerkThrow.ENDER_PEARL, 10));
        assertEquals(2, ThrowableTooltip.lines(PerkThrow.ENDER_PEARL, 1).size());
    }

    @Test
    @DisplayName("a skull says its blast and its wither")
    void skull() {
        assertEquals("1", shown(PerkThrow.WITHER_SKULL, 1));
        assertEquals(4, ThrowableTooltip.lines(PerkThrow.WITHER_SKULL, 1).size());
    }

    @Test
    @DisplayName("every line of every throw has its words")
    void words() throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
            .resolve("src/main/resources/assets/dungeontrain/lang/en_us.json"))).getAsJsonObject();
        for (PerkThrow thrown : PerkThrow.values()) {
            for (Component line : ThrowableTooltip.lines(thrown, 1)) {
                assertTrue(lang.has(contents(line).getKey()), thrown + " " + contents(line).getKey());
            }
        }
    }
}
