package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.PlayerAdvancementsVisibilityInvoker;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Keeps a photo advancement on the screen while its player has photos of it from before an advancement reset,
 * so those photos can still be opened from its own tile. Without this the tile is gone until it is earned again.
 *
 * <p>The client says which those are ({@code EarlierPhotosPacket}). It only ever shows a tile: nothing is earned
 * or credited by it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EarlierPhotoTiles {

    private static final ResourceLocation TAB =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, EnchiridionAdvancements.DARKROOM_ROOT);

    /** Each online player's photo advancements with photos from before a reset, with the tab they are on. */
    private static final Map<UUID, Set<ResourceLocation>> SHOWN = new ConcurrentHashMap<>();

    /** Whose tabs are being worked out: the visibility rule is only given an "is it earned" test. */
    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private EarlierPhotoTiles() {}

    /** The client's report. Replaces the last one, and has the tab worked out again if it changed. */
    public static void onReport(ServerPlayer player, Collection<ResourceLocation> reported) {
        var advancements = player.server.getAdvancements();
        Set<ResourceLocation> shown = toShow(reported, id -> advancements.get(id) != null);
        Set<ResourceLocation> before = shown.isEmpty()
            ? SHOWN.remove(player.getUUID()) : SHOWN.put(player.getUUID(), shown);
        if (shown.equals(before == null ? Set.of() : before)) return;
        AdvancementHolder tab = advancements.get(TAB);
        if (tab != null) {
            ((PlayerAdvancementsVisibilityInvoker) player.getAdvancements()).dungeontrain$markForVisibilityUpdate(tab);
        }
    }

    /** The reported ids that are photo advancements, and their tab when there are any. */
    static Set<ResourceLocation> toShow(Collection<ResourceLocation> reported, Predicate<ResourceLocation> exists) {
        Set<ResourceLocation> out = new HashSet<>();
        for (ResourceLocation id : reported) {
            if (DungeonTrain.MOD_ID.equals(id.getNamespace())
                    && id.getPath().startsWith(EnchiridionAdvancements.PATH_PREFIX) && exists.test(id)) {
                out.add(id);
            }
        }
        if (!out.isEmpty()) out.add(TAB);
        return Set.copyOf(out);
    }

    /** Run {@code work} with {@link #isShown} answering for {@code player}. */
    public static void during(ServerPlayer player, Runnable work) {
        UUID previous = CURRENT.get();
        CURRENT.set(player == null ? null : player.getUUID());
        try {
            work.run();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** Whether the player whose tabs are being worked out keeps old photos of {@code id}. */
    public static boolean isShown(ResourceLocation id) {
        UUID player = CURRENT.get();
        return player != null && SHOWN.getOrDefault(player, Set.of()).contains(id);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SHOWN.remove(event.getEntity().getUUID());
    }
}
