package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.player.LoadoutStore;
import games.brennan.dungeontrain.player.ProfileKey;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

/**
 * A dedicated server's next run: the first login after a restart that changed the difficulty.
 *
 * <p>On a dedicated server a difficulty change waits for the next restart
 * ({@link DifficultyChangeConfirmEvents#queueForRestart}), and the server keeps its world, so the
 * players' inventories come through the restart on them. Each difficulty keeps its own carried gear
 * ({@link DifficultyPartition}), the same as a singleplayer new run on another difficulty
 * ({@code KeepInventoryCarryEvents}): what the player carried is banked under the difficulty it was
 * carried on, and the new difficulty's banked loadout (or nothing) comes in.</p>
 *
 * <p>The profile the carried gear belongs to is stamped on the player at every login
 * ({@link ModDataAttachments#LOADOUT_PARTITION}). The first login after this shipped only stamps.
 * Integrated servers are left out: there a new run is a new world, carried by {@code KeepInventoryCarryEvents}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DifficultyRestartBankEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    private DifficultyRestartBankEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.getServer();
        if (server == null || !server.isDedicatedServer()) return;
        String current = ProfileKey.current(player);
        String carried = player.getData(ModDataAttachments.LOADOUT_PARTITION.get());
        if (shouldBank(ProfileKey.isolated(), carried, current)) {
            try {
                LoadoutStore.swap(player, carried, current);
                LOGGER.info("[DungeonTrain] {} logged in on {} carrying {}'s gear: banked it, loaded {}'s",
                    player.getName().getString(), current, carried, current);
                Component now = server.getWorldData().getDifficulty().getDisplayName();
                Component before = profileName(carried);
                player.sendSystemMessage(Component.translatable(
                    "chat.dungeontrain.difficulty_profile.restart_banked", now, before)
                    .withStyle(ChatFormatting.YELLOW));
            } catch (Exception e) {
                // Leave the stamp as it was so the next login tries again rather than losing track.
                LOGGER.warn("[DungeonTrain] restart bank {} → {} failed for {}",
                    carried, current, player.getName().getString(), e);
                return;
            }
        }
        player.setData(ModDataAttachments.LOADOUT_PARTITION.get(), current);
    }

    /** Is a carried loadout on another profile than the one this login is on? Pure, for tests. */
    static boolean shouldBank(boolean isolated, String carried, String current) {
        return isolated && carried != null && !carried.isEmpty() && !carried.equals(current);
    }

    /** A profile key's difficulty name when it is one, else the key itself (the test profile). */
    private static Component profileName(String key) {
        for (Difficulty difficulty : Difficulty.values()) {
            if (DifficultyPartition.keyFor(difficulty).equals(key)) {
                return difficulty.getDisplayName();
            }
        }
        return Component.literal(key);
    }
}
