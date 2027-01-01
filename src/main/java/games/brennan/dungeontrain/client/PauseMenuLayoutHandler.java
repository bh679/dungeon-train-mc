package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.party.CloseWorldWarning;
import games.brennan.dungeontrain.client.builder.BuilderProfileScreen;
import games.brennan.dungeontrain.client.builder.BuilderWorldCheck;
import games.brennan.dungeontrain.client.crash.CrashRunTracker;
import games.brennan.dungeontrain.client.menu.AbandonConfirmScreen;
import games.brennan.dungeontrain.client.analytics.UiAnalytics;
import games.brennan.dungeontrain.client.shaders.ShaderMenuScreen;
import games.brennan.dungeontrain.client.tributeroom.TributeTvVisit;
import games.brennan.dungeonperks.client.perks.draw.DarkTintedButton;
import games.brennan.dungeontrain.client.menu.PauseMenuActionButton;
import games.brennan.dungeontrain.client.version.VersionCheckState;
import games.brennan.dungeontrain.client.version.VersionStatusButton;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import games.brennan.dungeontrain.net.AbandonRunPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

/**
 * Reframes the singleplayer pause menu around Dungeon Train's roguelike loop:
 * the vanilla <b>Save and Quit to Title</b> slot ({@code menu.returnToMenu})
 * becomes a single <b>red "Abandon This Run"</b> button that ends the current
 * run, with the normal exits tucked behind Shift.
 *
 * <ul>
 *   <li><b>Default:</b> red "Abandon This Run" → an {@link AbandonConfirmScreen} that says
 *       outright that abandoning kills you; confirming closes the menu (unpausing the
 *       integrated server) and sends {@link AbandonRunPacket}, which kills the
 *       player server-side → the narrative death screen (same flow as a normal
 *       death).</li>
 *   <li><b>Shift held:</b> the red button is replaced in-place by two muted
 *       buttons — <b>Exit to Title</b> (grey → {@link DeathScreenLayoutHandler#goToTitleScreen()})
 *       and <b>Quit Game</b> (dark grey → {@link DeathScreenLayoutHandler#quitToDesktop()}).</li>
 * </ul>
 *
 * <p>This handler lays the three buttons over the original slot, hides the
 * vanilla button, and — because {@code AbstractWidget.render} is {@code final} —
 * drives the Shift swap from a {@code ScreenEvent.Render.Pre} pass that toggles
 * each {@link PauseMenuActionButton}'s {@code visible} flag every frame.</p>
 *
 * <p>Also mirrors the title screen's top-left {@link VersionStatusButton}
 * (version label + release-check status) onto the pause menu, for both
 * singleplayer and multiplayer, skipping the widgetless F3+Esc pause.</p>
 *
 * <p>A creative player also gets a <b>My Builds</b> row immediately above that slot — the
 * relay profile of everything they have authored and uploaded, from the Train Editor or the
 * Train Builder. See {@link #addMyBuildsRow}. It is the same button the Train Builder's own
 * pause menu carries; this is what makes it reachable from an ordinary world, where the
 * editor's sky plots live and the only other way in is the worldspace editor menu (which
 * needs you to be standing in a plot).</p>
 *
 * <p>The Abandon-run reshuffle is gated to singleplayer <em>run</em> worlds (integrated server
 * present). Multiplayer keeps the vanilla "Disconnect" button as the un-Shifted face of that slot
 * and gets the same Exit | Quit pair behind Shift (see {@link #layoutMultiplayer}); it has no My
 * Builds row, since that hangs off the slot this handler takes over. The Train Builder and Train
 * Editor worlds keep vanilla Save and Quit too: there is no run in either to abandon (see
 * {@link #layoutEditorWorld}). If the slot's vanilla button can't be located
 * (a third-party mod rewrote the menu) the menu is left untouched, mirroring
 * {@link TitleScreenLayoutHandler}'s defensive stance.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PauseMenuLayoutHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Vanilla singleplayer "Save and Quit to Title" button. */
    private static final Component RETURN_TO_MENU_KEY = Component.translatable("menu.returnToMenu");
    /** Vanilla multiplayer "Disconnect" button — the same slot, on a remote server. */
    private static final Component DISCONNECT_KEY = Component.translatable("menu.disconnect");

    private static final Component ABANDON_LABEL = Component.translatable("gui.dungeontrain.abandon_run");
    private static final Component EXIT_LABEL = Component.translatable("gui.dungeontrain.exit_to_title");
    private static final Component QUIT_LABEL = Component.translatable("menu.quit");
    /** The same key the Train Builder's own pause menu uses — one name for one screen. */
    private static final Component MY_BUILDS_LABEL = Component.translatable("gui.dungeontrain.builder.profile");
    /** Salvage sessions only — see {@link #addFreshRunRow}. */
    /** A tribute room visit's face of the exit slot, in place of Abandon — see {@link #layoutTributeVisit}. */
    /** The run-start button's own word, shared with the title screen's New World row. */
    private static final Component REBOARD_LABEL = Component.translatable("gui.dungeontrain.new_world.reboard");
    private static final Component MAIN_MENU_LABEL = Component.translatable("gui.dungeontrain.tribute_room.main_menu");
    private static final Component FRESH_RUN_LABEL = Component.translatable("gui.dungeontrain.crash_recovery.fresh_run");

    private static final Component PERKS_LABEL = Component.translatable("gui.dungeontrain.perks.title");
    /** Perks is tinted blue so it stands out from the grey mod rows (same blue as other blue buttons). */
    private static final float PERKS_TINT_R = 0.45F;
    private static final float PERKS_TINT_G = 0.60F;
    private static final float PERKS_TINT_B = 1.25F;
    private static final Component MODS_KEY = Component.translatable("fml.menu.mods");
    private static final Component SHADERS_LABEL = Component.translatable("gui.dungeontrain.shaders.button");

    private static final int GAP = 4;

    private PauseMenuLayoutHandler() {}

    @SubscribeEvent
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pauseScreen)) {
            return;
        }

        // Same combined version label + release-check widget the title screen
        // carries, in the same top-left spot. Skipped for the invisible
        // F3+Esc pause (no menu shown) and independent of the singleplayer
        // gate below so multiplayer players still see the version line.
        if (pauseScreen.showsPauseMenu()) {
            VersionCheckState.ensureChecked();
            event.addListener(new VersionStatusButton(4, 4));
        }

        // Shaders beside Mods, the same pairing the title screen makes: both answer "what else is
        // installed". Done before the singleplayer gate below so it is there in multiplayer too —
        // a shader pack is a client-side choice and has nothing to do with whose world this is.
        if (pauseScreen.showsPauseMenu()) {
            addShadersBesideMods(event);
        }

        if (!Minecraft.getInstance().hasSingleplayerServer()) {
            if (pauseScreen.showsPauseMenu()) {
                layoutMultiplayer(event);
            }
            return;
        }
        // Train Builder worlds keep vanilla's Save-and-Quit slot untouched: there is no run to
        // abandon, and "Save and Quit to Title" is exactly what you want when you're done
        // building. Leaving the takeover out entirely (rather than just hiding the red button)
        // avoids an empty slot that only fills in when Shift is held.
        if (BuilderWorldCheck.isBuilderWorld()) {
            return;
        }

        Button returnToMenu = findButton(event, RETURN_TO_MENU_KEY);
        if (returnToMenu == null) {
            LOGGER.warn("PauseMenuLayout: could not locate Save-and-Quit button ({}); leaving menu untouched.",
                    RETURN_TO_MENU_KEY.getString());
            return;
        }

        int slotX = returnToMenu.getX();
        int slotY = returnToMenu.getY();
        int slotW = returnToMenu.getWidth();
        int slotH = returnToMenu.getHeight();

        // The Train Editor's void world is an authoring sandbox like the builder's: nothing to
        // abandon, and "abandoning" would kill the author and narrate a death. Unlike the builder
        // it has no pause menu of its own, so vanilla Save and Quit stands in for the red button
        // and the rest of the layout — My Builds above, Exit | Quit behind Shift — is kept.
        if (EditorWorldLayout.isEditorWorld(Minecraft.getInstance().level)) {
            layoutEditorWorld(event, returnToMenu, slotX, slotY, slotW, slotH);
            return;
        }

        // Neutralise the vanilla button but leave it in the listener list (harmless).
        returnToMenu.visible = false;
        returnToMenu.active = false;

        // Perks: the constellation, first of the things you can do from here (also on P).
        if (showPerksRow()) {
            addPerksRow(event, slotX, slotY, slotW, slotH);
            slotY += slotH + GAP;
        }

        // My Builds, for a creative player — see addMyBuildsRow. It takes the Save-and-Quit slot and
        // pushes the exits down a row, which puts it last among the things you can *do* and first
        // above the ways out: the same place it sits in the Train Builder's own pause menu.
        if (addMyBuildsRow(event, slotX, slotY, slotW, slotH)) {
            slotY += slotH + GAP;
        }

        // Start a Fresh Run, for a salvage session — see addFreshRunRow. Same treatment: it takes
        // the slot and pushes the exits down a row.
        if (addFreshRunRow(event, slotX, slotY, slotW, slotH)) {
            slotY += slotH + GAP;
        }

        // Keep the hidden vanilla button on the exit slot: Replay Mod hangs its Pause / Stop Recording
        // row off this button's live position, so left behind it puts that row on top of ours.
        returnToMenu.setY(slotY);

        // In the tribute room after a death the run is already over: nothing to abandon.
        if (TributeTvVisit.isActive()) {
            layoutTributeVisit(event, slotX, slotY, slotW, slotH);
            return;
        }

        // Red "Abandon This Run" — full slot, shown when Shift is NOT held.
        PauseMenuActionButton abandon = new PauseMenuActionButton(
                slotX, slotY, slotW, slotH, ABANDON_LABEL,
                1.0F, 0.30F, 0.30F, false,
                b -> confirmAbandonRun(event.getScreen()));
        event.addListener(abandon);

        addShiftExitPair(event, slotX, slotY, slotW, slotH);
        applyShiftVisibility(abandon);
    }

    /**
     * Tribute room layout: the player is already dead for the run, so in place of the red Abandon
     * the slot splits into a green <b>Reboard</b> ({@link TributeTvVisit#reboard}, what walking out
     * through a tube does) and a grey <b>Main Menu</b>. Main Menu and the Shift pair save the room
     * and close the world as a finished run ({@link TributeTvVisit#leave}), so the run cannot be
     * reopened and played on, which a plain save and quit would allow.
     */
    private static void layoutTributeVisit(ScreenEvent.Init.Post event, int slotX, int slotY, int slotW, int slotH) {
        int halfW = (slotW - GAP) / 2;
        PauseMenuActionButton reboard = new PauseMenuActionButton(
                slotX, slotY, halfW, slotH, REBOARD_LABEL,
                0.30F, 1.0F, 0.30F, false,
                b -> TributeTvVisit.reboard());
        event.addListener(reboard);
        PauseMenuActionButton mainMenu = new PauseMenuActionButton(
                slotX + halfW + GAP, slotY, slotW - halfW - GAP, slotH, MAIN_MENU_LABEL,
                1.0F, 1.0F, 1.0F, false,
                b -> TributeTvVisit.leave(false));
        event.addListener(mainMenu);
        addShiftExitPair(event, slotX, slotY, slotW, slotH,
                () -> TributeTvVisit.leave(false), () -> TributeTvVisit.leave(true));
        applyShiftVisibility(reboard, mainMenu);
    }

    /**
     * Editor-world layout: vanilla <b>Save and Quit to Title</b> takes the red button's place —
     * shown when Shift is NOT held, swapped for the same Exit | Quit pair when it is (see
     * {@link #onScreenRenderPre}) — with the <b>My Builds</b> row slotted in above it, pushing
     * the vanilla button down one row. My Builds needs a creative player, which in the editor world
     * they always are.
     */
    private static void layoutEditorWorld(ScreenEvent.Init.Post event, Button returnToMenu,
                                          int slotX, int slotY, int slotW, int slotH) {
        if (addMyBuildsRow(event, slotX, slotY, slotW, slotH)) {
            slotY += slotH + GAP;
            returnToMenu.setY(slotY);
        }
        addShiftExitPair(event, slotX, slotY, slotW, slotH);
        returnToMenu.visible = !Screen.hasShiftDown();
    }

    /**
     * Multiplayer layout: vanilla <b>Disconnect</b> keeps its slot and stays the un-Shifted face of
     * it — there is no run to abandon from the client, and Disconnect (back to the server list) is
     * what you want by default — with the same Exit | Quit pair swapped in while Shift is held (see
     * {@link #onScreenRenderPre}). Exit to Title goes straight to the title screen rather than the
     * server list; Quit Game leaves the server and closes Minecraft.
     */
    private static void layoutMultiplayer(ScreenEvent.Init.Post event) {
        Button disconnect = findButton(event, DISCONNECT_KEY);
        if (disconnect == null) {
            LOGGER.warn("PauseMenuLayout: could not locate Disconnect button ({}); leaving menu untouched.",
                    DISCONNECT_KEY.getString());
            return;
        }
        // Perks takes the Disconnect slot and pushes Disconnect (and the Shift pair) down a row.
        if (showPerksRow()) {
            addPerksRow(event, disconnect.getX(), disconnect.getY(), disconnect.getWidth(), disconnect.getHeight());
            disconnect.setY(disconnect.getY() + disconnect.getHeight() + GAP);
        }
        addShiftExitPair(event, disconnect.getX(), disconnect.getY(),
                disconnect.getWidth(), disconnect.getHeight());
        disconnect.visible = !Screen.hasShiftDown();
    }

    /**
     * The Perks row waits for the player's first unlock: until then the constellation is empty, and
     * their first look at it is the guided one on death. The P key still opens it.
     */
    private static boolean showPerksRow() {
        return games.brennan.dungeonperks.perks.PerksGate.isOnClient()
            && !games.brennan.dungeonperks.client.perks.PerkMenuSnapshot.current().unlocks().isEmpty();
    }

    /** The perks constellation ({@link games.brennan.dungeonperks.client.perks.PerksScreen}), a full-slot row. */
    private static void addPerksRow(ScreenEvent.Init.Post event, int slotX, int slotY, int slotW, int slotH) {
        event.addListener(new DarkTintedButton(slotX, slotY, slotW, slotH, PERKS_LABEL,
                b -> games.brennan.dungeonperks.client.perks.PerksScreen.open(false),
                PERKS_TINT_R, PERKS_TINT_G, PERKS_TINT_B));
    }

    /** Shift-revealed pair, splitting the slot: Exit to Title (grey) | Quit Game (dark grey). */
    private static void addShiftExitPair(ScreenEvent.Init.Post event,
                                         int slotX, int slotY, int slotW, int slotH) {
        addShiftExitPair(event, slotX, slotY, slotW, slotH,
                () -> CloseWorldWarning.confirmThen(event.getScreen(), DeathScreenLayoutHandler::goToTitleScreen),
                () -> CloseWorldWarning.confirmThen(event.getScreen(), DeathScreenLayoutHandler::quitToDesktop));
    }

    private static void addShiftExitPair(ScreenEvent.Init.Post event, int slotX, int slotY, int slotW, int slotH,
                                         Runnable exitToTitle, Runnable quit) {
        int halfW = (slotW - GAP) / 2;
        PauseMenuActionButton exitTitle = new PauseMenuActionButton(
                slotX, slotY, halfW, slotH, EXIT_LABEL,
                1.0F, 1.0F, 1.0F, true,
                b -> exitToTitle.run());
        event.addListener(exitTitle);

        PauseMenuActionButton quitGame = new PauseMenuActionButton(
                slotX + halfW + GAP, slotY, slotW - halfW - GAP, slotH, QUIT_LABEL,
                0.50F, 0.50F, 0.50F, true,
                b -> quit.run());
        event.addListener(quitGame);
        applyShiftVisibility(exitTitle, quitGame);
    }

    /**
     * Add the <b>My Builds</b> row, or don't — the caller shifts the exits down only when it lands.
     *
     * <p>Shown to a <b>creative</b> player and nobody else. What the screen lists is the templates
     * you have authored and uploaded, from the Train Editor or the Train Builder, and both of those
     * are creative-mode tools; a survival run has nothing to put in it. Read fresh on every init,
     * which is every press of ESC, so switching game mode is reflected the next time the menu opens.
     *
     * <p>Builder worlds never reach here (the caller returns early for them) — they have this button
     * already, in a pause menu of their own.
     *
     * @return true when the row was added and the slot below it is now spoken for
     */
    private static boolean addMyBuildsRow(ScreenEvent.Init.Post event, int x, int y, int width, int height) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !player.isCreative()) {
            return false;
        }
        Screen screen = event.getScreen();
        event.addListener(new DarkTintedButton(x, y, width, height, MY_BUILDS_LABEL,
                b -> Minecraft.getInstance().setScreen(new BuilderProfileScreen(screen))));
        return true;
    }

    /**
     * Add the <b>Start a Fresh Run</b> row, or don't — only during a salvage session, i.e. a world
     * the player reopened through the crash-recovery offer to empty into the Ender Chest.
     *
     * <p>It goes straight to {@link DeathScreenLayoutHandler#launchWorld} rather than through the
     * red Abandon button: that one ends the run by killing the player server-side and narrating the
     * death, and on a save that was written mid-crash the kill-then-death-screen path is the
     * fragile one. There is no run result here worth recording anyway — the run ended when the
     * game did. Leaving the world forgets the crash record; until then backing out keeps the session.
     *
     * @return true when the row was added and the slot below it is now spoken for
     */
    private static boolean addFreshRunRow(ScreenEvent.Init.Post event, int x, int y, int width, int height) {
        // Not while other players are on the world: a fresh run would close it under them.
        if (!CrashRunTracker.isSalvageSession() || !DeathScreenLayoutHandler.ownsWorld()) {
            return false;
        }
        Screen screen = event.getScreen();
        event.addListener(new DarkTintedButton(x, y, width, height, FRESH_RUN_LABEL, b -> {
            LOGGER.info("PauseMenuLayout: fresh run asked for from the salvage session.");
            CloseWorldWarning.confirmThen(screen, () -> games.brennan.dungeontrain.client.menu.NewRunWarning.confirmThen(screen,
                    () -> DeathScreenLayoutHandler.launchWorld(screen, false)));
        }));
        return true;
    }

    /**
     * Toggle each {@link PauseMenuActionButton}'s visibility against the live
     * Shift state every frame, before the screen paints. {@code visible} gates
     * both rendering and click handling, so the Abandon button and the
     * Exit/Quit pair swap cleanly as Shift is pressed and released.
     */
    @SubscribeEvent
    public static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof PauseScreen screen)) {
            return;
        }
        Component vanillaFace = vanillaSlotFace();
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof PauseMenuActionButton button) {
                applyShiftVisibility(button);
            } else if (vanillaFace != null && listener instanceof Button button
                    && vanillaFace.equals(button.getMessage())) {
                // Where a vanilla button is the un-Shifted face of the exit slot it follows the
                // same swap as the pair it shares the slot with.
                button.visible = !Screen.hasShiftDown();
            }
        }
    }

    /**
     * The vanilla button that fronts the exit slot when Shift is not held: Save and Quit in the
     * Train Editor world, Disconnect on a remote server, and none elsewhere (the red Abandon button
     * fronts it, and that is a {@link PauseMenuActionButton} with its own Shift flag).
     */
    private static Component vanillaSlotFace() {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.hasSingleplayerServer()) {
            return DISCONNECT_KEY;
        }
        return EditorWorldLayout.isEditorWorld(mc.level) ? RETURN_TO_MENU_KEY : null;
    }

    private static void applyShiftVisibility(PauseMenuActionButton... buttons) {
        boolean shift = Screen.hasShiftDown();
        for (PauseMenuActionButton button : buttons) {
            button.visible = shift == button.visibleWhenShift();
        }
    }

    /**
     * Ask first. The button says "abandon"; what it does is kill you, and a misclick on the pause
     * menu should not be able to end a run silently. {@link AbandonConfirmScreen} says the quiet
     * part — you will die — and only then runs {@link #abandonRun()}.
     *
     * @param pauseScreen where cancelling goes back to
     */
    private static void confirmAbandonRun(Screen pauseScreen) {
        Minecraft.getInstance().setScreen(
                new AbandonConfirmScreen(pauseScreen, PauseMenuLayoutHandler::abandonRun));
    }

    /**
     * Close the pause screen first — in singleplayer that unpauses the integrated
     * server so it can process the kill — then ask the server to end the run.
     *
     * <p>The coming death is flagged as an abandon first: with the
     * {@code doImmediateRespawn} game rule on, {@link InstantRespawnReboard} would
     * otherwise reboard straight into a fresh world, and a player who deliberately
     * ended the run should see the recap and pick what happens next.</p>
     */
    static void abandonRun() {
        InstantRespawnReboard.expectAbandonedRun();
        Minecraft.getInstance().setScreen(null);
        DungeonTrainNet.sendToServer(new AbandonRunPacket());
    }

    /**
     * Halve the Mods button's slot and put Shaders in the other half.
     *
     * <p>Splitting the slot rather than inserting a row means this does not need to know what else
     * shares that row or how the rest of the pause menu is laid out — including if another mod has
     * already rearranged it. If Mods is not there at all, nothing is added: an orphan Shaders button
     * floating where a row used to be is worse than no button.</p>
     */
    private static void addShadersBesideMods(ScreenEvent.Init.Post event) {
        Button mods = findButton(event, MODS_KEY);
        if (mods == null) {
            LOGGER.warn("PauseMenuLayout: could not locate the Mods button; skipping Shaders.");
            return;
        }
        int halfW = (mods.getWidth() - GAP) / 2;
        int shadersX = mods.getX() + halfW + GAP;
        mods.setWidth(halfW);
        event.addListener(new DarkTintedButton(shadersX, mods.getY(), halfW, mods.getHeight(),
                SHADERS_LABEL, b -> {
                    UiAnalytics.click(UiAnalytics.SURFACE_PAUSE_MENU, UiAnalytics.TARGET_SHADERS);
                    Minecraft.getInstance().setScreen(new ShaderMenuScreen(event.getScreen()));
                }));
    }

    private static Button findButton(ScreenEvent.Init.Post event, Component message) {
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof Button button && message.equals(button.getMessage())) {
                return button;
            }
        }
        return null;
    }
}
