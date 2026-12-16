package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.market.MarketGive;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * In a world that never finished saving ({@link UncleanWorld}), lets a player's own Ender Chest take what
 * they were carrying and nothing else the world holds. What doesn't belong goes back to the player.
 *
 * <p>The list of what they carried is made once, from the saved files as the world is first reopened, and
 * kept with the world ({@link CarriedAllowance}). The chest is checked whenever a menu closes and right
 * before EnderChestPersistence writes it outside the world; the list is written only at that second
 * moment, so the two files on disk always describe the same chest.</p>
 *
 * <p>Idle while another cause of Free Play is on: the player then has the Free Play chest, which no
 * other kind of run can reach. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReopenedEnderChest {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** One player's chest as of the last check, what it may still take, and the slot it stands for. */
    private record State(List<ItemStack> chest, CarriedAllowance left, String slot) {}

    private static final Map<UUID, State> STATES = new HashMap<>();

    private ReopenedEnderChest() {}

    // ---- events ------------------------------------------------------------------------------------

    /** A check at HIGHEST, so EnderChestPersistence (NORMAL) only ever writes a chest that passed it. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) commit(player);
    }

    /** Logout writes the chest before the player is saved. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        commit(player);
        STATES.remove(player.getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) commit(player);
    }

    /** After EnderChestPersistence (LOW) swapped in the new game mode's chest. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onGameModeChanged(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && STATES.containsKey(player.getUUID())) {
            rebase(player, event.getNewGameMode());
        }
    }

    @SubscribeEvent
    public static void onMenuClosed(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player) check(player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STATES.clear();
    }

    // ---- what other code calls ---------------------------------------------------------------------

    /**
     * The player's chest was just loaded, swapped or restored by the mod itself: take it as it is now.
     * Called once EnderChestPersistence has put their chest in place.
     */
    public static void rebase(ServerPlayer player) {
        rebase(player, player.gameMode.getGameModeForPlayer());
    }

    private static void rebase(ServerPlayer player, GameType mode) {
        if (!UncleanWorld.isWorldFreePlay() || !EnderChestLockBridge.isActive()) return;
        if (EnderChestLockBridge.usesFreePlayChest(player)) {
            STATES.remove(player.getUUID());
            return;
        }
        State had = STATES.get(player.getUUID());
        CarriedAllowance left = had != null ? had.left
            : UncleanWorld.allowance(UncleanWorld.listOf(player), player.registryAccess());
        STATES.put(player.getUUID(), new State(stacks(player), left, EnderChestLockBridge.slotKey(player, mode)));
    }

    /** The chest may be about to change slots, which writes it: {@link #commit} it first if it will. */
    public static void beforeSwap(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s != null && !s.slot.equals(EnderChestLockBridge.effectiveSlotKey(player))) commit(player);
    }

    /** {@code stacks} were the player's own before the world was reopened and have just come back. */
    public static void allow(ServerPlayer player, List<ItemStack> stacks) {
        if (!UncleanWorld.isWorldFreePlay()) return;
        CarriedAllowance back = CarriedAllowance.of(stacks);
        State s = STATES.get(player.getUUID());
        if (s != null) {
            STATES.put(player.getUUID(), new State(s.chest, s.left.plus(back), s.slot));
            return;
        }
        HolderLookup.Provider registries = player.registryAccess();
        String list = UncleanWorld.listOf(player);
        UncleanWorld.setAllowance(list, UncleanWorld.allowance(list, registries).plus(back), registries);
    }

    // ---- the check ---------------------------------------------------------------------------------

    /** {@link #check}, then put what is left to spend on disk: the chest is about to be written too. */
    private static void commit(ServerPlayer player) {
        check(player);
        State s = STATES.get(player.getUUID());
        if (s == null) return;
        HolderLookup.Provider registries = player.registryAccess();
        String list = UncleanWorld.listOf(player);
        if (!UncleanWorld.allowance(list, registries).equals(s.left)) UncleanWorld.setAllowance(list, s.left, registries);
    }

    private static void check(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null) return;
        List<ItemStack> now = stacks(player);
        if (ItemStack.listMatches(s.chest, now)) return;
        CarriedAllowance.Verdict v = s.left.judge(s.chest, now);
        STATES.put(player.getUUID(), new State(v.kept(), v.left(), s.slot));
        if (v.returned().isEmpty()) return;
        PlayerEnderChestContainer chest = player.getEnderChestInventory();
        for (int i = 0; i < v.kept().size(); i++) {
            if (!ItemStack.matches(chest.getItem(i), v.kept().get(i))) chest.setItem(i, v.kept().get(i).copy());
        }
        v.returned().forEach(stack -> MarketGive.give(player, stack));
        LOGGER.info("[DungeonTrain] Ender Chest: handed {} stack(s) back to {}", v.returned().size(),
            player.getGameProfile().getName());
        player.sendSystemMessage(Component.translatable("chat.dungeontrain.unfinished_save.ender_chest_refused")
            .withStyle(ChatFormatting.YELLOW));
    }

    private static List<ItemStack> stacks(ServerPlayer player) {
        return player.getEnderChestInventory().getItems().stream().map(ItemStack::copy).toList();
    }

    // ---- what they were carrying -------------------------------------------------------------------

    /**
     * Write down what every player saved in this world was carrying, from its files, before anyone can
     * join. Once per world: anyone who turns up later brought nothing with them.
     */
    static void listCarried(MinecraftServer server) {
        HolderLookup.Provider registries = server.registryAccess();
        Path players = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        CompoundTag host = server.getWorldData().getLoadedPlayerTag();
        String hostFile = host != null && host.hasUUID("UUID") ? host.getUUID("UUID") + ".dat" : "";
        if (host != null) {
            // The host is loaded from level.dat, the last file a save writes. Their own player file can be
            // newer, and something that had already left their hands by then isn't carried any more.
            CarriedAllowance carried = carried(host, registries);
            CompoundTag newer = UncleanWorld.read(players.resolve(hostFile.isEmpty() ? "none" : hostFile));
            UncleanWorld.setAllowance(UncleanWorld.HOST,
                newer == null ? carried : carried.common(carried(newer, registries)), registries);
        }
        if (!Files.isDirectory(players)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(players, "*.dat")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                // The host's own file is the same belongings again.
                if (name.equals(hostFile)) continue;
                CompoundTag tag = UncleanWorld.read(file);
                if (tag != null) {
                    UncleanWorld.setAllowance(name.substring(0, name.length() - ".dat".length()),
                        carried(tag, registries), registries);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't list {}: {}", players, e.toString());
        }
    }

    /** Inventory, armour, offhand and backpack of a saved player. */
    static CarriedAllowance carried(CompoundTag playerTag, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>(BackpackContents.savedStacks(playerTag, registries));
        for (Tag t : playerTag.getList("Inventory", Tag.TAG_COMPOUND)) {
            out.add(ItemStack.parseOptional(registries, (CompoundTag) t));
        }
        return CarriedAllowance.of(out);
    }
}
