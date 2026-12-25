package games.brennan.dungeontrain.client.join;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.discordpresence.config.NetworkGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.BotLaunch;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.ContentMode;
import games.brennan.dungeontrain.mixin.client.ClientCommonListenerServerDataAccessor;
import games.brennan.dungeontrain.net.join.JoinAnswerPacket;
import games.brennan.dungeontrain.net.join.JoinDecision;
import games.brennan.dungeontrain.net.join.ServerProfile;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The client's half of the join handshake. While a connection is still being set up the server says
 * what it is ({@link ServerProfile}); this decides ({@link JoinDecision}) and either answers and carries
 * on into the world, or leaves the connection and shows a card:
 *
 * <ul>
 *   <li>{@link JoinServerScreen}: the server uses the internet and this player's is off. Join saves the
 *       answer for that server and connects again.</li>
 *   <li>{@link CantJoinServerScreen}: the server is for the other mode. Back only.</li>
 * </ul>
 *
 * <p>While the player is on a server that uses the internet, their internet answer is "on for this
 * server" ({@link NetworkGate#setSessionGrant}); it is cleared when they leave, and their stored answer
 * is never touched here.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class JoinHandshakeClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A card waiting for the "disconnected" screen it replaces. */
    private record Pending(JoinDecision decision, ServerProfile profile, @Nullable ServerData server) {}

    @Nullable private static Pending pending;

    private JoinHandshakeClient() {}

    public static void onProfile(ServerProfile profile, IPayloadContext ctx) {
        ContentMode mine = ClientDisplayConfig.getContentMode();
        JoinDecision decision = JoinDecision.decide(profile, mine,
                DiscordPresenceClientConfig.isGrantedStored(), AcceptedServers.has(profile.serverId()));
        // An unattended client launched to accept everything never stops at the join card.
        if (decision == JoinDecision.ASK_INTERNET && BotLaunch.grants()) decision = JoinDecision.JOIN;

        if (decision == JoinDecision.JOIN) {
            NetworkGate.setSessionGrant(profile.internet());
            ctx.reply(new JoinAnswerPacket(mine.name(), true));
            return;
        }
        NetworkGate.setSessionGrant(false);
        pending = new Pending(decision, profile, serverOf(ctx));
        LOGGER.info("[DungeonTrain] not joining yet: {}", decision);
        ctx.disconnect(Component.translatable(decision == JoinDecision.BLOCK_MODE
                ? "gui.dungeontrain.cant_join.title" : "gui.dungeontrain.join.title"));
    }

    /** The "disconnected" screen that follows our own leaving becomes the card. */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        if (next instanceof TitleScreen || next instanceof JoinMultiplayerScreen) {
            NetworkGate.setSessionGrant(false);
            return;
        }
        Pending card = pending;
        if (card == null || !(next instanceof DisconnectedScreen)) return;
        pending = null;
        Screen back = new JoinMultiplayerScreen(new TitleScreen());
        // Nobody is there to read a card on an unattended client: it goes back to the server list.
        if (BotLaunch.active()) {
            event.setNewScreen(back);
            return;
        }
        event.setNewScreen(card.decision() == JoinDecision.BLOCK_MODE
                ? new CantJoinServerScreen(back, card.profile().mode())
                : new JoinServerScreen(back, card.profile(), card.server()));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        NetworkGate.setSessionGrant(false);
    }

    @Nullable
    private static ServerData serverOf(IPayloadContext ctx) {
        try {
            return ctx.listener() instanceof ClientCommonListenerServerDataAccessor a ? a.dungeontrain$serverData() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
