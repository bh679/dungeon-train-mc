package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.menu.AbandonConfirmScreen;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import games.brennan.dungeontrain.net.DifficultyConfirmResponsePacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.world.Difficulty;

/**
 * Client side of a difficulty change. The server holds the change and asks ({@code
 * DifficultyChangeConfirmEvents}); this opens the prompt over whatever screen the player was on
 * (normally the Options screen), remembering it so cancelling puts them back where they were — and
 * carries out the player's answer.
 *
 * <p>In a singleplayer run the prompt offers two ways forward, because a run <em>is</em> a world:</p>
 * <ul>
 *   <li><b>Save for next run</b> — {@link #saveForNextRun}: remember the difficulty locally
 *       ({@link ClientDisplayConfig#setNewRunDifficulty}); this run carries on unchanged and the next
 *       world starts on it.</li>
 *   <li><b>Abandon this run</b> — {@link #abandonFor}: remember it and abandon the run exactly as the
 *       pause menu does; the next run, boarded from there as ever, starts on it.</li>
 * </ul>
 * <p>Both decline the held change on the server: the current world's difficulty never moves, so the
 * dying run's stats, advancements and gear stay on the difficulty it was played on. On a dedicated
 * server {@link #queueForRestart} asks the server to take it at its next restart; only the Train Editor,
 * which is not a run, still commits a change in place ({@link #applyNow}).</p>
 *
 * <p>No opt-out: unlike the Free Play prompt this one is rare, and gets the player's run wrong if they
 * misclick.</p>
 */
public final class DifficultyChangeConfirmClient {

    private DifficultyChangeConfirmClient() {}

    public static void onShow(Difficulty from, Difficulty to, boolean targetEmpty, boolean isolated) {
        Minecraft mc = Minecraft.getInstance();
        Screen current = mc.screen;
        // Cycling the Difficulty button twice sends two changes: keep the screen the player actually
        // came from rather than stacking prompts on top of each other.
        Screen parent = current instanceof DifficultyChangeConfirmScreen confirm ? confirm.parent() : current;
        mc.setScreen(new DifficultyChangeConfirmScreen(parent, from, to, targetEmpty, isolated,
                isRunWorld(), mc.hasSingleplayerServer()));
    }

    /**
     * True in a singleplayer Dungeon Train run — the one place "abandon this run" means
     * something: the client can create the next world, and the world is a run (not the Train Editor).
     */
    public static boolean isRunWorld() {
        Minecraft mc = Minecraft.getInstance();
        return mc.hasSingleplayerServer() && mc.level != null && !EditorWorldLayout.isEditorWorld(mc.level);
    }

    /**
     * The Options &gt; Dungeon Train &gt; General Difficulty row changed. Out of a world, or on a remote
     * server, that is only the remembered new-run difficulty. In a singleplayer world on another
     * difficulty it asks the server to change, so the same prompt (with the server's knowledge of the
     * loadout locker) decides what happens to this run; the row only moves once the player answers.
     *
     * @return true when the change went to the server's prompt — the caller must re-read the row
     *         when it is shown again, since the answer (or Cancel) decides what it should say
     */
    public static boolean onOptionsRowChanged(Difficulty to) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer() && mc.level != null && mc.getConnection() != null
                && mc.level.getDifficulty() != to && !mc.level.getLevelData().isHardcore()) {
            mc.getConnection().send(new ServerboundChangeDifficultyPacket(to));
            return true;
        }
        ClientDisplayConfig.setNewRunDifficulty(to);
        return false;
    }

    /** "Save for next run": nothing changes now; the next world starts on {@code to}. */
    static void saveForNextRun(Difficulty to) {
        DungeonTrainNet.sendToServer(new DifficultyConfirmResponsePacket(false));
        ClientDisplayConfig.setNewRunDifficulty(to);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.translatable(
                    "chat.dungeontrain.difficulty_next_run", to.getDisplayName()).withStyle(ChatFormatting.YELLOW), false);
        }
    }

    /**
     * "Abandon this run": the pause menu's own abandon, confirmation and all, with {@code to} remembered for
     * the run after. The held change is declined, so this run ends on the difficulty it was played on.
     * Staying aboard is a Cancel: back to where the difficulty prompt opened, change dropped.
     */
    static void abandonFor(Difficulty to, DifficultyChangeConfirmScreen prompt) {
        Minecraft.getInstance().setScreen(new AbandonConfirmScreen(prompt.parent(), () -> {
            DungeonTrainNet.sendToServer(new DifficultyConfirmResponsePacket(false));
            ClientDisplayConfig.setNewRunDifficulty(to);
            PauseMenuLayoutHandler.abandonRun();
        }, () -> {
            cancel();
            prompt.resyncVanillaButton();
        }));
    }

    /**
     * "Change at next restart" (dedicated server): the server writes it into {@code server.properties};
     * this run carries on as it is. The local new-run difficulty is a singleplayer setting, left alone.
     */
    static void queueForRestart() {
        DungeonTrainNet.sendToServer(new DifficultyConfirmResponsePacket(true));
    }

    /** "Change difficulty": commit the held change in this world (the Train Editor only). */
    static void applyNow(Difficulty to) {
        DungeonTrainNet.sendToServer(new DifficultyConfirmResponsePacket(true));
        ClientDisplayConfig.setNewRunDifficulty(to);
    }

    /** Backed out: the held change is dropped and nothing is remembered. */
    static void cancel() {
        DungeonTrainNet.sendToServer(new DifficultyConfirmResponsePacket(false));
    }
}
