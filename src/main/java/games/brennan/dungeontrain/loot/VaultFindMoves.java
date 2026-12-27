package games.brennan.dungeontrain.loot;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.echo.EchoSummaryReader;
import games.brennan.dungeontrain.event.DriftingStorage;
import games.brennan.dungeontrain.loot.VaultFindTag.Find;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Notices a number 1 vault find changing hands, and how: thrown to someone, taken off a kill, left in and
 * taken from a drifting build, sold, carried into death by a player whose echo now has it, or put in a
 * tribute room. It only watches; nothing here moves an item. What it sees goes to {@link VaultFindReports}.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VaultFindMoves {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** An item thrown by one player and picked up by another within this long was handed over. */
    static final long GIFT_MS = 30_000L;

    /** On a dropped item: who let go of it, and when when they threw it. */
    static final String NBT_WHO = "dt_find_dropped_by";
    static final String NBT_NAME = "dt_find_dropped_by_name";
    private static final String NBT_THROWN_AT = "dt_find_thrown_at";
    /** Who killed the player or echo that dropped it. */
    private static final String NBT_KILLER = "dt_find_killer";
    private static final String NBT_ECHO_GIFT = "dt_find_echo_gift";
    /** On an item whose end must not count: an echo's copy, one whose player's echo has it, or dropped off record. */
    static final String NBT_IGNORE = "dt_find_ignore";

    private record Click(BlockPos pos, long tick) {}

    /** A container a player has open: what they had on them then, and what a drifting one held. */
    private record Open(AbstractContainerMenu menu, Set<Find> carried, @Nullable BlockPos drifting, Set<Find> stored) {}

    private static final Map<UUID, Click> CLICKED = new HashMap<>();
    private static final Map<UUID, Open> OPENED = new HashMap<>();
    /** The finds a dying player's echo just took over, until their drops are out. */
    private static final Map<UUID, Set<Find>> WITH_ECHO = new HashMap<>();

    private VaultFindMoves() {}

    /** How {@code picker} came by an item from the ground. Pure. */
    static VaultFindEvent pickedUp(UUID picker, @Nullable UUID who, @Nullable UUID killer, boolean echoGift,
                                   long thrownAt, long now) {
        if (picker.equals(killer)) return VaultFindEvent.KILLED;
        if (echoGift) return VaultFindEvent.GIFT;
        boolean handedOver = who != null && !picker.equals(who) && thrownAt > 0 && now - thrownAt <= GIFT_MS;
        return handedOver ? VaultFindEvent.GIFT : VaultFindEvent.PICKED;
    }

    // ---------------- let go of ----------------

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (mark(event.getEntity(), player)) {
            event.getEntity().getPersistentData().putLong(NBT_THROWN_AT, System.currentTimeMillis());
        }
    }

    /** LOWEST, so drops other handlers add are already in the list. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Set<Find> echoed = WITH_ECHO.remove(player.getUUID());
        for (ItemEntity drop : event.getDrops()) {
            if (!mark(drop, player)) continue;
            markKiller(drop, player);
            boolean hasEcho = echoed != null && VaultFindTag.of(drop.getItem()).filter(echoed::contains).isPresent();
            if (hasEcho) drop.getPersistentData().putBoolean(NBT_IGNORE, true);
        }
    }

    private static boolean mark(ItemEntity item, ServerPlayer player) {
        if (VaultFindTag.of(item.getItem()).isEmpty()) return false;
        CompoundTag data = item.getPersistentData();
        data.putUUID(NBT_WHO, player.getUUID());
        data.putString(NBT_NAME, player.getGameProfile().getName());
        if (!VaultFindReports.allowed(player)) data.putBoolean(NBT_IGNORE, true);
        return true;
    }

    private static void markKiller(ItemEntity item, LivingEntity dead) {
        if (dead.getKillCredit() instanceof ServerPlayer killer && killer != dead) {
            item.getPersistentData().putUUID(NBT_KILLER, killer.getUUID());
        }
    }

    /** From {@code EchoDropCreditMixin}: {@code echo} dropped {@code item}, a copy that is not the find itself until someone takes it. */
    public static void onEchoDrop(LivingEntity echo, @Nullable ItemEntity item) {
        if (item == null || VaultFindTag.of(item.getItem()).isEmpty()) return;
        item.getPersistentData().putBoolean(NBT_IGNORE, true);
        if (echo.isDeadOrDying()) markKiller(item, echo);
    }

    /** From {@code EchoGiftCreditEvents}: an echo tossed {@code item} to someone. */
    public static void onEchoGift(ItemEntity item) {
        if (VaultFindTag.of(item.getItem()).isEmpty()) return;
        item.getPersistentData().putBoolean(NBT_IGNORE, true);
        item.getPersistentData().putBoolean(NBT_ECHO_GIFT, true);
    }

    // ---------------- picked up ----------------

    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        ItemStack taken = event.getOriginalStack();
        if (event.getCurrentStack().getCount() >= taken.getCount()) return;
        CompoundTag data = event.getItemEntity().getPersistentData();
        got(player, taken, pickedUp(player.getUUID(), uuid(data, NBT_WHO), uuid(data, NBT_KILLER),
            data.getBoolean(NBT_ECHO_GIFT), data.getLong(NBT_THROWN_AT), System.currentTimeMillis()));
    }

    @Nullable
    static UUID uuid(CompoundTag data, String key) {
        return data.hasUUID(key) ? data.getUUID(key) : null;
    }

    /** {@code player} now has {@code stack}; nothing new when they were the last one seen with it. */
    private static void got(ServerPlayer player, ItemStack stack, VaultFindEvent kind) {
        VaultFindTag.of(stack).ifPresent(find -> got(player, find, kind));
    }

    private static void got(ServerPlayer player, Find find, VaultFindEvent kind) {
        if (!VaultFindReports.allowed(player) || !VaultFindHolders.isNews(find.itemId(), player.getUUID())) return;
        VaultFindReports.add(player.getServer(), find, kind, player.getUUID(), player.getGameProfile().getName());
    }

    // ---------------- chests, and what drifts ----------------

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CLICKED.put(player.getUUID(), new Click(event.getPos().immutable(), player.serverLevel().getGameTime()));
        }
    }

    @SubscribeEvent
    public static void onOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        try {
            Click click = CLICKED.remove(player.getUUID());
            ServerLevel level = player.serverLevel();
            BlockPos at = click != null && click.tick() == level.getGameTime() ? click.pos() : null;
            // Only a drifting build's storage is read: reading any other could roll its loot early.
            boolean drifts = at != null && DriftingStorage.isDrifting(level, at);
            OPENED.put(player.getUUID(), new Open(event.getContainer(), VaultFindHolders.carried(player),
                drifts ? at : null, drifts ? stored(level, at) : Set.of()));
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find container open failed: {}", t.toString());
        }
    }

    @SubscribeEvent
    public static void onClose(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Open open = OPENED.remove(player.getUUID());
        if (open == null || open.menu() != event.getContainer() || !VaultFindReports.allowed(player)) return;
        try {
            for (Find find : VaultFindHolders.carried(player)) {
                if (open.carried().contains(find)) continue;
                got(player, find, open.stored().contains(find) ? VaultFindEvent.DRIFT_GIFT : VaultFindEvent.PICKED);
            }
            if (open.drifting() == null || !DriftingStorage.travelsOn(player, player.serverLevel(), open.drifting())) return;
            for (Find find : stored(player.serverLevel(), open.drifting())) {
                if (open.stored().contains(find)) continue;
                VaultFindReports.add(player.getServer(), find, VaultFindEvent.DRIFT, player.getUUID(), player.getGameProfile().getName());
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find container close failed: {}", t.toString());
        }
    }

    private static Set<Find> stored(ServerLevel level, BlockPos pos) {
        return finds(games.brennan.dungeontrain.train.StorageContents.stacks(level, pos));
    }

    private static Set<Find> finds(List<ItemStack> stacks) {
        Set<Find> out = new java.util.LinkedHashSet<>();
        for (ItemStack stack : stacks) VaultFindTag.of(stack).ifPresent(out::add);
        return out;
    }

    // ---------------- the Riding Trader ----------------

    /** The market confirmed {@code player}'s listing of {@code items}. */
    public static void onListed(ServerPlayer player, List<ItemStack> items) {
        for (ItemStack stack : items) VaultFindReports.add(player, stack, VaultFindEvent.SALE);
    }

    /** The market is handing {@code stack} to {@code player}: bought, or their own back, which the relay tells apart. */
    public static void onDelivered(ServerPlayer player, ItemStack stack) {
        VaultFindReports.add(player, stack, VaultFindEvent.BOUGHT);
    }

    // ---------------- death and the tribute room ----------------

    /** LOWEST: a handler that saves the player has cancelled the death by then. Their echo is already recorded. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        WITH_ECHO.remove(player.getUUID());
        if (!VaultFindReports.allowed(player)) return;
        try {
            Set<Find> echoed = EchoSummaryReader.latestSnapshot(player).map(VaultFindTag::in).orElse(Set.of());
            if (echoed.isEmpty()) return;
            WITH_ECHO.put(player.getUUID(), echoed);
            for (Find find : echoed) {
                VaultFindReports.add(player.getServer(), find, VaultFindEvent.ECHO, player.getUUID(), player.getGameProfile().getName());
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find death failed: {}", t.toString());
        }
    }

    /** Whether {@code stack} went to {@code player}'s echo in the death being handled now. */
    static boolean isWithEcho(ServerPlayer player, ItemStack stack) {
        Set<Find> echoed = WITH_ECHO.get(player.getUUID());
        return echoed != null && player.isDeadOrDying() && VaultFindTag.of(stack).filter(echoed::contains).isPresent();
    }

    /** {@code player}'s visit to their own tribute room is being saved: {@code before} as it was stood, {@code after} as they left it. */
    public static void onRoomSaved(ServerPlayer player, CompoundTag before, CompoundTag after) {
        try {
            if (!VaultFindReports.allowedInRoom(player)) return;
            Set<Find> now = VaultFindTag.in(after);
            if (now.isEmpty()) return;
            now.removeAll(VaultFindTag.in(before));
            for (Find find : now) {
                VaultFindReports.add(player.getServer(), find, VaultFindEvent.ROOM, player.getUUID(), player.getGameProfile().getName());
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find room save failed: {}", t.toString());
        }
    }

    /** {@code player} put {@code stack} on a pedestal in their own room on the train. */
    public static void onRoomPedestal(ServerPlayer player, ItemStack stack) {
        VaultFindReports.add(player, stack, VaultFindEvent.ROOM);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        CLICKED.remove(id);
        OPENED.remove(id);
        WITH_ECHO.remove(id);
    }
}
