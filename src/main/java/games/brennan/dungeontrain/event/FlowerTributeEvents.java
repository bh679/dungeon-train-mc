package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.vista.TvItems;
import games.brennan.dungeontrain.narrative.FlowerTributePool;
import games.brennan.dungeontrain.net.FlowerPlantedPacket;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.StatAwardEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Tells a player's client that they planted a flower, a mushroom or a tree's sapling, in the ground or in a pot, while
 * wearing a TV or Live Eye: the client may then ask who in the Live chat it is for ({@link FlowerPlantedPacket}). Watches only; a placement
 * is never changed.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class FlowerTributeEvents {

    /**
     * Small and tall flowers and saplings, modded ones with them; not the leaves vanilla's {@code flowers} holds.
     * BetterEnd tags only its saplings, so its flowers are named one by one, with the seeds of those that have no item
     * once grown. No tag holds the small mushrooms, so they are named too; giant ones, molds
     * and mushroom grass do not count.
     */
    public static final TagKey<Block> TRIBUTE_FLOWERS =
        TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "tribute_flowers"));

    private FlowerTributeEvents() {}

    /**
     * LOWEST, so a handler that cancels the placement has already run. A tall flower is one (multi-place) event. Bone
     * meal on grass fires this too for the flowers it grows, so the flower must be the item in hand (NeoForge puts the
     * placed item back in the stack for the event).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel)) return;
        if (event.getEntity() instanceof ServerPlayer player && holds(player, event.getPlacedBlock())) {
            planted(player, event.getPlacedBlock());
        }
    }

    private static boolean holds(ServerPlayer player, BlockState state) {
        return player.isHolding(stack -> stack.getItem() instanceof BlockItem item && item.getBlock() == state.getBlock());
    }

    /** Potting a plant places no block item; vanilla awards this stat for it, with the plant still in hand. */
    @SubscribeEvent
    public static void onStat(StatAwardEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!event.getStat().equals(Stats.CUSTOM.get(Stats.POT_FLOWER))) return;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack held = player.getItemInHand(hand);
            if (held.getItem() instanceof BlockItem item && planted(player, item.getBlock().defaultBlockState())) return;
        }
    }

    /** {@code planter} put {@code plant} on open water, which fires no place event ({@code WaterPlantPlacedMixin}). */
    public static void onPlacedOnWater(ServerPlayer planter, Block plant) {
        planted(planter, plant.defaultBlockState());
    }

    /** Whether {@code state} is a flower, mushroom or sapling; its planter is told when they are dressed for the Live chat. */
    private static boolean planted(ServerPlayer player, BlockState state) {
        if (!state.is(TRIBUTE_FLOWERS)) return false;
        ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
        if (TvItems.isTv(head) || LiveFeedEvents.isCamcorder(head)) {
            FlowerTributePool.mayBecomeOwed(player.getUUID());
            PacketDistributor.sendToPlayer(player, new FlowerPlantedPacket(BuiltInRegistries.BLOCK.getKey(state.getBlock())));
        }
        return true;
    }
}
