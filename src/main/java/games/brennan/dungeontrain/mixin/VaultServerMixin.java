package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import games.brennan.dungeontrain.difficulty.VaultStatBoost;
import games.brennan.dungeontrain.editor.LuckyBonusRoller;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeontrain.loot.VaultFinds;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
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
import java.util.OptionalInt;

/**
 * A vault that carries a DT loot pool ({@link VaultLoot}) rewards from that pool, rolled for the
 * player unlocking it, and shows the pool's items spinning inside. A vault without one is left to
 * vanilla's loot table. Either way the reward's stats get the vault's boost ({@link VaultStatBoost}),
 * and a player with Luck gets some or all of a second roll on top ({@link LuckyBonusRoller#vaultExtraCount}).
 * A pool vault ejects its Basic items first, Luck's extras next and its Best items last ({@link VaultLoot#ejectOrder}).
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
        List<ItemStack> extras = luckyExtras(rewards, level, config, pos, player);
        // A pool vault comes out Basic first, Luck's extras next, Best last (vanilla ejects from the list's end).
        OptionalInt basic = VaultLoot.rollBasicCount(level.getBlockEntity(pos), player.getUUID(), level.registryAccess());
        List<ItemStack> all;
        if (basic.isPresent()) {
            all = VaultLoot.ejectOrder(rewards, basic.getAsInt(), extras);
        } else {
            all = new ArrayList<>(rewards);
            all.addAll(extras);
        }
        List<ItemStack> boosted = VaultStatBoost.boosted(all, VaultStatBoost.tierOf(state));
        VaultFinds.onRewards(level, pos, state, player, boosted);
        return boosted;
    }

    /**
     * What Luck keeps of one more roll ({@link LuckyBonusRoller#vaultExtraCount}): the vault's pool rolled
     * again on a pass of its own, or vanilla's loot table rolled again. Empty without Luck.
     */
    private static List<ItemStack> luckyExtras(List<ItemStack> rewards, ServerLevel level, VaultConfig config,
                                               BlockPos pos, Player player) {
        if (player.getLuck() <= 0f || rewards.isEmpty()) return List.of();
        List<ItemStack> extra = VaultLoot.rollForPlayer(level.getBlockEntity(pos), player.getUUID(),
                level.registryAccess(), 1)
            .orElseGet(() -> resolveItemsToEject(level, config, pos, player));
        int kept = LuckyBonusRoller.vaultExtraCount(player.getLuck(), extra.size(), level.getRandom());
        if (kept <= 0) return List.of();
        player.displayClientMessage(Component.translatable(MSG_VAULT_BONUS, kept), true);
        return List.copyOf(extra.subList(0, kept));
    }

    @Inject(method = "getRandomDisplayItemFromLootTable", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$showPoolItem(ServerLevel level, BlockPos pos, ResourceKey<LootTable> table,
                                                  CallbackInfoReturnable<ItemStack> cir) {
        VaultLoot.displayItem(level.getBlockEntity(pos), level.getRandom()).ifPresent(cir::setReturnValue);
    }
}
