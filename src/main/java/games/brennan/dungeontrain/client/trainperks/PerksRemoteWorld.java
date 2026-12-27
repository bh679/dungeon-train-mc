package games.brennan.dungeontrain.client.trainperks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trainperks.PerksLaunch;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Tells {@link PerksLaunch} when this client is on someone else's server, whose answer on perks counts. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerksRemoteWorld {

    private PerksRemoteWorld() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        PerksLaunch.setInRemoteWorld(!Minecraft.getInstance().hasSingleplayerServer());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        PerksLaunch.setInRemoteWorld(false);
    }
}
