package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.FreePlayConfirmResponsePacket;
import games.brennan.dungeontrain.net.ShowFreePlayConfirmPacket;
import net.minecraft.client.Minecraft;

/**
 * Client-side entry point for the Free Play confirmation prompt. The server holds
 * the triggering action and asks; the client decides whether to surface the
 * screen or — if the player ticked "Don't show this again" — silently confirm so
 * the action proceeds with no interruption.
 */
public final class FreePlayConfirmClient {

    private FreePlayConfirmClient() {}

    public static void onShow(ShowFreePlayConfirmPacket packet) {
        if (packet.live()) {
            // Always shown, whatever "Don't show this again" says: here a yes is a kick.
            Minecraft.getInstance().setScreen(
                new LiveServerWarningScreen(packet.label(), packet.kicks(), packet.kicksBeforeBan()));
            return;
        }
        if (ClientDisplayConfig.isFreePlayConfirmOptedOut()) {
            DungeonTrainNet.sendToServer(new FreePlayConfirmResponsePacket(true));
            return;
        }
        Minecraft.getInstance().setScreen(new FreePlayConfirmScreen(packet.label()));
    }
}
