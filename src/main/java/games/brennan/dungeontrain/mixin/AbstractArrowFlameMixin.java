package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.difficulty.EnchantSoftCurves;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Flame past I sets the target alight for longer: vanilla's fixed 5 s becomes
 * {@link EnchantSoftCurves#flameBurnSeconds} (5 s per level) for an arrow fired from a Flame bow.
 * Any other burning arrow keeps vanilla's 5 s.
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowFlameMixin {

    @ModifyArg(method = "onHitEntity",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"))
    private float dungeontrain$flameLevelBurn(float seconds) {
        AbstractArrow self = (AbstractArrow) (Object) this;
        ItemStack weapon = self.getWeaponItem();
        if (weapon == null || weapon.isEmpty()) return seconds;
        int level = self.level().registryAccess().lookup(Registries.ENCHANTMENT)
            .flatMap(r -> r.get(Enchantments.FLAME))
            .map(flame -> EnchantmentHelper.getItemEnchantmentLevel(flame, weapon))
            .orElse(0);
        return level > 1 ? EnchantSoftCurves.flameBurnSeconds(level) : seconds;
    }
}
