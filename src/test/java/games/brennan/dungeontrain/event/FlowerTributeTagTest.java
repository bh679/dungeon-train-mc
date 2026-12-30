package games.brennan.dungeontrain.event;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.chat.LiveChatTexts;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What counts as planting a tribute: the shipped {@link FlowerTributeEvents#TRIBUTE_FLOWERS} block tag. */
class FlowerTributeTagTest {

    /** Named without {@code required: false}. VanillaBackport's shelf mushroom has a minecraft id too, but is not vanilla 1.21.1. */
    private static final Set<String> VANILLA = Set.of(
            "minecraft:red_mushroom", "minecraft:brown_mushroom", "minecraft:crimson_fungus",
            "minecraft:warped_fungus");

    @Test
    @DisplayName("Flowers, saplings and small mushrooms count, those no vanilla tag holds by name")
    void flowersSaplingsAndMushroomsCount() throws IOException {
        Set<String> tags = new HashSet<>();
        Set<String> blocks = new HashSet<>();
        for (JsonElement value : values()) {
            String id = idOf(value);
            (id.startsWith("#") ? tags : blocks).add(id);
        }
        assertEquals(Set.of("#minecraft:small_flowers", "#minecraft:tall_flowers", "#minecraft:saplings"), tags);
        assertEquals(Set.of(
            "betterend:aeridium", "betterend:blooming_cooksonia", "betterend:flamaea", "betterend:globulagus",
            "betterend:lutebus", "betterend:needlegrass", "betterend:orango", "betterend:tenanea_flowers",
            "betterend:blossom_berry_seed", "betterend:blue_vine_seed", "betterend:end_lily_seed",
            "betterend:end_lotus_seed", "betterend:glowing_pillar_seed", "betterend:lumecorn_seed",
            "minecraft:red_mushroom", "minecraft:brown_mushroom", "minecraft:crimson_fungus",
            "minecraft:warped_fungus", "minecraft:shelf_mushroom", "biomesoplenty:toadstool",
            "biomesoplenty:glowshroom", "betternether:orange_mushroom", "betternether:bone_mushroom",
            "betternether:hook_mushroom", "betternether:wall_mushroom_red",
            "betternether:wall_mushroom_brown", "betternether:lucis_spore", "betterend:bolux_mushroom",
            "betterend:chorus_mushroom_seed", "betterend:small_amaranita_mushroom",
            "betterend:small_jellyshroom"), blocks);
    }

    @Test
    @DisplayName("A modded plant is optional, or the whole tag fails to load without its mod")
    void moddedFlowersAreOptional() throws IOException {
        for (JsonElement value : values()) {
            String id = idOf(value);
            if (id.startsWith("#minecraft:") || VANILLA.contains(id)) continue;
            assertTrue(value.isJsonObject() && !value.getAsJsonObject().get("required").getAsBoolean(), id);
        }
    }

    @Test
    @DisplayName("Every mushroom in the tag is told as one, by key and by name, and no flower is")
    void mushroomsAreKnown() throws IOException {
        Set<String> mushrooms = new HashSet<>();
        for (JsonElement value : values()) {
            String id = idOf(value);
            if (id.startsWith("#")) continue;
            String name = id.substring(id.indexOf(':') + 1).replace('_', ' ');
            boolean byKey = LiveChatTexts.isMushroom(new Honour("A", "B", "x", "block." + id.replace(':', '.'), 0, 0));
            assertEquals(byKey, LiveChatTexts.isMushroom(new Honour("A", "B", name, null, 0, 0)), id);
            if (byKey) mushrooms.add(id);
        }
        assertEquals(Set.of("minecraft:red_mushroom", "minecraft:brown_mushroom", "minecraft:crimson_fungus",
            "minecraft:warped_fungus", "minecraft:shelf_mushroom", "biomesoplenty:toadstool", "biomesoplenty:glowshroom",
            "betternether:orange_mushroom", "betternether:bone_mushroom", "betternether:hook_mushroom",
            "betternether:wall_mushroom_red", "betternether:wall_mushroom_brown", "betternether:lucis_spore",
            "betterend:bolux_mushroom", "betterend:chorus_mushroom_seed", "betterend:small_amaranita_mushroom",
            "betterend:small_jellyshroom"), mushrooms);
        for (String flower : new String[] {"Poppy", "Spore Blossom", "Oak Sapling", "Wither Rose"}) {
            assertFalse(LiveChatTexts.isMushroom(new Honour("A", "B", flower, null, 0, 0)), flower);
        }
    }

    private static String idOf(JsonElement value) {
        return value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString();
    }

    private static JsonArray values() throws IOException {
        String path = "/data/dungeontrain/tags/block/" + FlowerTributeEvents.TRIBUTE_FLOWERS.location().getPath() + ".json";
        try (InputStream in = FlowerTributeTagTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("values");
        }
    }
}
