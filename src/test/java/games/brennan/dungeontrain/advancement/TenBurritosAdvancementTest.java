package games.brennan.dungeontrain.advancement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rules of {@link TenBurritosAdvancement}: how many, and which other advancements it touches. */
class TenBurritosAdvancementTest {

    @Test
    @DisplayName("nine is not enough, ten is")
    void threshold() {
        assertFalse(TenBurritosAdvancement.isEnough(9));
        assertTrue(TenBurritosAdvancement.isEnough(10));
        assertTrue(TenBurritosAdvancement.isEnough(11));
    }

    @Test
    @DisplayName("hidden, granted by code only, and drawn in The Secrete Menu")
    void shippedJson() throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(
            RepoPaths.advancements().resolve(TenBurritosAdvancement.ID.getPath() + ".json"))).getAsJsonObject();
        assertEquals("dungeontrain:secrete_menu/root", json.get("parent").getAsString());
        assertTrue(json.getAsJsonObject("display").get("hidden").getAsBoolean());
        json.getAsJsonObject("criteria").entrySet().forEach(e -> assertEquals("minecraft:impossible",
            e.getValue().getAsJsonObject().get("trigger").getAsString()));
    }

    @Test
    @DisplayName("neither the burrito nor All Out Of Secrets needs it, and a reset keeps it")
    void neverRequired() {
        assertFalse(CompletionistAdvancement.isRequiredId(TenBurritosAdvancement.ID, Set.of(), true));
        assertTrue(TabCompleteAdvancements.leftOut(TabGateways.layout()).contains(TenBurritosAdvancement.ID.toString()));
        assertFalse(StartAgainAdvancement.isWiped(TenBurritosAdvancement.ID, false, true));
    }

    @Test
    @DisplayName("it stands on the rest of the profile, so a record needs that profile verified")
    void derivedGrant() {
        assertTrue(CompletionistAdvancement.isDerivedGrant(TenBurritosAdvancement.ID));
    }
}
