package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.perks.registry.PerkMenus;
import games.brennan.discordpresence.client.SurveySubmitClientHook;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.bugresponse.BugResponseChatNotifier;
import games.brennan.dungeontrain.client.moty.ModOfTheYearPopupHandler;
import games.brennan.dungeontrain.client.survey.KnownFeatureChatHint;
import games.brennan.dungeontrain.client.survey.KnownFeatureNoteHandler;
import games.brennan.discordpresence.survey.SurveyRegistry;
import org.slf4j.Logger;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import games.brennan.dungeontrain.client.skybox.SkyboxStencil;
import games.brennan.dungeontrain.client.live.FfmpegHint;
import games.brennan.dungeontrain.client.live.LiveTakeoverOffer;
import games.brennan.dungeontrain.client.live.LiveTakeoverChat;
import games.brennan.dungeontrain.client.live.LiveBotReport;
import games.brennan.dungeontrain.client.live.LiveStreamerDelete;
import games.brennan.dungeontrain.client.live.LiveChatFlip;
import games.brennan.dungeontrain.client.live.LiveGiftClient;
import games.brennan.dungeontrain.client.live.LiveReportButton;
import games.brennan.dungeontrain.client.live.LiveMicHint;
import games.brennan.dungeontrain.client.live.LiveOptionsCommand;
import games.brennan.dungeontrain.logrequest.LogRequestClient;
import games.brennan.dungeontrain.client.perf.LagReportPrompt;
import games.brennan.dungeontrain.client.perf.SkyLagPrompt;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.dungeontrain.worldgen.UpsideDownGravity;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * Client-side bootstrap. Registers the mod-list "settings" screen via
 * {@link IConfigScreenFactory}.
 *
 * <p>Kept separate from {@link DungeonTrain} so the dedicated server never
 * touches client-only types like {@code IConfigScreenFactory}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class DungeonTrainClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private DungeonTrainClient() {}

    @SubscribeEvent
    public static void clientSetup(FMLClientSetupEvent event) {
        // Off-thread, so the first Vista TV on screen does not pay for java.awt's start-up.
        JavaImageWarmup.start();
        // The editor's solid water is off in a test copy, which only the client state can say here.
        games.brennan.dungeontrain.editor.EditorWaterBlocks.setClientTestCheck(PortalTestSessionState::active);
        // Chat buttons that run a client action instead of a command (chat.ChatClick): nothing to
        // type, nothing for the server to see.
        LiveTakeoverOffer.registerClicks();
        AdvancementRevealClient.registerClicks();
        LiveTakeoverChat.registerClicks();
        LiveGiftClient.registerClicks();
        games.brennan.dungeontrain.client.live.LiveHonourChat.registerClicks();
        LiveChatFlip.registerClicks();
        LiveBotReport.registerClicks();
        LiveStreamerDelete.registerClicks();
        LiveReportButton.registerClicks();
        LiveOptionsCommand.registerClicks();
        LiveMicHint.registerClicks();
        LogRequestClient.registerClicks();
        LagReportPrompt.registerClicks();
        SkyLagPrompt.registerClicks();
        games.brennan.dungeontrain.client.hack.HackReportPrompt.registerClicks();
        BugResponseChatNotifier.registerClicks();
        LowMemoryNotice.registerClicks();
        FfmpegHint.registerClicks();
        KnownFeatureChatHint.registerClicks();

        // Falling blocks rise in the upside-down band on the client too (FallingBlockEntityUpsideDownMixin).
        UpsideDownGravity.setClientBand(ClientUpsideDownBand::isInBand);
        ModList.get().getModContainerById(DungeonTrain.MOD_ID).ifPresent(container ->
            container.registerExtensionPoint(
                IConfigScreenFactory.class,
                (mc, parent) -> new DungeonTrainSettingsScreen(parent)));

        // Route bug-report answers submitted from DP's on-demand survey (/bug, /feedback) into
        // the same log-collection path the death screen uses, and answer them in chat. Each is
        // guarded so one failing never stops the other.
        SurveySubmitClientHook.register((entry, score) -> {
            try {
                BugLogReporter.maybeReport(entry, score);
            } catch (Exception ex) {
                LOGGER.warn("[DungeonTrain] Bug-report log shipping failed: {}", ex.toString());
            }
            try {
                BugResponseChatNotifier.onSurveySubmit(entry, score);
            } catch (Exception ex) {
                LOGGER.warn("[DungeonTrain] Bug-report chat response failed: {}", ex.toString());
            }
            try {
                if (entry.scaleMax() >= entry.scaleMin() && SurveyRegistry.NPS_ID.equals(entry.id())) {
                    ModOfTheYearPopupHandler.onNpsAnswered(score);
                }
            } catch (Exception ex) {
                LOGGER.warn("[DungeonTrain] Recording the NPS answer failed: {}", ex.toString());
            }
            try {
                KnownFeatureNoteHandler.onAnswered(entry.id(), entry.scaleMax() >= entry.scaleMin() ? score : -1,
                        BugResponseChatNotifier.surveyComment(net.minecraft.client.Minecraft.getInstance()));
            } catch (Exception ex) {
                LOGGER.warn("[DungeonTrain] The known-feature note failed: {}", ex.toString());
            }
        });

        // "@s" in the chat box for a non-op capstone-holder: the server decides for real, this only
        // keeps the syntax highlighter from painting the selector red once the server has exposed
        // /advancement to us.
        games.brennan.dungeontrain.advancement.SelfSelectorGrant.setClientCheck(
            SelfSelectorClientCheck::serverExposedAdvancementCommand);

        // Distant Horizons draws its own LODs of the real world: it never sees the upside-down band's
        // block flip, and it never sees that a dimensional carriage is meant to be somewhere other
        // than the coordinates it is stamped at. Bind the per-frame suppression for both — behind the
        // ModList check, because DistantHorizonsSuppression is the one DT class that names DH types
        // and must not be loaded when DH isn't installed.
        if (GraphicsCapabilities.distantHorizonsActive()) {
            DistantHorizonsSuppression.register();
            // DH keeps generating LODs behind the pause menu; hold it while singleplayer is paused.
            DistantHorizonsPauseHold.register();
            // The Auto / On / Off performance setting: lowers DH on machines that cannot carry it.
            games.brennan.dungeontrain.client.dhperf.DhPerformanceController.register();
            // The sunk-zone attic filter is registered on the common side; the client supplies the
            // player's toggle and answers for client-side levels (DH on a server without DH).
            games.brennan.dungeontrain.compat.DistantHorizonsSunkAttic.setEnabled(
                () -> !games.brennan.dungeontrain.config.ClientDisplayConfig.isLoaded()
                    || games.brennan.dungeontrain.config.ClientDisplayConfig.SUNK_ATTIC_HIDE_DISTANT_HORIZONS.get());
            games.brennan.dungeontrain.compat.DistantHorizonsSunkAttic.setClientResolver(
                ClientUpsideDownBand::sunkAtticFor);
        }

        // Skybox blocks mask each variant's sky with the stencil buffer, which Minecraft's
        // main render target does not allocate by default. enqueueWork because this setup
        // event runs on a parallel mod-loading thread while enableStencil() re-creates the
        // framebuffer's attachments — GL work that must happen on the render thread.
        event.enqueueWork(SkyboxStencil::requestStencil);
        // Only the disposable camera that shot plays the print animation (Polaroid's runs off the
        // per-item cooldown). DT loads after Polaroid, so this replaces its predicate.
        event.enqueueWork(DisposableCameraClient::registerPrintingPredicate);
    }

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenuTypes.FREE_PLAY_ENDER_CHEST.get(), FreePlayEnderChestScreen::new);
        event.register(ModMenuTypes.ENGINE_BLOCK.get(), EngineScreen::new);
        event.register(ModMenuTypes.DUNGEON_CHEST.get(), games.brennan.dungeontrain.client.dungeonchest.DungeonChestScreen::new);
        event.register(ModMenuTypes.TRIBUTE_STASH.get(), games.brennan.dungeontrain.client.dungeonchest.TributeStashScreen::new);
        event.register(ModMenuTypes.DRIFT_GIFT.get(), DriftGiftScreen::new);
        event.register(PerkMenus.POCKET_BREWING.get(), games.brennan.dungeonperks.client.perks.PocketBrewingScreen::new);
        event.register(ModMenuTypes.CONSIGNMENT.get(), games.brennan.dungeontrain.client.consign.ConsignmentScreen::new);
    }
}
