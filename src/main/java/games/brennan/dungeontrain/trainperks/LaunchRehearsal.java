package games.brennan.dungeontrain.trainperks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.LiveAdvancementCopy;
import games.brennan.dungeontrain.narrative.PlayerPlayedMarker;
import games.brennan.dungeontrain.nap.NapSlot;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.player.EnderChestFile;
import games.brennan.dungeontrain.player.EnderChestOlderItems;
import games.brennan.dungeontrain.portal.tribute.TributeRoomStore;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * "Rehearse launch" on the perks test world button: makes the Test profile what a player has who has never
 * played with perks on. Everything perks keep is cleared and everything from before them is copied from live,
 * a waiting nap included. Live data is only ever read, and every write names the Test profile itself.
 *
 * <p>All of it happens as the new world loads, before a nap is looked for or a profile read, but for the two
 * things that need the player: their perks ({@link #onLogin}) and their Ender Chest ({@link LiveCopy#enderChest}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LaunchRehearsal {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Whose perks are still to be cleared as they join. Server thread. */
    private static UUID joining;
    /** Some live data could not be copied: {@link #joining} is told. */
    private static boolean incomplete;

    private LaunchRehearsal() {}

    /** A world has loaded. Does nothing unless it is a new test world made to rehearse. */
    public static void prepare(ServerLevel overworld) {
        joining = null;
        incomplete = false;
        Optional<UUID> asked = PendingLiveCopy.takeRehearsal();
        if (asked.isEmpty() || !PerksGate.isTestWorld()) return;
        UUID player = asked.get();
        joining = player;
        String difficulty = DifficultyPartition.keyFor(overworld.getServer().getWorldData().getDifficulty());
        List<String> failed = new ArrayList<>();
        run("advancements", failed, () -> {
            LiveAdvancementCopy.replaceTest(player);
            return true;
        });
        run("perk book", failed, () -> {
            PlayerPlayedMarker.clearPerkBookProgress(player, true);
            return true;
        });
        run("Dungeon Chest", failed, () -> DungeonChestStore.DEFAULT.clearTest(player, overworld.registryAccess()));
        run("older Ender Chest items", failed,
            () -> EnderChestOlderItems.forget(EnderChestStore.file(player), EnderChestFile.testSlot()));
        run("tribute room", failed, () -> TributeRoomStore.copyToTest(player, difficulty).join());
        run("Tribute Chest", failed, () -> TributeChestStore.DEFAULT.setItems(player, PerksGate.TEST_PROFILE,
            TributeChestStore.DEFAULT.items(player, difficulty)));
        run("nap", failed, () -> {
            boolean waiting = NapStore.local().copyToTest(player, NapSlot.key(false, difficulty)).isPresent();
            LOGGER.info("[DungeonTrain] Launch rehearsal: {}", waiting ? "a copy of the live nap will wake" : "no live nap");
            return true;
        });
        incomplete = !failed.isEmpty();
        LOGGER.info("[DungeonTrain] Launch rehearsal: Test reset and filled from live ({}){}", difficulty,
            failed.isEmpty() ? "" : "; failed: " + failed);
    }

    private interface Step {
        boolean run() throws IOException;
    }

    /** One step failing must not stop the rest, nor the world from opening. */
    private static void run(String what, List<String> failed, Step step) {
        try {
            if (step.run()) return;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Launch rehearsal: {} failed", what, e);
        }
        failed.add(what);
    }

    /** Before the perks load their save for {@code player}: forget the Test profile's. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.getUUID().equals(joining)) return;
        joining = null;
        if (!PerksGate.isTestWorld()) return;
        Perks.clearAll(player);
        if (incomplete) {
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.live_copy.incomplete").withStyle(ChatFormatting.RED));
        }
    }
}
