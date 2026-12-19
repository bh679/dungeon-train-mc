package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.player.RecipeCarryOver;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

/**
 * The two ends of {@link RecipeCarryOver}: note every unlock, and put the player's saved recipes into the
 * book before it is sent whole (joining, and after a data reload). The login event is too late for that: the
 * book has already gone to the client.
 */
@Mixin(ServerRecipeBook.class)
public abstract class ServerRecipeBookMixin {

    @Inject(method = "addRecipes", at = @At("RETURN"))
    private void dungeontrain$keepUnlocked(Collection<RecipeHolder<?>> recipes, ServerPlayer player,
                                           CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValueI() > 0) RecipeCarryOver.onUnlocked(player, (ServerRecipeBook) (Object) this, recipes);
    }

    @Inject(method = "sendInitialRecipeBook", at = @At("HEAD"))
    private void dungeontrain$restoreSaved(ServerPlayer player, CallbackInfo ci) {
        RecipeCarryOver.restore(player, (ServerRecipeBook) (Object) this);
    }
}
