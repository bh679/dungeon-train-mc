package games.brennan.dungeontrain.event;

import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.item.CosmicAppleItem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.PerkWelcomeBook;
import games.brennan.dungeontrain.narrative.PlayerPlayedMarker;
import games.brennan.dungeontrain.narrative.StartingBookContext;
import games.brennan.dungeontrain.narrative.StartingBookRegistry;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * The server side of {@link PerkWelcomeBook}: what the book does for a player right now, and the two
 * things that end its run (reading it, eating enough Cosmic Apples). A perks test world keeps its own
 * progress, so a tester still meets the book for the first time in real play.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerkWelcomeBookEvents {

    private PerkWelcomeBookEvents() {}

    /** What the perk book does for {@code player}'s next welcome strike. */
    public static PerkWelcomeBook.Delivery deliveryFor(ServerPlayer player) {
        if (!PerksGate.isOn() || StartingBookRegistry.countFor(StartingBookContext.PERKS) == 0) {
            return PerkWelcomeBook.Delivery.NEVER;
        }
        return PerkWelcomeBook.delivery(true, !Perks.state(player).unlocked().isEmpty(),
            PlayerPlayedMarker.perkBookProgress(player.getUUID(), PerksGate.isTestWorld()));
    }

    /** {@code player} opened and closed the welcome book {@code basename}. */
    static void onWelcomeBookRead(ServerPlayer player, String basename) {
        if (!PerksGate.isOn()) return;
        if (StartingBookRegistry.getByBasename(StartingBookContext.PERKS, basename).isEmpty()) return;
        PlayerPlayedMarker.markPerkBookRead(player.getUUID(), PerksGate.isTestWorld());
    }

    @SubscribeEvent
    public static void onFinishEating(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // The stack as it was before the bite. The whole stack goes in one (see CosmicAppleItem).
        ItemStack eaten = event.getItem();
        if (!CosmicAppleItem.isCosmicApple(eaten) || !PerksGate.isOn()) return;
        PlayerPlayedMarker.addPerkApplesEaten(player.getUUID(), PerksGate.isTestWorld(), eaten.getCount());
    }
}
