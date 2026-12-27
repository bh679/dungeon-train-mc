package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeonperks.perks.effects.warlock.minion.Minions;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AllAtOnceAdvancement;
import games.brennan.dungeontrain.advancement.LifeDisqualification;
import games.brennan.dungeontrain.player.MinionKill;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * A mob you summoned or converted kills on your behalf: its first kill ends your pacifist life, as your own
 * first blow would, and the message names it. Turning or summoning the mob costs nothing, nor does a
 * fight it doesn't finish, and its kills never reach your own kill or damage totals.
 *
 * <p>An owner who is offline is not charged. Tamed pets are not counted.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MinionKillEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MinionKillEvents() {}

    /** LOWEST: a death another handler cancels (a totem, a minion's own) is no kill. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) return;
        Entity killer = KillCredit.resolveKiller(victim, event.getSource()).orElse(null);
        if (killer == null || killer == victim) return;
        UUID summoner = Minions.ownerOf(killer);
        UUID ownerId = summoner != null ? summoner : ConvertMobEvents.ownerOf(killer);
        if (ownerId == null) return;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(ownerId);
        if (owner == null || owner == victim || LifeDisqualification.isPaused(owner)) return;

        MinionKill kill = new MinionKill(summoner != null, killer.getName(), victim.getName());
        if (!owner.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).recordMinionKill(kill)) return;
        LOGGER.debug("[DungeonTrain] {} is no longer a pacifist: {}", owner.getScoreboardName(), kill.describe().getString());
        LifeDisqualification.notify(owner, LifeDisqualification.pacifistTiers());
        AllAtOnceAdvancement.markLost(owner);
    }
}
