package games.brennan.dungeontrain.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Saves ONE player's file, so the consignment market can land a trade with that player's inventory
 * without writing every other player too ({@code market/MarketSave}). Virtual: on a singleplayer world
 * the integrated server's override also refreshes the host's copy that {@code level.dat} is written from.
 */
@Mixin(PlayerList.class)
public interface PlayerListSaveInvoker {
    @Invoker("save")
    void dungeontrain$save(ServerPlayer player);
}
