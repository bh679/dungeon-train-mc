package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Whether the server last said the local player is inside a dimensional room ({@code net.GravityRoomPacket}). */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class GravityRoomClient {

    private static volatile boolean inRoom;

    private GravityRoomClient() {}

    public static void set(boolean in) {
        inRoom = in;
    }

    public static boolean inRoom() {
        return inRoom;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        inRoom = false;
    }
}
