package games.brennan.dungeontrain.client.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.DeathMomentScreen;
import games.brennan.dungeontrain.client.DeathScreenLayoutHandler;
import games.brennan.dungeontrain.client.menu.NewTrainAskScreen;
import games.brennan.dungeontrain.client.nap.party.PartyCardScreen;
import games.brennan.dungeontrain.client.nap.party.PartyText;
import games.brennan.dungeontrain.client.tributeroom.TributeArrivalScreen;
import games.brennan.dungeontrain.nap.party.NextPartyRun;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.NextTrainPacket;
import games.brennan.dungeontrain.net.party.RestartActionPacket;
import games.brennan.dungeontrain.net.party.RestartActionPacket.Action;
import games.brennan.dungeontrain.net.party.RestartAskPacket;
import games.brennan.dungeontrain.net.party.RestartPromptPacket;
import games.brennan.dungeontrain.net.party.RestartPromptPacket.Stage;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;

/**
 * What a party that has died sees ({@code player/restart/PartyRestart} decides): the host's choice, the guests'
 * wait, and the question to whoever isn't done with their death. Client thread.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PartyRestartClient {

    private static final String ESSENTIAL = "essential";

    /** The choice or the wait, for as long as it is owed; it comes back whenever no other screen is up. */
    @Nullable private static Screen owed;
    @Nullable private static RestartPromptPacket last;
    @Nullable private static NewTrainAskScreen ask;
    private static long askUntil;
    /** The next world is a party's, and Essential's own sharing does not start by itself. */
    private static boolean tellHostAboutEssential;

    private PartyRestartClient() {}

    // ------------------------------------------------------------------ the choice and the wait

    public static void onPrompt(RestartPromptPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        RestartPromptPacket before = last;
        last = packet;
        Screen old = owed;
        if (packet.stage() == Stage.CLOSED) {
            owed = null;
            last = null;
            if (old != null && mc.screen == old) mc.setScreen(null);
            return;
        }
        boolean host = mc.getSingleplayerServer() != null;
        if (host && old instanceof PartyRestartScreen choice) {
            choice.update(packet);
            return;
        }
        boolean same = before != null && before.stage() == packet.stage() && before.mayGoBack() == packet.mayGoBack();
        if (!host && old != null && same) return;
        owed = host ? new PartyRestartScreen(packet) : waiting(packet);
        if (mc.screen == null || mc.screen == old) mc.setScreen(owed);
    }

    private static Screen waiting(RestartPromptPacket packet) {
        PartyCardScreen card = PartyCardScreen.of("restart.title");
        if (packet.stage() == Stage.LEAVING) card.line("restart.message.leaving");
        else card.line("restart.wait.body", packet.hostName());
        if (packet.mayGoBack()) {
            card.button("restart.button.back", () -> DungeonTrainNet.sendToServer(new RestartActionPacket(Action.BACK_TO_TRAIN)));
        }
        return card.mainMenu(DeathScreenLayoutHandler::goToTitleScreen)
            .escape(() -> Minecraft.getInstance().setScreen(new PauseScreen(true)));
    }

    // ------------------------------------------------------------------ the question

    public static void onAsk(RestartAskPacket packet) {
        switch (packet.kind()) {
            case ASK -> {
                askUntil = Util.getMillis() + packet.seconds() * 1000L;
                ask = new NewTrainAskScreen(packet.hostName(), packet.inRoom(), askUntil, packet.carried(),
                    packet.enderChest(), PartyRestartClient::answer);
                return;
            }
            case CANCELLED -> say("restart.request.cancelled", packet.hostName());
            case SOMEONE_SAID_NO -> say("restart.request.someone_said_no");
            case OVER -> { }
        }
        closeAsk();
    }

    private static void say(String key, Object... args) {
        Minecraft.getInstance().gui.getChat().addMessage(PartyText.of(key, args).copy().withStyle(ChatFormatting.WHITE));
    }

    private static void answer(boolean yes) {
        if (ask == null) return;
        closeAsk();
        DungeonTrainNet.sendToServer(new RestartActionPacket(yes ? Action.ALLOW : Action.NOT_YET));
    }

    private static void closeAsk() {
        NewTrainAskScreen open = ask;
        ask = null;
        Minecraft mc = Minecraft.getInstance();
        if (open != null && mc.screen == open) mc.setScreen(open.parent());
    }

    // ------------------------------------------------------------------ the new train

    public static void onNextTrain(NextTrainPacket packet) {
        reset();
        if (Minecraft.getInstance().getSingleplayerServer() == null) {
            FollowParty.start(packet.runId(), packet.hostName());
            return;
        }
        tellHostAboutEssential = ModList.get().isLoaded(ESSENTIAL);
        DeathScreenLayoutHandler.launchPartyWorld(packet.runId(), packet.port());
    }

    private static void reset() {
        owed = null;
        last = null;
        ask = null;
    }

    // ------------------------------------------------------------------ keeping them up

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        NewTrainAskScreen question = ask;
        if (question != null) {
            if (Util.getMillis() >= askUntil) closeAsk();
            else if (mc.screen != question && !busy(mc.screen)) {
                // A chest left open would stay open on the server.
                if (mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
                question.over(mc.screen);
                mc.setScreen(question);
            }
            return;
        }
        if (owed != null && mc.screen == null) mc.setScreen(owed);
    }

    /** Screens that end by themselves, or that the player opened to say something or to leave. */
    private static boolean busy(@Nullable Screen screen) {
        return screen instanceof DeathMomentScreen || screen instanceof TributeArrivalScreen
            || screen instanceof ReceivingLevelScreen || screen instanceof PauseScreen || screen instanceof ChatScreen;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!tellHostAboutEssential) return;
        tellHostAboutEssential = false;
        say("restart.essential_host");
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof TitleScreen)) return;
        NextPartyRun.clear();
        tellHostAboutEssential = false;
    }
}
