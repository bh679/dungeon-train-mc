package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.block.VaultGreen;
import games.brennan.dungeontrain.difficulty.VaultStatBoost;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeontrain.editor.VaultLuck;
import games.brennan.dungeontrain.loot.VaultFinds;
import games.brennan.dungeonperks.perks.effects.hoarder.HoarderLuck;
import games.brennan.dungeontrain.tribute.TributeVaultOpen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.block.entity.vault.VaultServerData;
import net.minecraft.world.level.block.entity.vault.VaultSharedData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * A vault that carries a DT loot pool ({@link VaultLoot}) rewards from that pool, rolled for the
 * player unlocking it, and shows the pool's items spinning inside. A vault without one is left to
 * vanilla's loot table. Either way the reward's stats get the vault's boost ({@link VaultStatBoost}),
 * and the luck the player unlocks it with (their own, or the Hoarder Luck perk's roll, {@link HoarderLuck}) adds
 * extra Best and Basic rolls on top, or with Bad Luck holds back some Basic items ({@link VaultLuck}).
 * A pool vault ejects its Basic items first and its Best items last ({@link VaultLoot#ejectOrder}).
 * Everything else (the key check, taking the key, remembering who has been rewarded) stays vanilla.
 */
@Mixin(VaultBlockEntity.Server.class)
public abstract class VaultServerMixin {

    /** Action-bar line shown when Luck adds to a vault's reward; {@code %s} = items added. */
    private static final String MSG_VAULT_BONUS = "chat.dungeontrain.lucky_loot.vault_bonus";
    /** Action-bar line shown when Bad Luck holds back part of a vault's reward; {@code %s} = items held back. */
    private static final String MSG_VAULT_CRUMBLE = "chat.dungeontrain.lucky_loot.vault_crumble";

    @Shadow
    private static List<ItemStack> resolveItemsToEject(ServerLevel level, VaultConfig config, BlockPos pos,
                                                       Player player) {
        throw new AssertionError();
    }

    /** A tribute vault ({@link TributeVaultOpen}): note whether this unlock is made with its key. */
    @Inject(method = "tryInsertKey", at = @At("HEAD"))
    private static void dungeontrain$tributeBegin(ServerLevel level, BlockPos pos, BlockState state, VaultConfig config,
                                                  VaultServerData serverData, VaultSharedData sharedData,
                                                  Player player, ItemStack stack, CallbackInfo ci) {
        TributeVaultOpen.begin(TributeVaultOpen.isTributeVault(state) && TributeVaultOpen.isKey(stack));
    }

    @Inject(method = "tryInsertKey", at = @At("RETURN"))
    private static void dungeontrain$tributeEnd(ServerLevel level, BlockPos pos, BlockState state, VaultConfig config,
                                                VaultServerData serverData, VaultSharedData sharedData,
                                                Player player, ItemStack stack, CallbackInfo ci) {
        TributeVaultOpen.end();
    }

    /** A tribute vault opens with any hand, its key or not. */
    @ModifyExpressionValue(method = "tryInsertKey", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/vault/VaultBlockEntity$Server;isValidToInsert(Lnet/minecraft/world/level/block/entity/vault/VaultConfig;Lnet/minecraft/world/item/ItemStack;)Z"))
    private static boolean dungeontrain$tributeAnyHand(boolean valid, @Local(argsOnly = true) BlockState state) {
        return valid || TributeVaultOpen.isTributeVault(state);
    }

    /** ... and takes only its key: whatever else the hand held stays there. */
    @WrapOperation(method = "tryInsertKey", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"))
    private static void dungeontrain$tributeKeepItem(ItemStack stack, int amount, LivingEntity entity,
                                                     Operation<Void> original,
                                                     @Local(argsOnly = true) BlockState state,
                                                     @Local(argsOnly = true) VaultConfig config) {
        if (TributeVaultOpen.isTributeVault(state) && !TributeVaultOpen.isKey(stack)) return;
        original.call(stack, amount, entity);
    }

    @Inject(method = "resolveItemsToEject", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$rollPoolReward(ServerLevel level, VaultConfig config, BlockPos pos,
                                                    Player player, CallbackInfoReturnable<List<ItemStack>> cir) {
        if (TributeVaultOpen.isTributeVault(level.getBlockState(pos))) {
            cir.setReturnValue(TributeVaultOpen.payOut(level, pos, player));
            return;
        }
        VaultLoot.rollForPlayer(level.getBlockEntity(pos), player.getUUID(), level.registryAccess())
            .ifPresent(cir::setReturnValue);
    }

    /**
     * Hooked on the call rather than the method's return: a pool reward cancels the method at its
     * head above, and would skip a return hook. Covers pool and loot-table rewards alike. Luck's extra
     * rolls are added first, so they get the boost too. Rare finds ({@link VaultFinds}) are claimed here
     * too, after the boost, from the stacks that will be ejected.
     */
    @ModifyExpressionValue(method = "tryInsertKey", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/vault/VaultBlockEntity$Server;resolveItemsToEject(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/block/entity/vault/VaultConfig;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)Ljava/util/List;"))
    private static List<ItemStack> dungeontrain$boostRewardStats(List<ItemStack> rewards,
                                                                 @Local(argsOnly = true) ServerLevel level,
                                                                 @Local(argsOnly = true) VaultConfig config,
                                                                 @Local(argsOnly = true) BlockPos pos,
                                                                 @Local(argsOnly = true) BlockState state,
                                                                 @Local(argsOnly = true) Player player) {
        // A tribute vault hands back the player's own items as they were stored: no luck, boost or finds.
        if (TributeVaultOpen.isTributeVault(state)) return rewards;
        List<ItemStack> all = withLuckyRolls(rewards, level, config, pos, player);
        // Counted over the whole reward, so neither several key drops nor Luck's extra rolls beat the limit.
        if (VaultGreen.isGreen(state)) all = VaultLoot.limitGreenKeys(all);
        // Vanilla ejects from the list's end: a pool vault's list is reversed so Basic comes out first, Best last.
        if (VaultLoot.hasPool(level.getBlockEntity(pos))) all = VaultLoot.ejectOrder(all);
        List<ItemStack> boosted = VaultStatBoost.boosted(all, VaultStatBoost.tierOf(state));
        VaultFinds.onRewards(level, pos, state, player, boosted);
        return boosted;
    }

    /**
     * {@code rewards} as Luck changes them, the luck rolled once per unlock with the Hoarder Luck perk counted
     * ({@link HoarderLuck#luckFor}). Luck appends its extra rolls ({@link VaultLuck#planFor}): Basic ones, then
     * Best ones, so the Best items stay last. Bad Luck holds back some of the reward's Basic items.
     */
    private static List<ItemStack> withLuckyRolls(List<ItemStack> rewards, ServerLevel level, VaultConfig config,
                                                  BlockPos pos, Player player) {
        if (rewards.isEmpty()) return rewards;
        float luck = player instanceof ServerPlayer sp ? HoarderLuck.luckFor(sp, level.getRandom()) : player.getLuck();
        if (luck < 0f) return withBadLuck(rewards, luck, level, pos, player);
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return rewards;
        VaultLuck.Plan plan = VaultLuck.planFor(luck, VaultLoot.luckCoin(be, player.getUUID()));
        if (plan.total() <= 0) return rewards;
        List<ItemStack> best = new ArrayList<>();
        int basicRolls = plan.basic();
        for (int pass = 1; pass <= plan.best(); pass++) {
            List<ItemStack> roll = VaultLoot.rollBestForPlayer(be, player.getUUID(), level.registryAccess(), pass)
                .orElse(List.of());
            // No Best tier (or one that rolls nothing): that roll is a Basic one instead.
            if (roll.isEmpty()) basicRolls++;
            else best.addAll(roll);
        }
        List<ItemStack> bonus = new ArrayList<>();
        for (int pass = 1; pass <= basicRolls; pass++) {
            bonus.addAll(VaultLoot.rollForPlayer(be, player.getUUID(), level.registryAccess(), pass)
                .orElseGet(() -> resolveItemsToEject(level, config, pos, player)));
        }
        bonus.addAll(best);
        if (bonus.isEmpty()) return rewards;
        List<ItemStack> all = new ArrayList<>(rewards);
        all.addAll(bonus);
        player.displayClientMessage(Component.translatable(MSG_VAULT_BONUS, bonus.size()), true);
        return List.copyOf(all);
    }

    /**
     * {@code rewards} without the Basic items Bad Luck holds back ({@link VaultLuck#basicLostFor}). The reward
     * lists its Basic items first and its Best ones last, so only the front part is ever trimmed.
     */
    private static List<ItemStack> withBadLuck(List<ItemStack> rewards, float luck, ServerLevel level, BlockPos pos,
                                               Player player) {
        int bestCount = VaultLoot.rollBestForPlayer(level.getBlockEntity(pos), player.getUUID(),
            level.registryAccess(), 0).map(List::size).orElse(0);
        int basicCount = Math.max(0, rewards.size() - bestCount);
        int lost = VaultLuck.basicLostFor(luck, basicCount, rewards.size(), level.getRandom());
        if (lost <= 0) return rewards;
        List<ItemStack> all = new ArrayList<>(rewards);
        for (int i = 0; i < lost; i++) all.remove(level.getRandom().nextInt(basicCount - i));
        player.displayClientMessage(Component.translatable(MSG_VAULT_CRUMBLE, lost), true);
        return List.copyOf(all);
    }

    @Inject(method = "getRandomDisplayItemFromLootTable", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$showPoolItem(ServerLevel level, BlockPos pos, ResourceKey<LootTable> table,
                                                  CallbackInfoReturnable<ItemStack> cir) {
        VaultLoot.displayItem(level.getBlockEntity(pos), level.getRandom()).ifPresent(cir::setReturnValue);
    }
}
