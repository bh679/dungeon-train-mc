package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.player.LiveStreamers;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Where a loot-rolled Live Eye settles into a player's inventory (or straight into the Edible Backpack).
 * It has almost always been decided by then ({@link LiveEyeContainerEvents}), so nobody sees it change; one
 * still {@link LiveHeadpiecePendingTag pending} (a hopper feeding an open chest) becomes whatever
 * {@link LiveEyeLootResolver} gives this player, without a word. A new Live Eye replaces the one they had
 * stored, which becomes the TV.
 *
 * <p>It also holds every player to one Live Eye, counting the ender chest, the backpack and anything
 * packed in a shulker box: picking a second one up off the ground swaps it for the one they had (that one
 * becomes a TV), unless they are wearing theirs or are live, when it stays on the ground. (One a PlayerMob
 * or Echo drops has already landed as a TV for them: {@link LiveEyeContainerEvents#onItemSpawn}.) Any that arrives
 * another way (out of a chest, say) becomes a TV, and the worn one is the one kept. Creative players are exempt.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveHeadpieceLootGate {

    /** Sweep cadence for headpieces that arrived without passing through a hand. */
    private static final int SWEEP_INTERVAL_TICKS = 20;
    /** Told when an extra Live Eye they carry turns into a TV. */
    static final String KEY_ONE_EYE = "chat.dungeontrain.live.one_eye";
    /** Told when picking up a Live Eye turns the one they carried into a TV. */
    static final String KEY_EYE_SWAPPED = "chat.dungeontrain.live.eye_swapped";
    /** {@link Inventory} slot of the worn helmet: armour starts at 36, head is the last of the four. */
    private static final int HEAD_SLOT = Inventory.INVENTORY_SIZE + 3;
    /** No slot to keep, for {@link #keepOnly}. */
    private static final int NO_SLOT = -1;
    /** Where an allowed swap pickup is about to land, from Pre to Post (server thread only). */
    private static final Map<ServerPlayer, Integer> SWAP_SLOTS = new WeakHashMap<>();

    private LiveHeadpieceLootGate() {}

    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getTo();
        if (!LiveHeadpiecePendingTag.isPending(stack)) return;
        resolveEverywhere(player);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % SWEEP_INTERVAL_TICKS != 0) return;
        resolveEverywhere(player);
    }

    /**
     * A dropped Live Eye swaps for the one a player holds: the pickup goes ahead and {@link #onPickedUp}
     * turns the old one into a TV. Not while they wear it or are live: then it stays on the ground.
     * Pre fires every tick the player touches the item, so nothing changes here; only the slot the eye
     * will land in is remembered ({@link Inventory#getFreeSlot}, where vanilla puts an unstackable item).
     */
    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player.isCreative()) return;
        if (LiveEyeHoldings.count(event.getItemEntity().getItem()) == 0) return;
        if (!LiveEyeLootResolver.holdsLiveEye(player)) return;
        Inventory inv = player.getInventory();
        if (isWornOrLive(player)) {
            event.setCanPickup(TriState.FALSE);
            return;
        }
        SWAP_SLOTS.put(player, inv.getFreeSlot());
    }

    /** The swap itself, once the eye is really in: every Live Eye but the new one becomes a TV. */
    @SubscribeEvent
    public static void onPickedUp(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        Integer slot = SWAP_SLOTS.remove(player);
        if (slot == null || slot < 0 || LiveEyeHoldings.count(event.getOriginalStack()) == 0) return;
        Inventory inv = player.getInventory();
        // Landed somewhere else (another mod's routing): the sweep's enforceOne still keeps them at one.
        if (!LiveEyeHoldings.isRealEye(inv.getItem(slot))) return;
        if (keepOnly(player, slot, NO_SLOT) > 0) {
            player.sendSystemMessage(Component.translatable(KEY_EYE_SWAPPED).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Their own Live Eye can't be replaced by a new one: they are wearing it, or streaming. */
    static boolean isWornOrLive(ServerPlayer player) {
        return LiveEyeHoldings.isRealEye(player.getInventory().getItem(HEAD_SLOT))
            || LiveStreamers.isStreamer(player.server, player.getUUID());
    }

    /**
     * Turn every Live Eye {@code player} has into a TV, except in the one inventory or backpack slot given
     * ({@link #NO_SLOT} for the other). Returns how many of the ones they carry
     * turned: one in the ender chest turns without a word.
     */
    private static int keepOnly(ServerPlayer player, int inventorySlot, int backpackSlot) {
        int[] allowance = {0};
        Inventory inv = player.getInventory();
        int converted = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (i != inventorySlot) converted += LiveEyeHoldings.cap(inv, i, allowance, LiveEyeLootResolver::tv);
        }
        capEnderChest(player, allowance);
        ItemStackHandler backpack = LiveEyeLootResolver.backpack(player);
        for (int i = 0; i < backpack.getSlots(); i++) {
            if (i != backpackSlot) converted += LiveEyeHoldings.cap(backpack, i, allowance, LiveEyeLootResolver::tv);
        }
        return converted;
    }

    /** The ender chest's share of a cap. Not counted, so chat never mentions it. */
    private static void capEnderChest(ServerPlayer player, int[] allowance) {
        ChestWrites.write(player, "one live eye", () -> {
            Container ender = player.getEnderChestInventory();
            for (int i = 0; i < ender.getContainerSize(); i++) {
                LiveEyeHoldings.cap(ender, i, allowance, LiveEyeLootResolver::tv);
            }
        });
    }

    /** Walk the inventory once; undecided and untaken items are rare, and the tag check is the only cost. */
    private static void resolveEverywhere(ServerPlayer player) {
        Inventory inv = player.getInventory();
        int swapped = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            int slot = i;
            swapped += arrive(player, inv.getItem(i), stack -> inv.setItem(slot, stack), () -> keepOnly(player, slot, NO_SLOT));
        }
        ItemStackHandler backpack = LiveEyeLootResolver.backpack(player);
        for (int i = 0; i < backpack.getSlots(); i++) {
            int slot = i;
            swapped += arrive(player, backpack.getStackInSlot(i), stack -> backpack.setStackInSlot(slot, stack),
                () -> keepOnly(player, NO_SLOT, slot));
        }
        if (swapped > 0) {
            player.sendSystemMessage(Component.translatable(KEY_EYE_SWAPPED).withStyle(ChatFormatting.GRAY));
        }
        enforceOne(player);
    }

    /**
     * {@code stack} has just reached {@code player}: decide it if it is still pending, {@code put} it back
     * without its markers, and let a new Live Eye replace the one they had ({@code dropOthers} turns those
     * into TVs), unless they wear theirs or are live. Returns how many of the ones they carry turned.
     */
    private static int arrive(ServerPlayer player, ItemStack stack, Consumer<ItemStack> put, IntSupplier dropOthers) {
        boolean pending = LiveHeadpiecePendingTag.isPending(stack);
        if (!pending && !LiveHeadpiecePendingTag.isUntaken(stack)) return 0;
        boolean wornOrLive = isWornOrLive(player);
        ItemStack taken = pending ? LiveEyeLootResolver.resolve(player, stack, wornOrLive) : stack.copy();
        LiveHeadpiecePendingTag.clearUntaken(taken);
        put.accept(taken);
        if (wornOrLive || player.isCreative() || !LiveEyeHoldings.isRealEye(taken)) return 0;
        return dropOthers.getAsInt();
    }

    /** More than one Live Eye held: keep the worn one (else the first found), every other becomes a TV. */
    private static void enforceOne(ServerPlayer player) {
        if (player.isCreative()) return;
        int extras = LiveEyeLootResolver.extrasOver(LiveEyeLootResolver.heldLiveEyes(player));
        if (extras == 0) return;
        Inventory inv = player.getInventory();
        int[] allowance = {1};
        int converted = LiveEyeHoldings.cap(inv, HEAD_SLOT, allowance, LiveEyeLootResolver::tv);
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (i != HEAD_SLOT) converted += LiveEyeHoldings.cap(inv, i, allowance, LiveEyeLootResolver::tv);
        }
        capEnderChest(player, allowance);
        ItemStackHandler backpack = LiveEyeLootResolver.backpack(player);
        for (int i = 0; i < backpack.getSlots(); i++) {
            converted += LiveEyeHoldings.cap(backpack, i, allowance, LiveEyeLootResolver::tv);
        }
        if (converted > 0) {
            player.sendSystemMessage(Component.translatable(KEY_ONE_EYE).withStyle(ChatFormatting.GRAY));
        }
    }
}
