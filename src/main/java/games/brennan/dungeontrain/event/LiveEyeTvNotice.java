package games.brennan.dungeontrain.event;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.Collection;
import java.util.Comparator;

/**
 * Tells a player why a Live Eye they picked up or bought just became a TV ({@link LiveHeadpieceLootGate}).
 * Nearly always they already have one, often forgotten in the Ender Chest, so the line says where it is.
 * The other reasons (cooldown, someone live, not allowed one) are hidden rules, so they share one line
 * that names none of them. Live Eyes that become TVs inside a container are never announced: the player
 * only ever sees the TV there.
 */
final class LiveEyeTvNotice {

    /** Where the player's own Live Eye is, in the order it is looked for. */
    enum Where {
        WORN("chat.dungeontrain.live.tv_worn"),
        INVENTORY("chat.dungeontrain.live.tv_inventory"),
        ENDER_CHEST("chat.dungeontrain.live.tv_ender_chest"),
        BACKPACK("chat.dungeontrain.live.tv_backpack"),
        /** They have none: the TV has another reason. */
        NOWHERE("chat.dungeontrain.live.tv_not_now");

        final String key;

        Where(String key) {
            this.key = key;
        }
    }

    private LiveEyeTvNotice() {}

    /** Where {@code player}'s Live Eye is now. One packed in a shulker box counts as where the box is. */
    static Where find(ServerPlayer player) {
        return where(
            LiveEyeHoldings.isRealEye(player.getItemBySlot(EquipmentSlot.HEAD)),
            LiveEyeHoldings.count(player.getInventory()),
            LiveEyeLootResolver.enderChestEyes(player),
            LiveEyeHoldings.count(LiveEyeLootResolver.backpack(player)));
    }

    /** Pure form for the tests. */
    static Where where(boolean worn, int inInventory, int inEnderChest, int inBackpack) {
        if (worn) return Where.WORN;
        if (inInventory > 0) return Where.INVENTORY;
        if (inEnderChest > 0) return Where.ENDER_CHEST;
        return inBackpack > 0 ? Where.BACKPACK : Where.NOWHERE;
    }

    /** One line for every Live Eye that became a TV in one pass; {@code swaps} is where the player's own was each time. */
    static void tell(ServerPlayer player, Collection<Where> swaps) {
        swaps.stream().min(Comparator.naturalOrder()).ifPresent(where ->
            player.sendSystemMessage(Component.translatable(where.key).withStyle(ChatFormatting.GRAY)));
    }
}
