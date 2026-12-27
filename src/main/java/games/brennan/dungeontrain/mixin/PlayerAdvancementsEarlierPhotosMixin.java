package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import games.brennan.dungeontrain.advancement.EarlierPhotoTiles;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

/**
 * Tells {@link EarlierPhotoTiles} whose tab is being worked out, so {@link AdvancementVisibilityEvaluatorMixin}
 * can keep that player's photo advancements with old photos in sight.
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsEarlierPhotosMixin {

    @Shadow
    private ServerPlayer player;

    @WrapMethod(method = "updateTreeVisibility")
    private void dungeontrain$forThisPlayer(AdvancementNode root, Set<AdvancementHolder> added,
                                            Set<ResourceLocation> removed, Operation<Void> original) {
        EarlierPhotoTiles.during(this.player, () -> original.call(root, added, removed));
    }
}
