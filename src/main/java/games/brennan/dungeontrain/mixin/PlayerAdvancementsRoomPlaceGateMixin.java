package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.advancement.RoomPlaceAdvancementGate;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Refuse vanilla's biome and structure advancements inside a dimensional carriage's room — see
 * {@link RoomPlaceAdvancementGate} for the rule. Returning {@code false} is exactly what {@code award}
 * does for an already-granted criterion, so callers need no special case.
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsRoomPlaceGateMixin {

    @Shadow
    private ServerPlayer player;

    @Inject(method = "award", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$refusePlacesInRooms(AdvancementHolder holder, String criterion,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (RoomPlaceAdvancementGate.refuses(player, holder.id())) {
            cir.setReturnValue(false);
        }
    }
}
