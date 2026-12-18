package games.brennan.dungeontrain.client.perks.state;

import games.brennan.dungeontrain.client.perks.PerksScreen;
import net.minecraft.client.Minecraft;

/**
 * Client door into the perks menu, opened by the server after a cosmic apple is eaten
 * ({@link games.brennan.dungeontrain.perks.net.OpenPerksMenuPacket}). Another screen already up (a book,
 * a chest) wins: the point stays banked and the menu waits for the P key.
 */
public final class PerksMenuOpener {

    private PerksMenuOpener() {}

    public static void open(int activePoints) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !games.brennan.dungeontrain.perks.PerksGate.isOnClient()) return;
        if (mc.screen != null && !(mc.screen instanceof PerksScreen)) return;
        PerksScreen.open(true);
    }
}
