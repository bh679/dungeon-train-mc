package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.OffRecordWorld;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * "Ten Burritos Please, Extra Everything": a hidden Secrete Menu advancement for earning
 * {@link CompletionistAdvancement} ten times, resetting with {@link StartAgainAdvancement} in between.
 *
 * <p>The count is the burritos {@link BurritoClock} has recorded, every difficulty together
 * ({@link BurritoClock#totalCompletions}). Burritos earned before that record began (October 2026), in
 * Free Play or on a profile that could not be vouched for are not in it. A reset never clears this one,
 * like everything in The Secrete Menu, and the tab-complete advancement does not ask for it
 * ({@code notForTabComplete}).</p>
 *
 * <p>Checked just after a burrito ({@link DeferredCapstoneGrants}, so its card follows the burrito's), at
 * login and after a difficulty change.</p>
 */
public final class TenBurritosAdvancement {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "secrete_menu/burrito_10");

    /** Burritos needed. */
    static final int BURRITOS = 10;

    private TenBurritosAdvancement() {}

    /** Is {@code earned} burritos enough? */
    static boolean isEnough(int earned) {
        return earned >= BURRITOS;
    }

    /** Grant it to {@code player} if they have earned enough burritos. Idempotent. */
    public static void checkAndGrant(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || OffRecordWorld.isApart()) return; // a test world has no part in the real count
        AdvancementHolder self = server.getAdvancements().get(ID);
        if (self == null) return; // data not loaded (e.g. datapack stripped)
        if (player.getAdvancements().getOrStartProgress(self).isDone()) return;
        int earned = BurritoClock.totalCompletions(player.getUUID());
        if (!isEnough(earned)) return;
        boolean granted = false;
        for (String key : self.value().criteria().keySet()) {
            if (player.getAdvancements().award(self, key)) granted = true;
        }
        if (granted) {
            LOGGER.info("[DungeonTrain] Granted {} to {} ({} burritos)", ID, player.getName().getString(), earned);
        }
    }
}
