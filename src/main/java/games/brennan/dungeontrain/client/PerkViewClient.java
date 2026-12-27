package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.perks.PerkDisplayMode;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PerkViewPacket;
import net.minecraft.client.Minecraft;

/**
 * This client's side of the Perk view row. The choice lives in the player's perk file on the server
 * ({@code event/PerkViewSync}); the client config keeps the last one the server named, so the row is right
 * on the title screen too, and a choice made there, sent when the next world is joined.
 */
public final class PerkViewClient {

    private PerkViewClient() {}

    /** The view the row shows. */
    public static PerkDisplayMode view() {
        return PerkDisplayMode.parse(ClientDisplayConfig.getPerkView()).orElse(PerkDisplayMode.SKY);
    }

    /** The player picked {@code mode} on the row: tell the server now, or on the next join. */
    public static void pick(PerkDisplayMode mode) {
        boolean connected = Minecraft.getInstance().getConnection() != null;
        ClientDisplayConfig.setPerkView(mode.id(), !connected);
        if (connected) DungeonTrainNet.sendToServer(new PerkViewPacket(mode));
    }

    /** The server named the view (on login, after {@code /perks}, or in answer to a pick). A choice still waiting wins. */
    public static void fromServer(PerkDisplayMode mode) {
        if (ClientDisplayConfig.isPerkViewWaiting()) {
            pick(view());
            return;
        }
        if (mode != view()) ClientDisplayConfig.setPerkView(mode.id(), false);
    }
}
