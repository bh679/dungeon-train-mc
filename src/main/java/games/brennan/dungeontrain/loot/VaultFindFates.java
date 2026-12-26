package games.brennan.dungeontrain.loot;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.loot.VaultFindFateQueue.Loss;
import games.brennan.dungeontrain.net.relay.WorldFirstsClient;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Notices a number 1 vault find being destroyed and tells the relay how, and by whom, so the Archive
 * Bot's items board can say "Burned by Ada" where it named the holder.
 *
 * <p>A player's own doing (an egg used, a mace worn out) names them. An item on the ground names who
 * threw it, or who died and dropped it, written onto the entity so it outlives a reload; the relay puts
 * one with no known player down to the last holder. Echoes carry copies of a player's gear, so what an
 * echo drops or throws never counts. Free Play and Test mode never report.</p>
 *
 * <p>Cosmetic and no-throw: a failure leaves the board on the holder it had, and an item seen carried
 * again takes its fate off the board.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VaultFindFates {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SEND_INTERVAL_TICKS = 20;
    /** Wait before a report the relay did not take is sent again. */
    static final long RETRY_MS = 60_000L;

    static final String NBT_WHO = "dt_find_dropped_by";
    static final String NBT_NAME = "dt_find_dropped_by_name";
    /** On an item whose end must not count: an echo's copy, or dropped in Free Play. */
    static final String NBT_IGNORE = "dt_find_ignore";

    /** Reports being sent, and when each one waiting was last tried. */
    private static final Set<UUID> IN_FLIGHT = new HashSet<>();
    private static final Map<UUID, Long> TRIED = new HashMap<>();

    private VaultFindFates() {}

    // ---------------- the rules (pure) ----------------

    /** What an item entity that has just left the world for good came to; null when it was not lost. */
    @Nullable
    static VaultFindFate onGone(boolean belowWorld, boolean expired) {
        return belowWorld || expired ? VaultFindFate.LOST : null;
    }

    static VaultFindFate onDamage(boolean fire) {
        return fire ? VaultFindFate.BURNED : VaultFindFate.DESTROYED;
    }

    /** Whether an HTTP answer settles a report. An older relay's 404 does not: it may be updated yet. */
    static boolean settles(int status) {
        if (status / 100 == 2) return true;
        return status / 100 == 4 && status != 404 && status != 408 && status != 429;
    }

    static boolean due(long now, @Nullable Long triedAt) {
        return triedAt == null || now - triedAt >= RETRY_MS;
    }

    // ---------------- who let go of it ----------------

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player) mark(event.getEntity(), player);
    }

    /** LOWEST, so drops other handlers add are already in the list. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        for (ItemEntity drop : event.getDrops()) mark(drop, player);
    }

    private static void mark(ItemEntity item, ServerPlayer player) {
        try {
            if (!VaultFindHolders.isNumberOne(item.getItem())) return;
            CompoundTag data = item.getPersistentData();
            data.putUUID(NBT_WHO, player.getUUID());
            data.putString(NBT_NAME, player.getGameProfile().getName());
            if (RunIntegrity.isOffRecord(player)) data.putBoolean(NBT_IGNORE, true);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find drop mark failed: {}", t.toString());
        }
    }

    /** From {@code EchoDropCreditMixin}: an echo dropped {@code item}, a copy that is not the find itself. */
    public static void onEchoDrop(@Nullable ItemEntity item) {
        if (item != null && VaultFindHolders.isNumberOne(item.getItem())) item.getPersistentData().putBoolean(NBT_IGNORE, true);
    }

    // ---------------- how it went ----------------

    /** From {@code VaultFindItemEntityMixin}: damage has just finished {@code item} off. */
    public static void onItemDestroyed(ItemEntity item, DamageSource source) {
        if (item.level() instanceof ServerLevel level) {
            dropped(level, item, onDamage(source.is(DamageTypeTags.IS_FIRE)));
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof ItemEntity) && !(entity instanceof ThrownTrident)) return;
        Entity.RemovalReason reason = entity.getRemovalReason();
        if (reason == null || !reason.shouldDestroy()) return;   // chunk unload, dimension change: not gone
        boolean belowWorld = entity.getY() < level.getMinBuildHeight();
        if (entity instanceof ItemEntity item) {
            // Picked up or merged leaves an empty stack behind, which is no number 1.
            VaultFindFate fate = onGone(belowWorld, item.getAge() >= item.lifespan);
            if (fate != null) dropped(level, item, fate);
        } else if (entity instanceof ThrownTrident trident && belowWorld) {
            thrown(level, trident);
        }
    }

    private static void dropped(ServerLevel level, ItemEntity item, VaultFindFate fate) {
        CompoundTag data = item.getPersistentData();
        if (data.getBoolean(NBT_IGNORE)) return;
        report(level.getServer(), item.getItem(), fate, data.hasUUID(NBT_WHO) ? data.getUUID(NBT_WHO) : null,
            data.getString(NBT_NAME));
    }

    private static void thrown(ServerLevel level, ThrownTrident trident) {
        if (trident.pickup != AbstractArrow.Pickup.ALLOWED) return;   // back with its owner, or never a real one
        Entity owner = trident.getOwner();
        ItemStack stack = trident.getPickupItemStackOrigin();
        if (owner instanceof ServerPlayer player) byPlayer(player, stack, VaultFindFate.LOST);
        else if (!(owner instanceof LivingEntity)) report(level.getServer(), stack, VaultFindFate.LOST, null, "");
    }

    /** {@code entity} is using up {@code stack}, which is still whole: an egg, a placed block. */
    public static void onUsed(@Nullable Entity entity, ItemStack stack) {
        if (entity instanceof ServerPlayer player) byPlayer(player, stack, VaultFindFate.USED);
    }

    /** {@code stack} in {@code entity}'s hands wore out, or vanished with its curse at their death. */
    public static void onBroken(@Nullable Entity entity, ItemStack stack) {
        if (entity instanceof ServerPlayer player) byPlayer(player, stack, VaultFindFate.DESTROYED);
    }

    /** A dispenser at work: {@code before} is what it took, {@code after} what it has left of it. */
    public static void onDispensed(ServerLevel level, ItemStack before, ItemStack after) {
        if (before.getItem() instanceof SpawnEggItem && after.isEmpty()) report(level.getServer(), before, VaultFindFate.USED, null, "");
    }

    @SubscribeEvent
    public static void onCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || VaultFindHolders.isNumberOne(event.getCrafting())) return;
        for (int i = 0; i < event.getInventory().getContainerSize(); i++) {
            byPlayer(player, event.getInventory().getItem(i), VaultFindFate.USED);
        }
    }

    private static void byPlayer(ServerPlayer player, ItemStack stack, VaultFindFate fate) {
        // Creative keeps the item; a machine's fake player is nobody.
        if (!VaultFindHolders.isNumberOne(stack) || player.hasInfiniteMaterials()) return;
        if (player instanceof FakePlayer) {
            report(player.getServer(), stack, fate, null, "");
        } else if (!RunIntegrity.isOffRecord(player)) {
            report(player.getServer(), stack, fate, player.getUUID(), player.getGameProfile().getName());
        }
    }

    private static void report(@Nullable MinecraftServer server, ItemStack stack, VaultFindFate fate,
                               @Nullable UUID who, String name) {
        try {
            if (server == null || !VaultFindHolders.isNumberOne(stack)) return;
            if (RunIntegrity.isOffRecordWorld() || !DungeonTrainConfig.isWorldInfoToRelay()) return;
            UUID claim = VaultFinds.claimOf(stack).orElse(null);
            if (who == null && claim == null) return;   // the relay could not tell whose find it was
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            VaultFindHolders.forget(itemId);
            VaultFindFateQueue.get(server).add(new Loss(UUID.randomUUID(), itemId, claim, fate, who, name,
                System.currentTimeMillis()));
            LOGGER.info("[DungeonTrain] vault find {} #1 {} by {}", itemId, fate.wire(), who == null ? "its last holder" : name);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find fate failed: {}", t.toString());
        }
    }

    // ---------------- telling the relay ----------------

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SEND_INTERVAL_TICKS != 0) return;
        try {
            if (!DungeonTrainConfig.isWorldInfoToRelay()) return;
            VaultFindFateQueue queue = VaultFindFateQueue.get(server);
            long now = System.currentTimeMillis();
            for (Loss loss : queue.waiting()) {
                if (!due(now, TRIED.get(loss.id())) || !IN_FLIGHT.add(loss.id())) continue;
                TRIED.put(loss.id(), now);
                WorldFirstsClient.reportFate(loss, now, status -> server.execute(() -> onAnswer(server, loss.id(), status)));
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] vault find fate send failed: {}", t.toString());
        }
    }

    private static void onAnswer(MinecraftServer server, UUID id, int status) {
        IN_FLIGHT.remove(id);
        if (!settles(status)) return;
        TRIED.remove(id);
        VaultFindFateQueue.get(server).remove(id);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        IN_FLIGHT.clear();
        TRIED.clear();
    }
}
