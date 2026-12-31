package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.event.FriendlySweep;
import games.brennan.dungeontrain.event.OwnPetProtectionEvents;
import games.brennan.dungeontrain.event.OwnSummonSweep;
import games.brennan.dungeontrain.event.friendly.FriendlyFire;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sword sweeps skip friendly PlayerMobs ({@link FriendlySweep}), the player's own protected pets
 * ({@link OwnPetProtectionEvents#isSparedBySweep}), the mobs they summoned or converted
 * ({@link OwnSummonSweep}), and other players with their mobs ({@link FriendlyFire}).
 *
 * <p>The sweep loop already skips the player's allies, and that is the only {@code isAlliedTo} call in
 * {@code attack}. Hooked here rather than in the damage event because vanilla knocks a swept mob back
 * before it deals the damage and applies Fire Aspect after it, and the damage event can't tell a sweep from a direct hit.</p>
 */
@Mixin(Player.class)
public abstract class PlayerSweepFriendMixin {

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean dungeontrain$sweepSparesFriends(Player self, Entity swept, Operation<Boolean> original) {
        return original.call(self, swept)
            || FriendlySweep.isSpared(self, swept)
            || OwnPetProtectionEvents.isSparedBySweep(self, swept)
            || OwnSummonSweep.isSpared(self, swept)
            || FriendlyFire.isBlocked(self, swept);
    }
}
