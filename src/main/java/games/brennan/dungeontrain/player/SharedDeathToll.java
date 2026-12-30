package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * What a death costs in a world that goes on without the player who died. Alone on their own world the
 * world ends, which takes what they dropped, and the new run empties their Ender Chest
 * ({@link LoseAllOnDeath}). With anyone else on, or on a dedicated server, the world stays, so the same
 * cost is taken here instead: the drops never fall, and the Ender Chest is emptied as the next life starts.
 *
 * <p>Only where {@link LoseAllOnDeath#applies} already holds, and never in hardcore. Server thread only.</p>
 */
public final class SharedDeathToll {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * On what fell from a player who died alone on their own world: it lies there for the death scene, and
     * goes if the world turns out to stay ({@link #removeLostDrops}).
     */
    static final String LOST_TAG = "dungeontrain_lost_on_death";

    private SharedDeathToll() {}

    /** Whether death takes everything from {@code player} here. */
    public static boolean applies(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return server != null && applies(LoseAllOnDeath.applies(player), server.isHardcore());
    }

    /** Whether {@code player}'s next life starts in this same world, so the cost is taken here. */
    public static boolean takenHere(ServerPlayer player) {
        return takenHere(applies(player), SharedRun.endsWorld(player.getServer(), player));
    }

    /**
     * {@code player} died and {@code drops} are about to fall.
     *
     * @return true when they must not fall at all
     */
    public static boolean onDrops(ServerPlayer player, Collection<ItemEntity> drops) {
        if (!applies(player)) return false;
        if (takenHere(player)) {
            LOGGER.info("[DungeonTrain] death: {}'s {} drop(s) are lost with the life", player.getGameProfile().getName(), drops.size());
            return true;
        }
        for (ItemEntity drop : drops) drop.addTag(LOST_TAG);
        return false;
    }

    /**
     * {@code player} is alive again in the world they died in: nothing they dropped is left, nothing rides
     * along in a backpack, and the Ender Chest is emptied as a new run empties it.
     *
     * @param strip also empty what they carry; false where the caller already has (the tribute room's way out)
     */
    public static void startNextLife(ServerPlayer player, boolean strip) {
        if (!takenHere(player)) return;
        removeLostDrops(player.getServer());
        if (strip) LoseAllOnDeath.strip(player);
        LoseAllOnDeath.wipeEnderChest(player);
    }

    /** Remove every drop marked {@link #LOST_TAG}: the world they fell in did not end after all. */
    public static int removeLostDrops(MinecraftServer server) {
        if (server == null) return 0;
        List<Entity> lost = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (isLostDrop(entity)) lost.add(entity);
            }
        }
        lost.forEach(Entity::discard);
        if (!lost.isEmpty()) LOGGER.info("[DungeonTrain] death: {} drop(s) left from a finished life removed", lost.size());
        return lost.size();
    }

    /** What a new life would take from {@code player}: what they carry, and what {@link LoseAllOnDeath#whatStays} lets go. */
    public static Preview preview(ServerPlayer player) {
        if (!takenHere(player)) return Preview.NOTHING;
        List<ItemStack> carried = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) carried.add(stack.copy());
        }
        EnderChestKeep chest = LoseAllOnDeath.whatStays(player);
        return new Preview(true, List.copyOf(carried), chest.lost().stream().map(ItemStack::copy).toList(), chest.keptCount());
    }

    /** True for a drop left by a death that took everything; the runway sweep may have it. */
    public static boolean isLostDrop(Entity entity) {
        return entity instanceof ItemEntity && hasLostTag(entity.getTags());
    }

    /**
     * What the warning before a new life shows.
     *
     * @param rule       death takes everything here
     * @param carried    what they carry
     * @param enderChest what the Ender Chest loses
     * @param safe       how many older Ender Chest items stay
     */
    public record Preview(boolean rule, List<ItemStack> carried, List<ItemStack> enderChest, int safe) {
        public static final Preview NOTHING = new Preview(false, List.of(), List.of(), 0);
    }

    /** The pure rules, for tests. */
    static boolean applies(boolean loseAll, boolean hardcore) {
        return loseAll && !hardcore;
    }

    static boolean takenHere(boolean applies, boolean endsWorld) {
        return applies && !endsWorld;
    }

    static boolean hasLostTag(Set<String> tags) {
        return tags.contains(LOST_TAG);
    }
}
