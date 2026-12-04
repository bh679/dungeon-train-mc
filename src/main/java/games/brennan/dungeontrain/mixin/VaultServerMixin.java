package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.difficulty.VaultStatBoost;
import games.brennan.dungeontrain.editor.LuckyBonusRoller;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeontrain.loot.VaultFinds;
import games.brennan.dungeontrain.perks.effects.hoarder.HoarderLuck;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * A vault that carries a DT loot pool ({@link VaultLoot}) rewards from that pool, rolled for the
 * player unlocking it, and shows the pool's items spinning inside. A vault without one is left to
 * vanilla's loot table. Either way the reward's stats get the vault's boost ({@link VaultStatBoost}),
 * and a player with Luck (their own, or the Hoarder Luck perk's roll, {@link HoarderLuck}) gets the Best
 * tier rolled again ({@link LuckyBonusRoller#vaultBestExtraRolls}), or
 * some or all of a second roll on a vault with no Best tier ({@link LuckyBonusRoller#vaultExtraCount}).
 * A pool vault ejects its Basic items first and its Best items last ({@link VaultLoot#ejectOrder}).
 * Everything else (the key check, taking the key, remembering who has been rewarded) stays vanilla.
 */
@Mixin(VaultBlockEntity.Server.class)
public abstract class VaultServerMixin {

    /** Action-bar line shown when Luck adds to a vault's reward; {@code %s} = items added. */
    private static final String MSG_VAULT_BONUS = "chat.dungeontrain.lucky_loot.vault_bonus";

    @Shadow
    private static List<ItemStack> resolveItemsToEject(ServerLevel level, VaultConfig config, BlockPos pos,
                                                       Player player) {
        throw new AssertionError();
    }

    @Inject(method = "resolveItemsToEject", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$rollPoolReward(ServerLevel level, VaultConfig config, BlockPos pos,
                                                    Player player, CallbackInfoReturnable<List<ItemStack>> cir) {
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
        List<ItemStack> all = withLuckyRolls(rewards, level, config, pos, player);
        // Vanilla ejects from the list's end: a pool vault's list is reversed so Basic comes out first, Best last.
        if (VaultLoot.hasPool(level.getBlockEntity(pos))) all = VaultLoot.ejectOrder(all);
        List<ItemStack> boosted = VaultStatBoost.boosted(all, VaultStatBoost.tierOf(state));
        VaultFinds.onRewards(level, pos, state, player, boosted);
        return boosted;
    }

    /**
     * {@code rewards} plus Luck's bonus. A vault whose pool has a Best tier rolls that tier again, once
     * with Luck I and twice with Luck II and up ({@link LuckyBonusRoller#vaultBestExtraRolls}), after the
     * reward so the Best items stay last. Any other vault (no DT pool, or no Best tier) adds what Luck
     * keeps of one more Basic roll ({@link LuckyBonusRoller#vaultExtraCount}): the pool rolled again on a
     * pass of its own, or vanilla's loot table rolled again. The Luck is rolled once per unlock and counts
     * the Hoarder Luck perk ({@link HoarderLuck#luckFor}).
     */
    private static List<ItemStack> withLuckyRolls(List<ItemStack> rewards, ServerLevel level, VaultConfig config,
                                                  BlockPos pos, Player player) {
        if (rewards.isEmpty()) return rewards;
        float luck = player instanceof ServerPlayer sp ? HoarderLuck.luckFor(sp, level.getRandom()) : player.getLuck();
        if (luck <= 0f) return rewards;
        List<ItemStack> bonus = luckyBestRolls(level, pos, player, luck);
        if (bonus.isEmpty()) bonus = luckyBasicRoll(level, config, pos, player, luck);
        if (bonus.isEmpty()) return rewards;
        List<ItemStack> all = new ArrayList<>(rewards);
        all.addAll(bonus);
        player.displayClientMessage(Component.translatable(MSG_VAULT_BONUS, bonus.size()), true);
        return List.copyOf(all);
    }

    /** Luck's extra Best rolls (passes 1..n); empty for a vault with no Best tier. */
    private static List<ItemStack> luckyBestRolls(ServerLevel level, BlockPos pos, Player player, float luck) {
        int extra = LuckyBonusRoller.vaultBestExtraRolls(luck);
        List<ItemStack> out = new ArrayList<>();
        for (int pass = 1; pass <= extra; pass++) {
            List<ItemStack> roll = VaultLoot.rollBestForPlayer(level.getBlockEntity(pos), player.getUUID(),
                level.registryAccess(), pass).orElse(List.of());
            if (roll.isEmpty() && pass == 1) return List.of();
            out.addAll(roll);
        }
        return out;
    }

    /** What Luck keeps of one more Basic roll, for a vault with no Best tier. */
    private static List<ItemStack> luckyBasicRoll(ServerLevel level, VaultConfig config, BlockPos pos, Player player,
                                                  float luck) {
        List<ItemStack> extra = VaultLoot.rollForPlayer(level.getBlockEntity(pos), player.getUUID(),
                level.registryAccess(), 1)
            .orElseGet(() -> resolveItemsToEject(level, config, pos, player));
        int kept = LuckyBonusRoller.vaultExtraCount(luck, extra.size(), level.getRandom());
        return kept <= 0 ? List.of() : extra.subList(0, kept);
    }

    @Inject(method = "getRandomDisplayItemFromLootTable", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$showPoolItem(ServerLevel level, BlockPos pos, ResourceKey<LootTable> table,
                                                  CallbackInfoReturnable<ItemStack> cir) {
        VaultLoot.displayItem(level.getBlockEntity(pos), level.getRandom()).ifPresent(cir::setReturnValue);
    }
}
