package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.net.party.PartyPromptPacket;
import net.minecraft.client.Minecraft;

/** Opens, updates and closes the host's bed screen as the server says ({@link PartyPromptPacket}). */
public final class PartyPromptClient {

    /** The bed use whose screen the host closed: a list still on its way must not bring it back. */
    private static int closed;

    private PartyPromptClient() {}

    public static void on(PartyPromptPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        PartyPromptScreen shown = mc.screen instanceof PartyPromptScreen s ? s : null;
        if (!packet.open()) {
            if (shown != null) shown.closeQuietly();
            return;
        }
        if (mc.player == null || packet.session() == closed) return;
        if (shown != null) shown.update(packet);
        else mc.setScreen(new PartyPromptScreen(packet));
    }

    static void closedByHost(int session) {
        closed = session;
    }
}
