package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.DungeonTrain;

/**
 * Dev builds only: makes the disk work an autosave does for players sleep first, to stand in for a slow
 * disk. {@code -PsaveDiskDelayMs=1500} on {@code runClient}/{@code runServer}. Covers each player file
 * ({@link PlayerFileWriter}), the low disk space check ({@link LowDiskCheck}) and each Tribute Chest file
 * ({@code tribute.TributeChestStore}), on whichever thread runs it.
 */
public final class SlowDiskSeam {

    private static final String PROPERTY = "dungeontrain.debug.saveDiskDelayMs";

    private static volatile long delayMs = -1;

    private SlowDiskSeam() {}

    /** Sleeps as long as the property says; nothing in a release build. */
    public static void pause() {
        long ms = delayMs;
        if (ms < 0) {
            ms = DungeonTrain.isDevBuild() ? Math.max(0L, Long.getLong(PROPERTY, 0L)) : 0L;
            delayMs = ms;
        }
        if (ms == 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
