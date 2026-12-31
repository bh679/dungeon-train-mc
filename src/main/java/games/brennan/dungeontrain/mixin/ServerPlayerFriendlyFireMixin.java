package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import games.brennan.dungeontrain.event.friendly.FriendlyFire;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Players can't harm each other ({@link FriendlyFire}). Vanilla and Dungeon Perks both ask
 * {@code canHarmPlayer} before a player, a pet or a minion goes for somebody.
 *
 * <p>Not the server's own {@code pvp} switch: with that off, vanilla also stops your own TNT and arrows
 * from hurting you.</p>
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerFriendlyFireMixin {

    @ModifyReturnValue(method = "canHarmPlayer", at = @At("RETURN"))
    private boolean dungeontrain$friendsAreSafe(boolean canHarm, Player other) {
        return canHarm && !FriendlyFire.isBlocked((ServerPlayer) (Object) this, other);
    }
}
