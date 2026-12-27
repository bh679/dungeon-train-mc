package games.brennan.dungeontrain.loot;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.nbt.CompoundTag;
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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import javax.annotation.Nullable;

/**
 * Notices a number 1 vault find being destroyed, how, and by whom, for the last line of its history in the
 * Archive Bot: "Burned by Ada". What it sees goes to {@link VaultFindReports}.
 *
 * <p>A player's own doing (an egg used, a mace worn out) names them. An item on the ground names who
 * threw it, or who died and dropped it, written onto the entity so it outlives a reload; the relay puts
 * one with no known player down to the last holder. Echoes carry copies of a player's gear, so what an
 * echo drops or throws does not count until a player takes it ({@link VaultFindMoves}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VaultFindFates {

    private VaultFindFates() {}

    // ---------------- the rules (pure) ----------------

    /** What an item entity that has just left the world for good came to; null when it was not lost. */
    @Nullable
    static VaultFindEvent onGone(boolean belowWorld, boolean expired) {
        return belowWorld || expired ? VaultFindEvent.LOST : null;
    }

    static VaultFindEvent onDamage(boolean fire) {
        return fire ? VaultFindEvent.BURNED : VaultFindEvent.DESTROYED;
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
            VaultFindEvent fate = onGone(belowWorld, item.getAge() >= item.lifespan);
            if (fate != null) dropped(level, item, fate);
        } else if (entity instanceof ThrownTrident trident && belowWorld) {
            thrown(level, trident);
        }
    }

    private static void dropped(ServerLevel level, ItemEntity item, VaultFindEvent fate) {
        CompoundTag data = item.getPersistentData();
        if (data.getBoolean(VaultFindMoves.NBT_IGNORE)) return;
        VaultFindReports.add(level.getServer(), VaultFindTag.of(item.getItem()).orElse(null), fate, VaultFindMoves.uuid(data, VaultFindMoves.NBT_WHO),
            data.getString(VaultFindMoves.NBT_NAME));
    }

    private static void thrown(ServerLevel level, ThrownTrident trident) {
        if (trident.pickup != AbstractArrow.Pickup.ALLOWED) return;   // back with its owner, or never a real one
        Entity owner = trident.getOwner();
        ItemStack stack = trident.getPickupItemStackOrigin();
        if (owner instanceof ServerPlayer player) byPlayer(player, stack, VaultFindEvent.LOST);
        else if (!(owner instanceof LivingEntity)) VaultFindReports.add(level.getServer(), VaultFindTag.of(stack).orElse(null), VaultFindEvent.LOST, null, "");
    }

    /** {@code entity} is using up {@code stack}, which is still whole: an egg, a placed block. */
    public static void onUsed(@Nullable Entity entity, ItemStack stack) {
        if (entity instanceof ServerPlayer player) byPlayer(player, stack, VaultFindEvent.USED);
    }

    /** {@code stack} in {@code entity}'s hands wore out, or vanished with its curse at their death. */
    public static void onBroken(@Nullable Entity entity, ItemStack stack) {
        if (entity instanceof ServerPlayer player) byPlayer(player, stack, VaultFindEvent.DESTROYED);
    }

    /** A dispenser at work: {@code before} is what it took, {@code after} what it has left of it. */
    public static void onDispensed(ServerLevel level, ItemStack before, ItemStack after) {
        if (before.getItem() instanceof SpawnEggItem && after.isEmpty()) VaultFindReports.add(level.getServer(), VaultFindTag.of(before).orElse(null), VaultFindEvent.USED, null, "");
    }

    @SubscribeEvent
    public static void onCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || VaultFindTag.of(event.getCrafting()).isPresent()) return;
        for (int i = 0; i < event.getInventory().getContainerSize(); i++) {
            byPlayer(player, event.getInventory().getItem(i), VaultFindEvent.USED);
        }
    }

    private static void byPlayer(ServerPlayer player, ItemStack stack, VaultFindEvent fate) {
        // Creative keeps the item; a machine's fake player is nobody; a dead player's echo has it now.
        if (player.hasInfiniteMaterials() || VaultFindMoves.isWithEcho(player, stack)) return;
        if (player instanceof FakePlayer) VaultFindReports.add(player.getServer(), VaultFindTag.of(stack).orElse(null), fate, null, "");
        else VaultFindReports.add(player, stack, fate);
    }
}
