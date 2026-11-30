package games.brennan.dungeontrain.trader.consign;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * The trader's item book, for building an ask: every item the player has a crafting recipe for (their
 * recipe book) plus every item they have held in any life ({@link GlobalItemsSeen}). Sorted ids, so
 * the client can show and search them.
 */
public final class ItemBook {

    private ItemBook() {}

    public static List<String> forPlayer(ServerPlayer player) {
        TreeSet<String> ids = new TreeSet<>();
        var server = player.getServer();
        if (server != null) {
            Collection<RecipeHolder<?>> recipes = server.getRecipeManager().getRecipes();
            for (RecipeHolder<?> holder : recipes) {
                if (!player.getRecipeBook().contains(holder)) continue;
                ItemStack result = holder.value().getResultItem(player.registryAccess());
                if (!result.isEmpty()) ids.add(BuiltInRegistries.ITEM.getKey(result.getItem()).toString());
            }
        }
        for (ResourceLocation id : GlobalItemsSeen.items(player.getUUID())) ids.add(id.toString());
        ids.remove("minecraft:air");
        ids.removeIf(id -> Untradable.is(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))));
        return List.copyOf(ids);
    }
}
