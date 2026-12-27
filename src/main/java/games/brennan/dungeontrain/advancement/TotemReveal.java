package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.PlayerAdvancementsVisibilityInvoker;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Keeps the Dungeon Totem advancements out of sight until the player has had a Dungeon Totem in their
 * inventory ({@link AdvancementVisibilityRule.Mode#TOTEM}).
 *
 * <p>The first totem is remembered by {@link #MARKER}, an advancement with no display: it has no tile,
 * toast or chat line and counts towards nothing, and vanilla saves it and listens for the pickup. NeoForge
 * fires no earn event for a display-less advancement, so this banks it into the cross-world profile and
 * refreshes the tabs itself, from the progress event.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TotemReveal {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Earned by having any Dungeon Totem in the inventory. Never shown. */
    public static final ResourceLocation MARKER =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "reveal/dungeon_totem");

    private TotemReveal() {}

    /**
     * Has the player behind {@code isDone} had a Dungeon Totem? True when the marker is missing (a data
     * pack removed it), so a totem-gated advancement then shows with its parent rather than never.
     */
    public static boolean hasHeldTotem(Predicate<AdvancementNode> isDone) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        AdvancementNode marker = server == null ? null : server.getAdvancements().tree().get(MARKER);
        return marker == null || isDone.test(marker);
    }

    @SubscribeEvent
    public static void onProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (!MARKER.equals(event.getAdvancement().id())) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getAdvancementProgress().isDone() && AdvancementProfiles.record(player, event.getAdvancement())) {
            LOGGER.info("[DungeonTrain] First Dungeon Totem held by {}, totem advancements revealed",
                player.getName().getString());
        }
        refreshTabs(player);
    }

    /** Vanilla re-checks only the tab of the advancement that changed, and the marker is in none of them. */
    private static void refreshTabs(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        PlayerAdvancementsVisibilityInvoker advancements = (PlayerAdvancementsVisibilityInvoker) player.getAdvancements();
        for (AdvancementNode gated : gatedNodes(server.getAdvancements().tree())) {
            advancements.dungeontrain$markForVisibilityUpdate(gated.holder());
        }
    }

    /**
     * Login, after the cross-world replay: a player who made progress on a totem advancement before the
     * marker existed has held a totem, so the advancements they could already see stay in sight.
     */
    public static void backfill(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        AdvancementHolder marker = server.getAdvancements().get(MARKER);
        if (marker == null) return;
        PlayerAdvancements advancements = player.getAdvancements();
        if (advancements.getOrStartProgress(marker).isDone()) return;
        boolean touched = gatedNodes(server.getAdvancements().tree()).stream()
            .anyMatch(node -> hasProgressBelow(node, advancements));
        if (!touched) return;
        for (String criterion : marker.value().criteria().keySet()) advancements.award(marker, criterion);
    }

    private static boolean hasProgressBelow(AdvancementNode node, PlayerAdvancements advancements) {
        if (advancements.getOrStartProgress(node.holder()).hasProgress()) return true;
        for (AdvancementNode child : node.children()) {
            if (hasProgressBelow(child, advancements)) return true;
        }
        return false;
    }

    private static List<AdvancementNode> gatedNodes(AdvancementTree tree) {
        List<AdvancementNode> out = new ArrayList<>();
        for (String id : gatedIds(TabGateways.layout())) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            AdvancementNode node = rl == null ? null : tree.get(rl);
            if (node != null) out.add(node);
        }
        return out;
    }

    /** The advancements set to wait for the first totem. */
    static List<String> gatedIds(TabGateways.Layout layout) {
        return layout.visibility().entrySet().stream()
            .filter(e -> AdvancementVisibilityRule.Mode.parse(e.getValue()) == AdvancementVisibilityRule.Mode.TOTEM)
            .map(Map.Entry::getKey)
            .toList();
    }
}
