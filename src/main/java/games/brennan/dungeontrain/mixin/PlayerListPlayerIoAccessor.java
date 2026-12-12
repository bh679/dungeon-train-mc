package games.brennan.dungeontrain.mixin;

import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The player-file store, so the consignment market can write a guest's {@code playerdata} file alone,
 * without that player's stats and advancements files ({@code market/MarketSave}): those hold no items.
 */
@Mixin(PlayerList.class)
public interface PlayerListPlayerIoAccessor {
    @Accessor("playerIo")
    PlayerDataStorage dungeontrain$playerIo();
}
