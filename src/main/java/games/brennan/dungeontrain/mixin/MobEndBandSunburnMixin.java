package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import games.brennan.dungeontrain.worldgen.DisintegrationBand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Daylight never sets a mob alight in the End band. The band is a stretch of the overworld, so the sun is
 * still up there by day, behind a sky that shows none. Covers every look of the band and its full span, like
 * the lightning in {@code EndBandWeatherEvents}. Fire from anything else is untouched.
 */
@Mixin(Mob.class)
public abstract class MobEndBandSunburnMixin {

    /** Vanilla's answer first: the band is read only on the rare tick a mob would catch fire. */
    @ModifyReturnValue(method = "isSunBurnTick", at = @At("RETURN"))
    private boolean dungeontrain$noSunburnInEndBand(boolean burns) {
        if (!burns) return false;
        Mob self = (Mob) (Object) this;
        if (!(self.level() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) return true;
        return DisintegrationBand.middleRampAt(level, self.getBlockX(), self.getBlockZ()) <= 0.0;
    }
}
