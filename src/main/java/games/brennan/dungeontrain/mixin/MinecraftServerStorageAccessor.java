package games.brennan.dungeontrain.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The world's storage handle, so the consignment market can write {@code level.dat} (where a
 * singleplayer host's inventory lives) the moment items move, without a full chunk save. See
 * {@code market/MarketSave}.
 */
@Mixin(MinecraftServer.class)
public interface MinecraftServerStorageAccessor {
    @Accessor("storageSource")
    LevelStorageSource.LevelStorageAccess dungeontrain$storageSource();
}
