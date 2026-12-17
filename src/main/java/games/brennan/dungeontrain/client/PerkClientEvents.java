package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.perks.state.PerkClientBalances;
import games.brennan.dungeontrain.client.perks.state.PerkClientLives;
import games.brennan.dungeontrain.client.perks.state.PerkClientState;
import games.brennan.dungeontrain.perks.PerksMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Clears {@link PerkClientState} on logout so a new world never inherits the last server's perks. */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class PerkClientEvents {

    private PerkClientEvents() {}

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        PerkClientState.clear();
        games.brennan.dungeontrain.perks.PerksGate.clearClient();
        PerkClientBalances.clear();
        PerkClientLives.clear();
    }
}
