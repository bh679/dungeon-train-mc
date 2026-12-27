package games.brennan.dungeontrain.compat;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link LootModifierOrder}: Dungeon Train's loot modifiers run after every other mod's. */
final class LootModifierOrderTest {

    private static final String STRIP = "dungeontrain:strip_disabled_mod_items";
    private static final String FRESH = "dungeontrain:mark_fresh_gear";
    private static final String TOTEM = "dungeontrain:evoker_totem";
    private static final String CITY = "deeperdarker:resonarium_upgrade_from_ancient_city";
    private static final String EVOKER = "dungeontotems:evoker_totems";

    private static Map<ResourceLocation, String> modifiers(String... ids) {
        Map<ResourceLocation, String> map = new LinkedHashMap<>();
        for (String id : ids) map.put(ResourceLocation.parse(id), id);
        return map;
    }

    private static List<String> ordered(Map<ResourceLocation, String> in) {
        return List.copyOf(LootModifierOrder.dungeonTrainLast(in).values());
    }

    @Test
    @DisplayName("ours move to the end in their own order; the others keep theirs")
    void oursLast() {
        assertEquals(List.of(EVOKER, CITY, STRIP, FRESH, TOTEM),
            ordered(modifiers(TOTEM, FRESH, EVOKER, STRIP, CITY)));
    }

    @Test
    @DisplayName("a missing modifier is skipped, and the input is left alone")
    void missingAndUnchanged() {
        Map<ResourceLocation, String> in = modifiers(STRIP, CITY);
        assertEquals(List.of(CITY, STRIP), ordered(in));
        assertEquals(List.of(STRIP, CITY), List.copyOf(in.values()));
        assertEquals(List.of(), ordered(modifiers()));
    }
}
