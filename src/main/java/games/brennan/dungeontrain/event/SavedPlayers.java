package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.SaveBeforeUpload.FileState;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.world.LevelDataWriter;
import games.brennan.dungeontrain.world.OwnerSave;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What each player's last save put on disk, to tell who has to be saved again before an upload.
 *
 * <p>Asked of the player, not of the build: an item in a build may have come from somebody who never touched
 * it (thrown to a friend who put it in), and it is still in that player's file until they are saved.</p>
 *
 * <p>Only a player known to be on disk as they are now counts as saved; anything unknown means a save. That
 * takes in the chests kept outside the world: they are written with the player, so a chest screen used since
 * means a save too. Server thread only.</p>
 */
final class SavedPlayers {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String ATTACHMENTS = "neoforge:attachments";

    /**
     * What changes by itself and holds no item. Everything not named here counts, other mods' data included:
     * a field missing from this list costs a save, one wrongly on it could copy an item.
     */
    private static final Set<String> NO_ITEMS = Set.of(
        "Pos", "Motion", "Rotation", "FallDistance", "Fire", "Air", "OnGround", "PortalCooldown", "TicksFrozen",
        "Health", "HurtTime", "HurtByTimestamp", "DeathTime", "AbsorptionAmount", "FallFlying", "SleepTimer",
        "attributes", "active_effects", "Brain", "SelectedItemSlot", "warden_spawn_tracker",
        "foodLevel", "foodTickTimer", "foodSaturationLevel", "foodExhaustionLevel",
        "current_explosion_impact_pos", "ignore_fall_damage_from_current_explosion",
        "current_impulse_context_reset_grace_time", "spawn_extra_particles_on_fall");

    /** The same, among the attachments: counters of the run. */
    private static final Set<String> NO_ITEMS_ATTACHED = Set.of(
        "dungeontrain:player_run_state", "dungeontrain:player_biome_progress", "dungeontrain:afk_life_stats",
        "dungeontrain:livestream_ticks");

    /**
     * Weak keys: who leaves drops out, also when nobody said so. That takes a {@link Saved} that holds nothing
     * leading back to the player. Keys compare by entity id, which a respawned player shares with their old body.
     */
    private final Map<ServerPlayer, Saved> saved = new WeakHashMap<>();

    /**
     * @param data   what was written that can hold an item
     * @param screen the screen open at the time
     * @param level  {@code level.dat} before this save reached it, for its owner; null when that is not known
     */
    record Saved(CompoundTag data, Screen screen, FileState level) {
        static Saved of(CompoundTag player, Screen screen, FileState level) {
            return new Saved(itemData(player).copy(), screen.copy(), level);
        }
    }

    /** {@code player}'s file was just written. */
    void saved(ServerPlayer player) {
        saved.remove(player);
        try {
            FileState level = OwnerSave.isOwner(player) && !LevelDataWriter.shared().isBusy()
                ? FileState.of(levelFile(player)) : null;
            remember(player, Saved.of(write(player), Screen.of(player.containerMenu), level));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} will be saved again before the next drifting upload: {}",
                player.getGameProfile().getName(), e.toString());
        }
    }

    void remember(ServerPlayer player, Saved last) {
        saved.put(player, last);
    }

    /** Whatever was last saved of {@code player} no longer counts. */
    void forget(ServerPlayer player) {
        saved.remove(player);
    }

    /** Whether a save of {@code player} went through since they were last forgotten. */
    boolean isKnown(ServerPlayer player) {
        return saved.containsKey(player);
    }

    /** Whether saving {@code player} now would put no other items on disk than are there. */
    boolean isCurrent(ServerPlayer player) {
        Saved last = saved.get(player);
        if (last == null) return false;
        try {
            return holds(last, DungeonChestStore.DEFAULT.hasStaged(player.getUUID()),
                Screen.of(player.containerMenu), () -> write(player),
                before -> !OwnerSave.isOwner(player) || reachedLevel(before, player));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} could not be compared with their save: {}",
                player.getGameProfile().getName(), e.toString());
            return false;
        }
    }

    /** Whether {@code last} is all of the player as they are now. {@code reached}: is it where they are read back from. */
    static boolean holds(Saved last, boolean chestWaiting, Screen screen, Supplier<CompoundTag> player,
                         Predicate<FileState> reached) {
        return last != null && !chestWaiting && last.screen().matches(screen)
            && last.data().equals(itemData(player.get())) && reached.test(last.level());
    }

    private static CompoundTag write(ServerPlayer player) {
        return player.saveWithoutId(new CompoundTag());
    }

    private static Path levelFile(ServerPlayer player) {
        return player.server.getWorldPath(LevelResource.LEVEL_DATA_FILE);
    }

    /** The owner is read back from {@code level.dat}, which the autosave writes on another thread. */
    private static boolean reachedLevel(FileState before, ServerPlayer owner) {
        return before != null && LevelDataWriter.shared().drain()
            && SaveBeforeUpload.written(before, FileState.of(levelFile(owner)));
    }

    /** {@code player} without what holds no item. A new tag, sharing its values with the old. */
    static CompoundTag itemData(CompoundTag player) {
        CompoundTag out = without(player, NO_ITEMS);
        if (out.contains(ATTACHMENTS, Tag.TAG_COMPOUND)) {
            CompoundTag attached = without(out.getCompound(ATTACHMENTS), NO_ITEMS_ATTACHED);
            if (attached.isEmpty()) out.remove(ATTACHMENTS);
            else out.put(ATTACHMENTS, attached);
        }
        return out;
    }

    private static CompoundTag without(CompoundTag tag, Set<String> names) {
        CompoundTag out = new CompoundTag();
        for (String key : tag.getAllKeys()) {
            if (!names.contains(key)) out.put(key, tag.get(key));
        }
        return out;
    }

    /**
     * An open screen: what was moved on it may have left a chest that is only written with the player.
     *
     * @param menu weak, as a menu leads back to its player. One that is gone matches nothing.
     */
    record Screen(WeakReference<AbstractContainerMenu> menu, List<ItemStack> slots, ItemStack carried) {

        Screen(AbstractContainerMenu menu, List<ItemStack> slots, ItemStack carried) {
            this(new WeakReference<>(menu), slots, carried);
        }

        static Screen of(AbstractContainerMenu menu) {
            return new Screen(menu, menu.slots.stream().map(Slot::getItem).toList(), menu.getCarried());
        }

        Screen copy() {
            return new Screen(menu, slots.stream().map(ItemStack::copy).toList(), carried.copy());
        }

        boolean matches(Screen now) {
            AbstractContainerMenu open = now.menu.get();
            return open != null && menu.refersTo(open) && ItemStack.matches(carried, now.carried) && ItemStack.listMatches(slots, now.slots);
        }
    }
}
