package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Records what each player holds into {@link GlobalItemsSeen}, every few seconds, so the trader's item
 * book can offer it in any later life. Free Play and creative add nothing (a creative inventory would
 * fill the book with everything), as Terra Omnia's biome progress does.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ItemsSeenEvents {

    /** Every 5 seconds per player: holding an item for a moment is enough. */
    static final int SCAN_TICKS = 100;

    private ItemsSeenEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if ((player.tickCount + player.getId()) % SCAN_TICKS != 0) return;
        if (player.isCreative() || player.isSpectator() || RunIntegrity.isOffRecord(player)) return;
        Set<ResourceLocation> held = new HashSet<>();
        for (ItemStack st : player.getInventory().items) addId(held, st);
        for (ItemStack st : player.getInventory().armor) addId(held, st);
        for (ItemStack st : player.getInventory().offhand) addId(held, st);
        if (!held.isEmpty()) GlobalItemsSeen.addAll(player.getUUID(), held);
    }

    private static void addId(Set<ResourceLocation> into, ItemStack st) {
        if (!st.isEmpty()) into.add(BuiltInRegistries.ITEM.getKey(st.getItem()));
    }

    /** Read the player's held items in the background now, so the item book has them when asked. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        GlobalItemsSeen.preload(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        GlobalItemsSeen.evict(event.getEntity().getUUID());
    }
}
