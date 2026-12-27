package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.editor.VaultRarity;
import games.brennan.dungeontrain.advancement.FirstEverAdvancements;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Feeds {@link WorldFirsts} from the server: which advancements can be a first, and which this player has. */
final class WorldFirstsBoards {

    private WorldFirstsBoards() {}

    /** The three boards cut to {@code limit} rows each; none until the relay's record book has been read. */
    static List<ArchiveState.Board> all(ServerPlayer player, int limit) {
        WorldFirstsPool.refresh();
        Optional<List<WorldFirsts.First>> firsts = WorldFirstsPool.firsts();
        MinecraftServer server = player.getServer();
        if (firsts.isEmpty() || server == null) return List.of();
        List<WorldFirsts.Adv> all = eligible(server);
        String viewer = WorldFirsts.normUuid(player.getUUID().toString());
        List<ArchiveState.Board> out = new ArrayList<>(3);
        out.add(WorldFirsts.players(all, firsts.get(), viewer, limit));
        out.add(WorldFirsts.advancements(all, firsts.get(), earned(player, server), viewer, limit));
        if (WorldFirstsPool.itemsRead()) {
            out.add(WorldFirsts.items(WorldFirstsPool.items(), findable(), WorldFirstsBoards::itemLabel, viewer, limit));
        }
        return List.copyOf(out);
    }

    /** The rare items this game has: the vault pools also name items only a companion mod adds. */
    private static List<String> findable() {
        return VaultRarity.rareItems().stream().filter(id -> {
            ResourceLocation key = ResourceLocation.tryParse(id);
            return key != null && BuiltInRegistries.ITEM.containsKey(key);
        }).toList();
    }

    /** One of the three boards in full, for the opened list. */
    static Optional<ArchiveState.Board> one(ServerPlayer player, String boardId) {
        return all(player, ArchiveState.MAX_WIRE_ROWS).stream().filter(b -> b.id().equals(boardId)).findFirst();
    }

    /**
     * The board about the one item a row of the items board names: its history, or every find of it
     * ({@code boardId} carries that row's name key). Empty for an item nobody has found. Shows what is
     * cached, and reads the relay again when that is due: {@code loaded} then runs off-thread, for the
     * caller to send the board once more.
     */
    static Optional<ArchiveState.Board> item(ServerPlayer player, String boardId, Runnable loaded) {
        String labelKey = WorldFirsts.itemKey(boardId);
        Optional<String> known = WorldFirstsPool.items().stream().map(WorldFirsts.ItemFirst::itemId)
            .filter(id -> itemLabel(id).equals(labelKey)).findFirst();
        if (known.isEmpty()) return Optional.empty();
        String itemId = known.get();
        String viewer = WorldFirsts.normUuid(player.getUUID().toString());
        if (WorldFirsts.isHistoryBoard(boardId)) {
            WorldFirstsPool.HISTORY.refresh(itemId, loaded);
            return Optional.of(WorldFirsts.itemHistory(boardId, labelKey, WorldFirstsPool.HISTORY.get(itemId), viewer,
                ArchiveState.MAX_WIRE_ROWS));
        }
        WorldFirstsPool.FINDS.refresh(itemId, loaded);
        return Optional.of(WorldFirsts.itemFinds(boardId, labelKey, WorldFirstsPool.FINDS.get(itemId), viewer,
            ArchiveState.MAX_WIRE_ROWS));
    }

    /** Every advancement that takes part in "first passenger ever" and has something to show. */
    static List<WorldFirsts.Adv> eligible(MinecraftServer server) {
        List<WorldFirsts.Adv> out = new ArrayList<>();
        for (AdvancementHolder holder : server.getAdvancements().getAllAdvancements()) {
            DisplayInfo display = holder.value().display().orElse(null);
            if (display == null || !FirstEverAdvancements.eligible(holder.id())) continue;
            out.add(new WorldFirsts.Adv(holder.id().toString(), titleKey(display.getTitle()), display.isHidden()));
        }
        return List.copyOf(out);
    }

    private static Set<String> earned(ServerPlayer player, MinecraftServer server) {
        Set<String> out = new HashSet<>();
        for (AdvancementHolder holder : server.getAdvancements().getAllAdvancements()) {
            if (!FirstEverAdvancements.eligible(holder.id())) continue;
            if (player.getAdvancements().getOrStartProgress(holder).isDone()) out.add(holder.id().toString());
        }
        return out;
    }

    /** The translation key of a translated title, so each reader sees it in their own language; else its text. */
    static String titleKey(Component title) {
        return title.getContents() instanceof TranslatableContents t ? t.getKey() : title.getString();
    }

    /** The item's name key, or the raw id of an item this server does not have. */
    static String itemLabel(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id == null ? itemId
            : BuiltInRegistries.ITEM.getOptional(id).map(Item::getDescriptionId).orElse(itemId);
    }
}
