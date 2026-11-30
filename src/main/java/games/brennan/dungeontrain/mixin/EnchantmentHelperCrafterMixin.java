package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perks.effects.crafter.CrafterEnchantMenu;
import games.brennan.dungeontrain.perks.effects.crafter.Reenchant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import games.brennan.dungeontrain.perks.effects.crafter.CrafterPerks;
import games.brennan.dungeontrain.perks.effects.crafter.EnchantContext;
import games.brennan.dungeontrain.perks.effects.crafter.EnchantGroups;
import games.brennan.dungeontrain.perks.effects.crafter.EnchantTableReach;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.stream.Stream;

/**
 * Crafter perks inside the static enchantment helper, which knows no player:
 * <ul>
 *   <li><b>Enchant Max</b>: a table roll that landed on the highest level the table can reach for the
 *       item climbs by its group's bonus at the rank {@code EnchantmentMenuCrafterMixin} put on
 *       {@link EnchantContext}, held to the levels its bookshelves allow ({@link EnchantTableReach}).</li>
 *   <li><b>Enchant Bonus</b>: the paths that read a known entity's gear (attack damage, knockback,
 *       fall damage, post-attack effects, equipment iteration, the per-entity level lookup) push that
 *       entity as the owner for their duration, so {@code CrafterEnchantBonus} can raise the levels.</li>
 *   <li><b>Re-enchant</b>: while an enchanting table lays out its rows, an enchanted book is priced
 *       as a plain book ({@link Reenchant#rollStack}); vanilla gives it no enchantability.</li>
 * </ul>
 */
@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperCrafterMixin {

    @ModifyVariable(method = "getEnchantmentCost", at = @At("HEAD"), argsOnly = true)
    private static ItemStack dungeontrain$priceBookAsBook(ItemStack stack) {
        return EnchantContext.enchantMenu() instanceof CrafterEnchantMenu ? Reenchant.rollStack(stack) : stack;
    }

    @Inject(method = "getAvailableEnchantmentResults", at = @At("RETURN"))
    private static void dungeontrain$rollPastMax(int level, ItemStack stack, Stream<Holder<Enchantment>> possible,
                                                 CallbackInfoReturnable<List<EnchantmentInstance>> cir) {
        int rank = EnchantContext.enchantMaxRank();
        int shelfLevels = EnchantContext.enchantMaxShelfLevels();
        if (rank <= 0 || shelfLevels <= 0) return;
        List<EnchantmentInstance> list = cir.getReturnValue();
        if (list == null || list.isEmpty()) return;
        int maxPower = EnchantTableReach.tableMaxPower(stack.getEnchantmentValue());
        for (int i = 0; i < list.size(); i++) {
            EnchantmentInstance rolled = list.get(i);
            Enchantment enchantment = rolled.enchantment.value();
            int bonus = CrafterPerks.groupBonus(rank, EnchantGroups.indexOf(rolled.enchantment));
            int top = EnchantTableReach.tableTopLevel(enchantment::getMinCost, enchantment.getMaxLevel(), maxPower);
            int raised = EnchantTableReach.rolledLevel(rolled.level, top, bonus, shelfLevels);
            if (raised != rolled.level) list.set(i, new EnchantmentInstance(rolled.enchantment, raised));
        }
    }

    @Inject(method = {"modifyDamage", "modifyKnockback", "modifyFallBasedDamage"}, at = @At("HEAD"))
    private static void dungeontrain$enterAttack(ServerLevel level, ItemStack tool, Entity target, DamageSource source,
                                                 float value, CallbackInfoReturnable<Float> cir) {
        EnchantContext.pushOwner(source.getEntity());
    }

    @Inject(method = {"modifyDamage", "modifyKnockback", "modifyFallBasedDamage"}, at = @At("RETURN"))
    private static void dungeontrain$leaveAttack(ServerLevel level, ItemStack tool, Entity target, DamageSource source,
                                                 float value, CallbackInfoReturnable<Float> cir) {
        EnchantContext.popOwner();
    }

    @Inject(method = "doPostAttackEffectsWithItemSource", at = @At("HEAD"))
    private static void dungeontrain$enterPostAttack(ServerLevel level, Entity target, DamageSource source,
                                                     ItemStack itemSource, CallbackInfo ci) {
        EnchantContext.pushOwner(source.getEntity());
    }

    @Inject(method = "doPostAttackEffectsWithItemSource", at = @At("RETURN"))
    private static void dungeontrain$leavePostAttack(ServerLevel level, Entity target, DamageSource source,
                                                     ItemStack itemSource, CallbackInfo ci) {
        EnchantContext.popOwner();
    }

    @Inject(method = "getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I",
            at = @At("HEAD"))
    private static void dungeontrain$enterEntityLevel(Holder<Enchantment> enchantment, LivingEntity entity,
                                                      CallbackInfoReturnable<Integer> cir) {
        EnchantContext.pushOwner(entity);
    }

    @Inject(method = "getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I",
            at = @At("RETURN"))
    private static void dungeontrain$leaveEntityLevel(Holder<Enchantment> enchantment, LivingEntity entity,
                                                      CallbackInfoReturnable<Integer> cir) {
        EnchantContext.popOwner();
    }

    @Inject(method = "runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;"
                     + "Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentInSlotVisitor;)V",
            at = @At("HEAD"))
    private static void dungeontrain$enterSlotIteration(ItemStack stack, EquipmentSlot slot, LivingEntity entity,
                                                        EnchantmentHelper.EnchantmentInSlotVisitor visitor, CallbackInfo ci) {
        EnchantContext.pushOwner(entity);
    }

    @Inject(method = "runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;"
                     + "Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentInSlotVisitor;)V",
            at = @At("RETURN"))
    private static void dungeontrain$leaveSlotIteration(ItemStack stack, EquipmentSlot slot, LivingEntity entity,
                                                        EnchantmentHelper.EnchantmentInSlotVisitor visitor, CallbackInfo ci) {
        EnchantContext.popOwner();
    }
}
