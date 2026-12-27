package games.brennan.dungeontrain.event;

import games.brennan.dungeonperks.perks.PerkDisplay;
import games.brennan.dungeonperks.perks.PerkDisplayMode;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PerkViewPacket;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.List;

/**
 * Keeps the Options screen's Perk view row and {@code /perks <view>} on one value: the player's perk file
 * on the server ({@link PerkDisplay}). The client only mirrors it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerkViewSync {

    /** The views the row offers. {@link PerkDisplayMode#AUTO} is left out: it is the sky. */
    public static final List<PerkDisplayMode> CHOICES =
        List.of(PerkDisplayMode.SKY, PerkDisplayMode.THREE_D, PerkDisplayMode.TWO_D);

    /** CLIENT: the view the server last named. Each login sends it again, so it never outlives a world. */
    private static volatile PerkDisplayMode clientView = PerkDisplayMode.SKY;

    private PerkViewSync() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) tell(player);
    }

    /** SERVER: tell {@code player}'s client which view their apples use now. */
    public static void tell(ServerPlayer player) {
        DungeonTrainNet.sendTo(player, new PerkViewPacket(PerkDisplay.resolve(player)));
    }

    /** SERVER: the player picked {@code mode} on their Options screen. The answer puts a refused row right. */
    public static void pickedOnClient(ServerPlayer player, PerkDisplayMode mode) {
        if (PerksGate.isOn() && CHOICES.contains(mode) && PerkDisplay.setting(player) != mode) {
            PerkDisplay.set(player, mode);
        }
        tell(player);
    }

    /** CLIENT: the server named the view. */
    public static void receivedFromServer(PerkDisplayMode mode) {
        clientView = shown(mode);
    }

    /** CLIENT: the view the row shows. */
    public static PerkDisplayMode clientView() {
        return clientView;
    }

    /** CLIENT: the player picked {@code mode} on the row. */
    public static void pick(PerkDisplayMode mode) {
        clientView = shown(mode);
        DungeonTrainNet.sendToServer(new PerkViewPacket(mode));
    }

    /** {@code mode} as one of {@link #CHOICES}. */
    static PerkDisplayMode shown(PerkDisplayMode mode) {
        return CHOICES.contains(mode) ? mode : PerkDisplayMode.SKY;
    }
}
