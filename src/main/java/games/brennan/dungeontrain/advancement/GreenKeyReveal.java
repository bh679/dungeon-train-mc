package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import org.slf4j.Logger;

/**
 * Remembers a player's first green key ({@code dungeontrain:dungeon_trial_key}), so the Dungeon Chest shows its
 * green key spot only from then on ({@code block.dungeonchest.DungeonChestMenu}).
 *
 * <p>{@link #MARKER} is an advancement with no display, like {@link TotemReveal#MARKER}: no tile, toast or chat
 * line, and it counts towards nothing. Vanilla listens for the pickup and saves it; {@link AdvancementProfiles}
 * banks it into the cross-world profile, so it is never forgotten. NeoForge fires no earn event for a
 * display-less advancement, so it is banked from the progress event.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class GreenKeyReveal {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Earned by having a green key in the inventory. Never shown. */
    public static final ResourceLocation MARKER =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "reveal/green_key");

    private GreenKeyReveal() {}

    /** Has {@code player} ever had a green key? True when the marker is missing (a data pack removed it). */
    public static boolean hasFound(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        AdvancementHolder marker = server == null ? null : server.getAdvancements().get(MARKER);
        return marker == null || player.getAdvancements().getOrStartProgress(marker).isDone();
    }

    @SubscribeEvent
    public static void onProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (!MARKER.equals(event.getAdvancement().id())) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getAdvancementProgress().isDone() && AdvancementProfiles.record(player, event.getAdvancement())) {
            LOGGER.info("[DungeonTrain] First green key held by {}, Dungeon Chest green key spot shown",
                player.getName().getString());
        }
    }
}
