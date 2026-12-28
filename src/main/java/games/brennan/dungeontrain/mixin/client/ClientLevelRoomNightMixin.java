package games.brennan.dungeontrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.client.RoomNightSky;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Night in a room with a Night sky: its light, sky colour, clouds and stars. See {@link RoomNightSky}. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelRoomNightMixin {

    @ModifyExpressionValue(
            method = {"getSkyDarken(F)F", "getSkyColor", "getCloudColor", "getStarBrightness"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getTimeOfDay(F)F")
    )
    private float dungeontrain$roomNight(float original) {
        return RoomNightSky.timeOfDay(original);
    }
}
