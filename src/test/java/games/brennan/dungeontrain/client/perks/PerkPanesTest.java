package games.brennan.dungeontrain.client.perks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.perks.aura.AuraDraws;
import games.brennan.dungeontrain.perks.aura.AuraLadder;
import games.brennan.dungeontrain.perks.effects.crafter.CrafterPerks;
import games.brennan.dungeontrain.perks.effects.lover.GoodGifterMath.Offering;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The perks' second screens: which perks have one, and what each says. */
final class PerkPanesTest {

    private static JsonObject lang() throws IOException {
        return JsonParser.parseString(Files.readString(Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
            .resolve("src/main/resources/assets/dungeontrain/lang/en_us.json"))).getAsJsonObject();
    }

    @Test
    @DisplayName("seven perks have a second screen; others none")
    void which() {
        for (String id : List.of("persuade-enemy", "throwables", "enchant-max", "enchant-bonus", "good-gifter", "aura", "debuff-aura")) {
            assertNotNull(PerkPane.of(id), id);
        }
        assertNull(PerkPane.of("health"));
    }

    @Test
    @DisplayName("every enchantment group has an icon, and the first point gives every one a level")
    void groups() {
        assertEquals(CrafterPerks.GROUPS, EnchantGroupsPane.ICONS.size());
        for (int i = 0; i < CrafterPerks.GROUPS; i++) assertEquals(1, CrafterPerks.groupBonus(1, i));
    }

    @Test
    @DisplayName("Good Gifter: the cat's odds at 6 points, and a name for every offering")
    void offers() throws IOException {
        assertEquals(83, GoodGifterPane.tamePercent(Offering.RIGHT_FOOD, 6));
        assertEquals(58, GoodGifterPane.tamePercent(Offering.SIMILAR_FOOD, 6));
        assertEquals(25, GoodGifterPane.tamePercent(Offering.OTHER_ANIMAL_FOOD, 6));
        assertEquals(100, GoodGifterPane.tamePercent(Offering.RIGHT_FOOD, 40));
        JsonObject lang = lang();
        for (Offering o : Offering.values()) {
            assertTrue(lang.has(GoodGifterPane.nameKey(o)), o.name());
            assertEquals(o == Offering.NOTHING, GoodGifterPane.example(o) == null, o.name());
        }
    }

    @Test
    @DisplayName("an aura effect counts as drawn only while the points reach its draw")
    void drawn() {
        ResourceLocation a = ResourceLocation.withDefaultNamespace("speed"), b = ResourceLocation.withDefaultNamespace("haste");
        AuraDraws draws = new AuraDraws(List.of(a, b), List.of());
        AuraLadder.Shape one = new AuraLadder.Shape(new int[] {3}, 0);
        assertEquals(0, AuraPane.drawnAt(a, draws, one));
        assertEquals(-1, AuraPane.drawnAt(b, draws, one));
        assertEquals(-1, AuraPane.drawnAt(ResourceLocation.withDefaultNamespace("luck"), draws, one));
        assertEquals(-1, AuraPane.drawnAt(a, AuraDraws.EMPTY, one));
    }
}
