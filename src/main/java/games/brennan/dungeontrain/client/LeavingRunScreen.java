package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The message a player sees from the moment they leave a run ("Board anew", "Main Menu", a nap's
 * farewell) until the world is gone. It looks like the {@link GenericMessageScreen} vanilla's
 * disconnect shows, and exists so that message is on screen <em>before</em> the leave's work starts.
 *
 * <p>Leaving needs the server thread three times first (carried game rules, the no-save flag, the
 * Sable train drain; see {@link DeathScreenLayoutHandler}). Those used to be waited for on the render
 * thread, which froze the death screen with its button pressed for a second or more. This screen
 * keeps drawing instead and looks at {@code serverWork} once a tick. When it is done, or
 * {@link #WAIT_CAP_MILLIS} has passed, {@code finish} runs once, as its own client task: it
 * disconnects, which must not happen from inside a screen's tick.</p>
 *
 * <p>What still runs on the render thread after that is vanilla's disconnect and whatever other mods
 * hang on it; this screen is what is frozen on screen meanwhile, not the death screen.</p>
 */
public final class LeavingRunScreen extends GenericMessageScreen {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * How long the server's part may take before the leave goes ahead without it. Each of the three
     * steps had a 10 s wait of its own; every one of them is best-effort, and the server's own
     * stopping listener drains the train again.
     */
    static final long WAIT_CAP_MILLIS = 15_000;

    private final CompletableFuture<?> serverWork;
    private final Runnable finish;
    private final boolean black;
    private final long openedAt = System.currentTimeMillis();
    private boolean finished;

    private LeavingRunScreen(Component message, CompletableFuture<?> serverWork, Runnable finish, boolean black) {
        super(message);
        this.serverWork = serverWork;
        this.finish = finish;
        this.black = black;
    }

    /**
     * Show the leaving message and run {@code finish} once {@code serverWork} completes.
     *
     * @param black keep a black screen with no text (the tribute room leaves from black)
     */
    public static void open(Component message, CompletableFuture<?> serverWork, Runnable finish, boolean black) {
        Minecraft.getInstance().setScreen(new LeavingRunScreen(message, serverWork, finish, black));
    }

    @Override
    public void tick() {
        super.tick();
        if (finished) return;
        boolean timedOut = System.currentTimeMillis() - openedAt >= WAIT_CAP_MILLIS;
        if (!serverWork.isDone() && !timedOut) return;
        if (timedOut && !serverWork.isDone()) {
            LOGGER.warn("LeavingRun: the server's part did not finish in {} ms; leaving without it", WAIT_CAP_MILLIS);
        }
        finishOnce();
    }

    /**
     * Something else took the screen before the leave went ahead (a joining screen closing itself, a
     * mod's popup). The leave is already under way on the server (trains deleted, perhaps the no-save
     * flag set), so it must still finish, and still only after the server's part: the drain has to
     * land before the disconnect. With no screen left to poll from, the future itself calls back.
     */
    @Override
    public void removed() {
        super.removed();
        if (finished) return;
        finished = true;
        long left = Math.max(0, WAIT_CAP_MILLIS - (System.currentTimeMillis() - openedAt));
        LOGGER.info("LeavingRun: the leaving screen was replaced before the leave went ahead; finishing it off-screen");
        serverWork.copy().orTimeout(left, TimeUnit.MILLISECONDS)
                .whenComplete((done, failed) -> Minecraft.getInstance().tell(finish));
    }

    private void finishOnce() {
        finished = true;
        // tell(), not execute(): execute() runs at once on this thread, inside this tick.
        Minecraft.getInstance().tell(finish);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (black) {
            g.fill(0, 0, width, height, 0xFF000000);
            return;
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (black) return;
        super.renderBackground(g, mouseX, mouseY, partialTick);
    }

    /** The server must keep running its task queue: that is what this screen waits for. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
