package games.brennan.dungeontrain.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.cheat.OffRecordWorld;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.net.OtherDifficultyChestHintPacket;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.player.ProfileKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Each difficulty keeps its own Dungeon Chest and Tribute Chest, so both look wiped after a switch. When one
 * opens, the client is told which other difficulties hold something in that same chest; it says so above the
 * window while the chest is empty ({@code client.OtherDifficultyChestHintClient}).
 *
 * <p>Never in Free Play or a world that plays apart ({@link OffRecordWorld}): their chests are not a
 * difficulty's. Only ever reads the chests; one that can't be read counts as holding nothing.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class OtherDifficultyChestHint {

    private static final Logger LOGGER = LogUtils.getLogger();

    private OtherDifficultyChestHint() {}

    @SubscribeEvent
    public static void onOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        AbstractContainerMenu menu = event.getContainer();
        // Exactly these: the stash screen after a death extends the Dungeon Chest's menu.
        boolean tribute = menu.getClass() == TributeChestMenu.class;
        if (!tribute && menu.getClass() != DungeonChestMenu.class) return;
        try {
            // With difficulties not kept apart they all share one Dungeon Chest; Tribute Chests never do.
            boolean apart = tribute || ProfileKey.isolated();
            if (!applies(RunIntegrity.isCheated(player), OffRecordWorld.isApart(), apart)) return;
            UUID uuid = player.getUUID();
            List<Difficulty> holding = others(player.level().getDifficulty(), key -> tribute
                ? holdsItems(TributeChestStore.DEFAULT.tryItems(uuid, key))
                : holdsAnything(DungeonChestStore.DEFAULT.tryTag(uuid, key)));
            if (holding.isEmpty()) return;
            PacketDistributor.sendToPlayer(player, new OtherDifficultyChestHintPacket(menu.containerId, holding));
        } catch (RuntimeException e) {
            // Only a hint: never let it get in the way of opening the chest.
            LOGGER.warn("[DungeonTrain] other-difficulty chest hint for {} skipped: {}",
                player.getGameProfile().getName(), e.toString());
        }
    }

    /** Whether the chest that opened is one difficulty's own. */
    static boolean applies(boolean freePlay, boolean offRecord, boolean difficultiesApart) {
        return !freePlay && !offRecord && difficultiesApart;
    }

    /** The difficulties besides {@code current} whose chest {@code holds} something, easiest first. */
    static List<Difficulty> others(Difficulty current, Predicate<String> holds) {
        return Arrays.stream(Difficulty.values())
            .filter(d -> d != current && holds.test(DifficultyPartition.keyFor(d)))
            .toList();
    }

    /** Whether a Tribute Chest's items hold any; null is one that can't be read. */
    static boolean holdsItems(@Nullable ListTag items) {
        return items != null && !items.isEmpty();
    }

    /** Whether a Dungeon Chest's tag holds an item or an emerald; null is one that can't be read. */
    static boolean holdsAnything(@Nullable CompoundTag chest) {
        return chest != null && (!chest.getList(DungeonChestStore.TAG_ITEMS, Tag.TAG_COMPOUND).isEmpty()
            || chest.getLong(DungeonChestStore.TAG_EMERALDS) > 0);
    }
}
