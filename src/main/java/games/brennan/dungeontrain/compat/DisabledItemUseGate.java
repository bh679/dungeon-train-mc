package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Whether a player's held item does nothing because the run is live
 * ({@link DisabledModContent#UNUSABLE_IN_LIVE_RUNS}). Free Play keeps the item as its mod ships it. Test mode plays
 * like a live run, so it is blocked there too ({@link RunIntegrity#isOffRecord} explains the split).
 *
 * <p>The server decides. The client asks its synced Free Play badge, only so it doesn't predict a charge.</p>
 */
public final class DisabledItemUseGate {

    private DisabledItemUseGate() {}

    /** True when {@code user} is a player who may not use {@code stack} in this run. */
    public static boolean blocks(LivingEntity user, ItemStack stack) {
        if (!(user instanceof Player player) || stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return DisabledModContent.isUnusableInLiveRuns(id) && blocks(id, isFreePlay(player));
    }

    /** Id-level rule, split out so it is testable without a game. */
    static boolean blocks(ResourceLocation itemId, boolean freePlay) {
        return !freePlay && DisabledModContent.isUnusableInLiveRuns(itemId);
    }

    private static boolean isFreePlay(Player player) {
        return player instanceof ServerPlayer serverPlayer
            ? RunIntegrity.isCheated(serverPlayer)
            : player.hasEffect(ModMobEffects.FREE_PLAY);
    }
}
