package games.brennan.dungeontrain.mixin.client;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The server a connection that is still being set up is headed for. The join handshake
 * ({@code client/join/JoinHandshakeClient}) needs it to reconnect after the player accepts the join
 * card; the game only exposes it once the player is in the world.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public interface ClientCommonListenerServerDataAccessor {
    @Accessor("serverData")
    ServerData dungeontrain$serverData();
}
