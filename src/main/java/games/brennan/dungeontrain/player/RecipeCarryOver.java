package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Collection;
import java.util.List;

/**
 * Keeps a player's recipe book from run to run. Vanilla saves it in the world, and every run is a new
 * world, so unlocks are also kept in {@link GlobalRecipesKnown} and put back when a book is first sent.
 *
 * <p>Free Play, perks test worlds and creative add nothing, as with
 * {@link games.brennan.dungeontrain.trader.consign.ItemsSeenEvents}, but do get the saved recipes.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class RecipeCarryOver {

    private RecipeCarryOver() {}

    /** Called from {@code ServerRecipeBookMixin} once {@code recipes} have been unlocked. */
    public static void onUnlocked(ServerPlayer player, ServerRecipeBook book, Collection<RecipeHolder<?>> recipes) {
        if (!records(player)) return;
        // The book leaves out special recipes (dyeing, fireworks), so only what it took is kept.
        List<ResourceLocation> ids = knownOf(book, recipes);
        if (!ids.isEmpty()) GlobalRecipesKnown.addAll(player.getUUID(), ids);
    }

    /**
     * Called from {@code ServerRecipeBookMixin} just before the whole book is sent. Adds straight to the book:
     * unlocking them the normal way would show a toast and a "new" glow for each one, and fire its triggers.
     */
    public static void restore(ServerPlayer player, ServerRecipeBook book) {
        if (player instanceof FakePlayer) return;
        var manager = player.server.getRecipeManager();
        for (ResourceLocation id : GlobalRecipesKnown.known(player.getUUID())) {
            manager.byKey(id).ifPresent(book::add);
        }
    }

    /**
     * A player with no record yet may be part way through a run that began before recipes were kept: start the
     * record from this world's book. Only then, so a session that was Free Play can't slip in later.
     */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (GlobalRecipesKnown.hasAny(player.getUUID())) return;
        onUnlocked(player, player.getRecipeBook(), player.server.getRecipeManager().getRecipes());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        GlobalRecipesKnown.evict(event.getEntity().getUUID());
    }

    private static boolean records(ServerPlayer player) {
        return !(player instanceof FakePlayer) && !player.isCreative() && !player.isSpectator()
            && !RunIntegrity.isOffRecord(player);
    }

    private static List<ResourceLocation> knownOf(ServerRecipeBook book, Collection<RecipeHolder<?>> recipes) {
        return recipes.stream().filter(book::contains).<ResourceLocation>map(RecipeHolder::id).toList();
    }
}
