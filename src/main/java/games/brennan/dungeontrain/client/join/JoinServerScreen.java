package games.brennan.dungeontrain.client.join;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordCredentials;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.net.join.ServerProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * "Join this server?": shown in place of entering a server that uses the internet when this player's
 * own internet setting is off. Joining a server is agreeing to what that server does, so the only two
 * ways on are Back and Join.
 *
 * <p>Join remembers the answer for that server only and connects again. With "Use these settings
 * everywhere" ticked it also turns the player's own internet setting on, exactly as the title-screen
 * card's button does.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class JoinServerScreen extends Screen {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final Screen back;
    private final ServerProfile profile;
    @Nullable private final ServerData server;
    private boolean everywhere;
    private JoinCardLayout card;

    public JoinServerScreen(Screen back, ServerProfile profile, @Nullable ServerData server) {
        super(Component.translatable("gui.dungeontrain.join.title"));
        this.back = back;
        this.profile = profile;
        this.server = server;
    }

    @Override
    protected void init() {
        boolean kid = profile.mode().isKid();
        card = new JoinCardLayout(this.font, this.width)
                .text(Component.translatable("gui.dungeontrain.join.line"), JoinCardLayout.WHITE)
                .ticked(Component.translatable(kid ? "gui.dungeontrain.consent.content.kid"
                                                   : "gui.dungeontrain.consent.content.adult"))
                .ticked(Component.translatable("gui.dungeontrain.consent.telemetry"))
                .ticked(Component.translatable("gui.dungeontrain.consent.reincarnations"))
                .gap()
                .text(Component.translatable("gui.dungeontrain.join.own"), JoinCardLayout.GREY);
        Checkbox box = Checkbox.builder(Component.translatable("gui.dungeontrain.join.everywhere"), this.font)
                .maxWidth(card.innerWidth())
                .selected(everywhere)
                .onValueChange((b, ticked) -> everywhere = ticked)
                .build();
        card.place(this.width, this.height, box.getHeight() + JoinCardLayout.GAP);
        box.setPosition(card.left(), card.widgetsY());
        this.addRenderableWidget(box);

        int half = (card.innerWidth() - JoinCardLayout.GAP) / 2;
        this.addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.join.back"), b -> onClose())
                .bounds(card.left(), card.buttonY(), half, JoinCardLayout.BUTTON_H).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.join.join"), b -> join())
                .bounds(card.left() + card.innerWidth() - half, card.buttonY(), half, JoinCardLayout.BUTTON_H).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        card.render(g, this.title);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(back);
    }

    private void join() {
        AcceptedServers.add(profile.serverId());
        if (everywhere) grantEverywhere();
        Minecraft mc = Minecraft.getInstance();
        if (server == null) {
            mc.setScreen(back);
            return;
        }
        ConnectScreen.startConnecting(back, mc, ServerAddress.parseString(server.ip), server, false, null);
    }

    /** The same two writes the title-screen consent card's button makes. */
    private static void grantEverywhere() {
        try {
            DiscordPresenceClientConfig.setConsentVersion(DiscordCredentials.providerNetworkConsentVersion());
            DiscordPresenceClientConfig.setConsent(DiscordPresenceClientConfig.Consent.GRANTED);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not turn the internet setting on everywhere", e);
        }
    }
}
