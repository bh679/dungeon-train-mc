package games.brennan.dungeontrain.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Sets {@link ServerPlayer}'s private join protection, the three seconds after a login in which
 * nothing hurts the player. {@code player/leave/LeftBodyEvents} ends it for a player who owes a death.
 */
@Mixin(ServerPlayer.class)
public interface ServerPlayerSpawnProtectionAccessor {

    @Accessor("spawnInvulnerableTime")
    void dungeontrain$setSpawnInvulnerableTime(int ticks);
}
