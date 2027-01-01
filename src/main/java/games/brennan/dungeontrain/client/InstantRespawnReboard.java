package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.builder.BuilderWorldCheck;
import games.brennan.dungeontrain.client.live.deathrec.DeathRecorder;
import games.brennan.dungeontrain.client.respawn.NewWorldRespawnUnlock;
import games.brennan.dungeontrain.client.snapshot.RideSnapshotGallery;
import games.brennan.dungeontrain.client.tributeroom.TributeTvVisit;
import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.slf4j.Logger;

/**
 * Makes vanilla's <b>Immediate Respawn</b> game rule ({@code doImmediateRespawn})
 * mean what it should mean here: dying goes straight to what comes after the death
 * screens, with none of them shown and no button to press.
 *
 * <p><b>Where tribute rooms are</b> (perks on, not hardcore: {@link #roomFollowsDeath}) that is the
 * player's tribute room, their one chance to save any of what they had. It is the same for everyone,
 * in singleplayer, hosting, as a guest or on a server: {@link TributeTvVisit#beginFromDeath} asks the
 * server, which decides and falls back to the recap when no room can stand. What follows the room
 * (a new world, watching the party, the train) is decided as for any other visit.</p>
 *
 * <p><b>Set to New world</b> ({@link ImmediateRespawnMode}) the room is skipped: the next run in our own world,
 * a plain respawn on a shared one.</p>
 *
 * <p><b>Everywhere else</b> it is the next run. Dungeon Train already ends the run on death — {@link NarrativeDeathScreen}
 * replaces the vanilla screen and its "Board anew" control creates the next world
 * via {@link DeathScreenLayoutHandler#launchWorld}. With {@code doImmediateRespawn}
 * on, vanilla never opens a death screen at all: {@code ClientPacketListener}
 * calls {@link LocalPlayer#respawn()} directly, which on a Dungeon Train world
 * dropped the player back onto the same train in the same world — the one flow
 * that quietly opted out of run-per-world. This class closes that gap: the same
 * reboard {@code launchWorld} performs, fired automatically instead of from a
 * click.</p>
 *
 * <p><b>Abandoning a run is the exception.</b> The pause menu's "Abandon This Run"
 * ends the run by killing the player ({@code AbandonRunPacket}), but the player
 * asked for the run to end — they should get the recap and choose what happens
 * next, not be dropped into a fresh world mid-click. {@link #expectAbandonedRun()}
 * arms that case, and the resulting death opens the death screen exactly as the
 * rule-off path would.</p>
 *
 * <p>So is a new run that takes everything the player has where no room can come first (hardcore):
 * the death screen asks before it does ({@code LoseAllOnDeath}).</p>
 *
 * <p>Without a room, only our own world is intercepted. On a remote server the client cannot
 * create a world, so immediate respawn keeps its vanilla meaning there, as it does on a server
 * without Dungeon Train. (The Abandon button itself is singleplayer-only, see
 * {@code PauseMenuLayoutHandler}.)</p>
 *
 * <p>Called from {@code ClientPacketListenerInstantRespawnMixin} at the head of
 * the combat-kill handler, which runs twice per death: once on the netty thread
 * (before vanilla's re-dispatch) and once on the client thread. Only the client-
 * thread pass acts; see {@link #decide}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class InstantRespawnReboard {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * How long an armed "abandon" stays valid. The kill is server-side and lands
     * within a tick or two of the click, so this is generous; its job is to make
     * sure an abandon the server declined (the player was already dying, or the
     * packet never landed) cannot silently disarm immediate respawn for the rest
     * of the world.
     */
    private static final long ABANDON_WINDOW_MILLIS = 10_000L;

    /**
     * Set once a reboard has been scheduled and never cleared for the life of the
     * client's connection to that world — the world is being torn down, so a second
     * death packet (or a duplicate combat-kill for the same death) must not queue a
     * second {@code launchWorld}. Cleared when the next world's client player logs in
     * (see {@link #onLoggingIn}).
     */
    private static volatile boolean launchScheduled = false;

    /**
     * Wall-clock stamp of the last "Abandon This Run" click, or {@code 0} when no
     * abandon is armed. Consumed by the death it belongs to, cleared on login, and
     * expired by {@link #ABANDON_WINDOW_MILLIS}.
     */
    private static volatile long abandonRequestedAtMillis = 0L;

    /** The setting is New world, as the server last said: no tribute room first. */
    private static volatile boolean newWorldChosen = false;

    /** What {@link #interceptDeath} does with a combat-kill packet for the local player. */
    enum Outcome {
        /** Leave the packet to vanilla — it either opens the death screen or respawns in place. */
        VANILLA,
        /** Set to New world where the world is not ours to leave: vanilla respawns the player, and the server picks where. */
        RESPAWN,
        /** Immediate respawn on a DT run: reboard into a fresh world automatically. */
        NEW_WORLD,
        /** Immediate respawn where tribute rooms are: straight into the player's own, no screens between. */
        TRIBUTE_ROOM,
        /** Immediate respawn, but the player abandoned the run or would lose everything: open the death screen instead. */
        DEATH_SCREEN
    }

    private InstantRespawnReboard() {}

    /** Re-arm for the world that just loaded, so each world gets exactly one automatic reboard. */
    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        launchScheduled = false;
        abandonRequestedAtMillis = 0L;
        newWorldChosen = false;
    }

    /** The server said what the Immediate Respawn setting is ({@link ImmediateRespawnMode#eventValue}). Client thread. */
    public static void onSettingValue(float value) {
        newWorldChosen = ImmediateRespawnMode.newWorldAfter(newWorldChosen, value);
    }

    /**
     * Whether this death skips the tribute room. In a world of this player's own only once they have been in
     * it, however the setting got there; anywhere else the world's owner has decided.
     */
    private static boolean skipsRoom(Minecraft mc) {
        return newWorldChosen && (mc.getSingleplayerServer() == null || NewWorldRespawnUnlock.unlocked());
    }

    /**
     * Called from the pause menu just before {@code AbandonRunPacket} goes out: the
     * next death is a deliberate end-of-run, so it must show the death screen even
     * when immediate respawn would otherwise reboard automatically.
     */
    public static void expectAbandonedRun() {
        abandonRequestedAtMillis = System.currentTimeMillis();
    }

    /**
     * Handle a combat-kill packet for {@code deadEntityId}. Returns {@code true}
     * when Dungeon Train has taken the death over — the caller must then cancel
     * vanilla's handling (no vanilla death screen, no respawn packet).
     *
     * @param deathMessage the packet's death message, used verbatim when this opens
     *                     the death screen so the title reads the same as vanilla's
     *                     own rule-off path.
     */
    public static boolean interceptDeath(int deadEntityId, Component deathMessage) {
        Minecraft mc = Minecraft.getInstance();
        boolean clientThread = mc.isSameThread();
        // The level lookup below is only safe on the client thread, so the netty
        // pass is answered before it — the same answer decide() gives.
        if (!clientThread) return false;

        LocalPlayer player = mc.player;
        boolean localPlayerDied = player != null
                && mc.level != null
                && mc.level.getEntity(deadEntityId) == player;
        Outcome outcome = decide(
                clientThread,
                localPlayerDied,
                player != null && player.shouldShowDeathScreen(),
                DeathScreenLayoutHandler.ownsWorld(),
                launchScheduled,
                abandonArmed(),
                localPlayerDied && skipsRoom(mc),
                roomFollowsDeath(mc),
                losesAll(mc));

        switch (outcome) {
            case TRIBUTE_ROOM -> {
                LOGGER.info("InstantRespawnReboard: doImmediateRespawn is on — straight to the tribute room");
                // Inline, not deferred: with the rule on, vanilla respawns a dead player the moment any
                // screen closes to nothing, so the cover has to be up before anything else can run.
                TributeTvVisit.beginFromDeath();
                return true;
            }
            case DEATH_SCREEN -> {
                abandonRequestedAtMillis = 0L;
                LOGGER.info("InstantRespawnReboard: the run was abandoned or a new one takes everything — showing the death screen instead of reboarding");
                boolean hardcore = mc.level != null && mc.level.getLevelData().isHardcore();
                // Deferred like the reboard below: this runs inside the packet
                // handler, and DeathScreenLayoutHandler swaps the screen as it opens.
                mc.execute(() -> mc.setScreen(new DeathScreen(deathMessage, hardcore)));
                return true;
            }
            case RESPAWN -> {
                LOGGER.info("InstantRespawnReboard: set to New world on a shared world — respawning without the tribute room");
                endRunWithoutScreens();
                // The next life starts here, in the same session: nothing later lets go of this one's video and photos.
                DeathRecorder.finish();
                RideSnapshotGallery.unfreeze();
                return false;
            }
            case NEW_WORLD -> {
                launchScheduled = true;
                endRunWithoutScreens();
                LOGGER.info("InstantRespawnReboard: doImmediateRespawn is on — reboarding into a fresh world");
                // Deferred to the next client-loop task drain rather than run inline: the
                // reboard tears down the integrated server and the connection this packet
                // is still being dispatched on.
                mc.execute(() -> DeathScreenLayoutHandler.launchWorld(
                        mc.screen != null ? mc.screen : new TitleScreen(),
                        false,
                        // Same Shift contract as the death screen's reboard chip: held
                        // preserves the current game mode, otherwise the next run is survival.
                        !Screen.hasShiftDown(),
                        // Never ask here. Vanilla's death screen is suppressed on this path, so there is
                        // no menu to return to if the player dismisses a prompt, and launchScheduled above
                        // is already set — a dismissal would strand them dead with no way to reboard. The
                        // last answer is reused instead.
                        false));
                return true;
            }
            case VANILLA -> {
                return false;
            }
        }
        return false;
    }

    /** What the death screens do for the death itself, when none of them will open. */
    private static void endRunWithoutScreens() {
        // A running cutscene would refuse the leaving message as it refuses every screen.
        TributeTvVisit.stopIntroCutscene();
        NarrativeDeathScreen.noteDeathWithoutScreens();
    }

    /** Whether this death leads to a tribute room, as far as this client can tell. The server has the last word. */
    private static boolean roomFollowsDeath(Minecraft mc) {
        return mc.level != null && roomFollowsDeath(
                DeathScreenLayoutHandler.dungeonTrainWorld(),
                PerksGate.isOnClient(),
                mc.level.getLevelData().isHardcore(),
                BuilderWorldCheck.isBuilderWorld());
    }

    /** The pure rule: tribute rooms come with perks, never in hardcore, and a build sandbox has no run to end. */
    static boolean roomFollowsDeath(boolean dungeonTrainWorld, boolean perksOn, boolean hardcore, boolean builderWorld) {
        return dungeonTrainWorld && perksOn && !hardcore && !builderWorld;
    }

    /**
     * Whether a new run would take the player's things ({@code LoseAllOnDeath}). Then, with no tribute room
     * to go to first, the death screen must come, rule or no rule: it asks before they are gone.
     */
    private static boolean losesAll(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return false;
        var owner = server.getPlayerList().getPlayer(mc.player.getUUID());
        return owner != null && games.brennan.dungeontrain.player.LoseAllOnDeath.applies(owner);
    }

    /** True when an "Abandon This Run" click is armed and still inside its window. */
    private static boolean abandonArmed() {
        long stamp = abandonRequestedAtMillis;
        return stamp != 0L && System.currentTimeMillis() - stamp <= ABANDON_WINDOW_MILLIS;
    }

    /**
     * Pure decision behind {@link #interceptDeath}, split out so it can be tested
     * without a client.
     *
     * @param clientThread     the packet handler is on the client thread. The netty-thread
     *                         pass must decline: vanilla re-dispatches the same packet to
     *                         the client thread, and acting on the first pass would both
     *                         touch the level off-thread and double-fire.
     * @param localPlayerDied  the dead entity is this client's player, not another player
     *                         visible on a LAN world.
     * @param showDeathScreen  {@code Player.shouldShowDeathScreen()} — the client's mirror
     *                         of {@code doImmediateRespawn} (false when the rule is on).
     *                         With a death screen coming, vanilla opens it and the narrative
     *                         screen handles the run end as usual.
     * @param singleplayer     an integrated server is running, so a next world can be created.
     * @param launchScheduled  a reboard is already queued for this death.
     * @param abandoned        this death is the pause menu's "Abandon This Run": the player gets the recap.
     * @param skipsRoom        the setting is New world: no room, and nothing is asked first. Where the world is
     *                         not ours to leave that is a plain respawn.
     * @param roomFollowsDeath a tribute room comes after this death ({@link #roomFollowsDeath}), whoever owns
     *                         the world.
     * @param losesAll         a new run takes everything, so the recap comes before an automatic reboard.
     */
    static Outcome decide(
            boolean clientThread,
            boolean localPlayerDied,
            boolean showDeathScreen,
            boolean singleplayer,
            boolean launchScheduled,
            boolean abandoned,
            boolean skipsRoom,
            boolean roomFollowsDeath,
            boolean losesAll
    ) {
        if (!clientThread || !localPlayerDied) return Outcome.VANILLA;
        if (showDeathScreen) return Outcome.VANILLA;
        if (abandoned) return Outcome.DEATH_SCREEN;
        if (skipsRoom) {
            if (!singleplayer) return Outcome.RESPAWN;
            return launchScheduled ? Outcome.VANILLA : Outcome.NEW_WORLD;
        }
        if (roomFollowsDeath) return Outcome.TRIBUTE_ROOM;
        if (losesAll) return Outcome.DEATH_SCREEN;
        if (singleplayer && !launchScheduled) return Outcome.NEW_WORLD;
        return Outcome.VANILLA;
    }
}
