package games.brennan.dungeontrain.compat;

import com.google.common.collect.ImmutableMap;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/**
 * Runs Dungeon Train's global loot modifiers after every other mod's.
 *
 * <p>NeoForge collects the modifiers in a {@code HashMap}, so they run in hash order whatever
 * {@code global_loot_modifiers.json} says. {@link StripDisabledItemsLootModifier} ran before Deeper Darker
 * added its upgrade templates to ancient city chests, so disabled items reached players, who were then
 * flagged for holding them. Applied on load by {@code mixin/LootModifierManagerOrderMixin}.</p>
 */
public final class LootModifierOrder {

    /** DT's modifiers, in the order they run once every other mod's are done. */
    static final List<ResourceLocation> LAST = List.of(
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "strip_disabled_mod_items"),
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "mark_fresh_gear"),
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "evoker_totem"));

    private LootModifierOrder() {}

    /** A copy of {@code modifiers} with {@link #LAST} moved to the end; the others keep their order. */
    public static <T> ImmutableMap<ResourceLocation, T> dungeonTrainLast(Map<ResourceLocation, T> modifiers) {
        ImmutableMap.Builder<ResourceLocation, T> ordered = ImmutableMap.builder();
        modifiers.forEach((id, modifier) -> {
            if (!LAST.contains(id)) ordered.put(id, modifier);
        });
        for (ResourceLocation id : LAST) {
            T modifier = modifiers.get(id);
            if (modifier != null) ordered.put(id, modifier);
        }
        return ordered.build();
    }
}
