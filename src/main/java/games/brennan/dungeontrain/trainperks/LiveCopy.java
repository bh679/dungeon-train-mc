package games.brennan.dungeontrain.trainperks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.advancement.LiveAdvancementCopy;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.player.EnderChestFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Puts a player's live progress into the Test profile as they first join a new perks test world, when they
 * asked for it ({@link PendingLiveCopy}). Live progress is only ever read. Server thread only.
 */
public final class LiveCopy {

    private static final Logger LOGGER = LogUtils.getLogger();

    private LiveCopy() {}

    /** Login, before the Test profile is replayed onto the world: add every difficulty's advancements to it. */
    public static void advancements(ServerPlayer player) {
        UUID uuid = player.getUUID();
        if (!PendingLiveCopy.takeAdvancements(uuid) || !PerksGate.isTestWorld()) return;
        int added = LiveAdvancementCopy.intoTest(uuid);
        LOGGER.info("[DungeonTrain] Perks test world: copied {} live advancement(s) into Test for {}",
            added, player.getGameProfile().getName());
    }

    /** Login, once {@code player}'s Test Ender Chest is in place: replace its contents with the live one's. */
    public static void enderChest(ServerPlayer player) {
        Optional<String> slot = PendingLiveCopy.takeChest(player.getUUID());
        if (slot.isEmpty() || !PerksGate.isTestWorld()) return;
        if (EnderChestLockBridge.usesFreePlayChest(player)) {
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.live_copy.free_play"));
            return;
        }
        CompoundTag root = EnderChestFile.read(player.getUUID());
        if (root == null) {
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.live_copy.unreadable"));
            return;
        }
        Container chest = player.getEnderChestInventory();
        List<ItemStack> live = EnderChestFile.stacks(EnderChestFile.copyOf(root, slot.get()),
            chest.getContainerSize(), player.registryAccess());
        ChestWrites.write(player, "live copy", () -> {
            for (int i = 0; i < live.size(); i++) chest.setItem(i, live.get(i));
        });
        ChestWrites.checkpoint(player);
        LOGGER.info("[DungeonTrain] Perks test world: copied {}'s live Ender Chest '{}' into Test ({} stack(s))",
            player.getGameProfile().getName(), slot.get(), live.stream().filter(s -> !s.isEmpty()).count());
    }
}
