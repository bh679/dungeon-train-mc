package games.brennan.dungeontrain.trader.broker;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.BandAdvancements;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Riding Traders stay off the train until a player has made it to the End. Reaching the End-islands
 * band earns {@code dungeon_train/reached_end_islands}; from then on traders roll in every carriage,
 * that life and every one after it. The advancement is the whole record: the cross-world
 * {@link games.brennan.dungeontrain.advancement.GlobalAchievementStore} replays it into each world at
 * login, and death never takes it away, so nothing new is saved.
 *
 * <p>A carriage is stamped once for everyone aboard, so one player who has reached the End is enough.
 * Editor previews and test stamps place their traders regardless, so trader rooms can still be built
 * and tried.</p>
 */
public final class RidingTraderUnlock {

    /** The advancement that unlocks traders. */
    public static final ResourceLocation UNLOCK = ResourceLocation.fromNamespaceAndPath(
        DungeonTrain.MOD_ID, "dungeon_train/" + BandAdvancements.END_ISLANDS);

    private RidingTraderUnlock() {}

    /**
     * The pure rule: may a trader be placed?
     *
     * @param anyUnlocked  whether any online player has {@link #UNLOCK}
     * @param editorOrTest whether the stamp is an editor preview or a test carriage
     */
    static boolean allowed(boolean anyUnlocked, boolean editorOrTest) {
        return editorOrTest || anyUnlocked;
    }

    /**
     * Should {@code entity}, about to be placed in a carriage, be left out? Only a
     * {@link BrokerEntity} ever is; every other mob is untouched.
     */
    public static boolean withholds(ServerLevel level, Entity entity, boolean editorOrTest) {
        if (!(entity instanceof BrokerEntity)) return false;
        return !allowed(anyPlayerUnlocked(level.getServer()), editorOrTest);
    }

    /** Has any online player reached the End? {@code false} when the advancement isn't loaded. */
    public static boolean anyPlayerUnlocked(MinecraftServer server) {
        if (server == null) return false;
        AdvancementHolder holder = server.getAdvancements().get(UNLOCK);
        if (holder == null) return false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.getAdvancements().getOrStartProgress(holder).isDone()) return true;
        }
        return false;
    }
}
