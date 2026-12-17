package games.brennan.dungeontrain.perks.effects.trader;

import games.brennan.dungeontrain.perks.PerksMod;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * What each kind of mob likes, for {@link PersuadeEnemy}. A group is a pair of tags with the same name,
 * {@code dungeontrain:persuade/<group>}: the mobs in it (entity type tag) and the gifts they take (item
 * tag). A mob in two groups takes either group's gifts; a mob in none can't be persuaded, which is how
 * bosses and PlayerMobs are left out.
 */
public final class PersuadeGifts {

    /** Tag folder, and the group names within it. */
    static final String FOLDER = "persuade/";
    public static final List<String> GROUP_NAMES = List.of(
        "zombies", "zombified_piglins", "crimson_walkers", "illagers", "deep_dark", "skeletons", "creepers",
        "spiders", "piglins", "hoglins", "ender", "slimes", "fire", "breezes", "guardians", "phantoms",
        "silverfish", "creakings", "nether_oddities", "wolves", "fish_eaters", "pandas", "bees", "llamas",
        "iron_golems");

    private record Group(TagKey<EntityType<?>> mobs, TagKey<Item> gifts) {}

    private static final List<Group> GROUPS = GROUP_NAMES.stream().map(PersuadeGifts::group).toList();

    /** Hostile mobs that fly at whoever is near and never pick a target, so always count as after you. */
    private static final TagKey<EntityType<?>> NEVER_TARGETS = TagKey.create(Registries.ENTITY_TYPE,
        ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE, "persuade_never_targets"));

    private PersuadeGifts() {}

    private static Group group(String name) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE, FOLDER + name);
        return new Group(TagKey.create(Registries.ENTITY_TYPE, id), TagKey.create(Registries.ITEM, id));
    }

    static boolean neverTargets(EntityType<?> type) {
        return type.is(NEVER_TARGETS);
    }

    /** Every item this kind of mob likes, for the gifts menu: all its groups' gifts, each once. */
    public static List<Item> giftsFor(EntityType<?> type) {
        return GROUPS.stream().filter(group -> type.is(group.mobs()))
            .flatMap(group -> BuiltInRegistries.ITEM.getTag(group.gifts()).stream())
            .flatMap(HolderSet::stream).map(Holder::value).distinct().toList();
    }

    /** Whether {@code stack} is something this kind of mob likes. */
    public static boolean likes(EntityType<?> type, ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (Group group : GROUPS) {
            if (type.is(group.mobs()) && stack.is(group.gifts())) return true;
        }
        return false;
    }
}
