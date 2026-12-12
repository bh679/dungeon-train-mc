package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import net.minecraft.client.Minecraft;

/** Client entry points for the Archive Bot's archive screen, called from its packets on the client thread. */
public final class ArchiveBotScreens {

    private ArchiveBotScreens() {}

    /** Open the archive on the bot {@code entityId}, unless it is already open on that bot. */
    public static void open(int entityId) {
        if (current(entityId) != null) return;
        Minecraft.getInstance().setScreen(new ArchiveBotScreen(entityId));
    }

    /** Close the archive if it is open on the bot {@code entityId}. */
    public static void close(int entityId) {
        if (current(entityId) != null) Minecraft.getInstance().setScreen(null);
    }

    /** New data for the archive open on the bot {@code entityId}; ignored if it has closed. */
    public static void update(int entityId, ArchiveState state) {
        ArchiveBotScreen screen = current(entityId);
        if (screen != null) screen.accept(state);
    }

    private static ArchiveBotScreen current(int entityId) {
        return Minecraft.getInstance().screen instanceof ArchiveBotScreen s && s.entityId() == entityId ? s : null;
    }
}
