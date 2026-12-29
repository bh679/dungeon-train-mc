package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.compat.photo.album.TributePhotos;
import games.brennan.dungeontrain.block.VaultTribute;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeontrain.event.AchievementEvents;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.UUID;

/**
 * A tribute vault's side of vanilla's unlock ({@code mixin.VaultServerMixin}): it opens with any hand, takes
 * only a Trial Key, doubles its cap for one, and pays out of the opener's own Tribute Chest. Who counts
 * as near it ({@code mixin.VaultSharedDataMixin}) is anyone it could pay with a key, so a player whose chest
 * holds only what needs the key still sees it lit and can bring one.
 */
public final class TributeVaultOpen {

    /** Whether the unlock running on this thread was made with a Trial Key. */
    private static final ThreadLocal<Boolean> KEYED = ThreadLocal.withInitial(() -> false);

    /** Action-bar line when a Trial Key would reach nothing more than an empty hand does. */
    static final String MSG_KEY_NOT_NEEDED = "chat.dungeontrain.tribute_vault.key_not_needed";
    /** ... when the chest holds something too valuable even with the key: a deeper vault pays more. */
    static final String MSG_KEY_NOT_NEEDED_DEEPER = MSG_KEY_NOT_NEEDED + ".deeper";
    /** ... when the chest is empty. */
    static final String MSG_KEY_NOT_NEEDED_EMPTY = MSG_KEY_NOT_NEEDED + ".empty";

    private TributeVaultOpen() {}

    public static boolean isTributeVault(BlockState state) {
        return VaultTribute.isTribute(state);
    }

    /**
     * {@code stack} is a tribute vault's key: a Trial Key. Judged on the item rather than the vault's saved
     * config, so vaults placed while it took the old Tribute Key take a Trial Key too.
     */
    public static boolean isKey(ItemStack stack) {
        return stack.is(Items.TRIAL_KEY);
    }

    /** An unlock attempt starts: remember whether it is made with the key. */
    public static void begin(boolean keyed) {
        KEYED.set(keyed);
    }

    public static void end() {
        KEYED.set(false);
    }

    /** The cap for the vault at {@code pos}, keyed or not. */
    public static long capAt(ServerLevel level, BlockPos pos, boolean keyed) {
        return TributeVaultPayout.capSixteenths(VaultLoot.depthOf(level.getBlockEntity(pos)), keyed);
    }

    /** {@code player}'s payout from the tribute vault at {@code pos}, taken out of their chest. */
    public static List<ItemStack> payOut(ServerLevel level, BlockPos pos, Player player) {
        if (!(player instanceof ServerPlayer sp)) return List.of();
        String key = TributeRoomKeys.keyFor(level, sp);
        boolean keyed = KEYED.get();
        // A key is only taken when it reaches something the vault couldn't pay without it. An empty
        // payout leaves vanilla's unlock undone: the key stays in hand and the vault stays open to them.
        if (keyed) {
            TributeVaultPayout.KeyVerdict verdict = TributeChests.keyVerdict(sp.getUUID(), key,
                capAt(level, pos, false), capAt(level, pos, true), level.registryAccess());
            if (verdict != TributeVaultPayout.KeyVerdict.UNLOCKS) {
                sp.displayClientMessage(Component.translatable(refusalLine(verdict)), true);
                level.playSound(null, pos, SoundEvents.VAULT_INSERT_ITEM_FAIL, SoundSource.BLOCKS);
                return List.of();
            }
        }
        // An open chest screen holds its own copy and saves it whole on its next change: shut it first,
        // or it would put the paid items back.
        if (sp.containerMenu instanceof TributeChestMenu) sp.closeContainer();
        long cap = capAt(level, pos, keyed);
        List<ItemStack> paid = TributeChests.payOut(sp.getUUID(), key, cap, capAt(level, pos, false),
            level.getRandom().nextLong(), level.registryAccess());
        if (paid.isEmpty()) level.playSound(null, pos, SoundEvents.VAULT_INSERT_ITEM_FAIL, SoundSource.BLOCKS);
        else AchievementEvents.markStashOpened(sp);
        // They were put in during another life, whose world held their pictures.
        return paid.stream().map(stack -> TributePhotos.settle(level.getServer(), stack)).toList();
    }

    /** The action-bar line a refused key shows. */
    static String refusalLine(TributeVaultPayout.KeyVerdict verdict) {
        return switch (verdict) {
            case EMPTY -> MSG_KEY_NOT_NEEDED_EMPTY;
            case TOO_VALUABLE -> MSG_KEY_NOT_NEEDED_DEEPER;
            default -> MSG_KEY_NOT_NEEDED;
        };
    }

    /** Whether the vault at {@code pos} counts {@code player} as near: it could pay them with a key. */
    public static boolean counts(ServerLevel level, BlockPos pos, UUID player) {
        ServerPlayer sp = level.getServer().getPlayerList().getPlayer(player);
        if (sp == null) return false;
        return TributeChests.canPay(player, TributeRoomKeys.keyFor(level, sp), capAt(level, pos, true),
            level.registryAccess());
    }
}
