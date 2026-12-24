package games.brennan.dungeontrain.ship.sable;

import games.brennan.dungeontrain.DungeonTrain;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Decides whether a Sable storage file write waits for the disk where it is made, or is copied and
 * written by {@link SableFileCloser}'s thread.
 *
 * <h2>The one rule</h2>
 * <p>Everything that touches a storage file either runs on the queue, in the order Sable made it, or
 * runs where Sable makes it <b>after the queue is empty</b> ({@link #settle}). So a file never has two
 * things happening to it at once and never out of order, and what is on disk at any moment is what the
 * same save would have written up to some earlier point.</p>
 *
 * <h2>When writes are queued</h2>
 * <p>Only on a save that is not a flush save (the autosave, the singleplayer pause save, plain
 * {@code /save-all}): the saves vanilla itself does not wait on the disk for. Save &amp; Quit, a server
 * stop and {@code /save-all flush} settle the queue and then write in place, so they still end with
 * everything on disk. A game killed while writes wait loses the tail of that autosave, exactly as if it
 * had been killed that much earlier in the save.</p>
 *
 * <p>Off with {@code -Ddungeontrain.sable.asyncWrite=false}, with
 * {@code -Ddungeontrain.sable.forceOnAutosave=true}, and by itself on a Sable whose storage file DT does
 * not recognise ({@link SableWriteShape}).</p>
 */
public final class SableWrites {

    /** Dev builds only: every storage file write sleeps this long first, to stand in for a slow disk. */
    public static final String DEV_DELAY_PROPERTY = "dungeontrain.debug.sableWriteDelayMs";

    private static volatile long devDelayMs = -1;

    private SableWrites() {}

    /** Queued writes are possible at all in this game: switched on and the Sable is the one DT knows. */
    public static boolean available() {
        return SableFileCloser.writesEnabled() && SableWriteShape.ok();
    }

    /** Whether a write made right now should be queued. */
    public static boolean queueing() {
        return shouldQueue(available(), SableStorageSync.shouldForce());
    }

    static boolean shouldQueue(boolean available, boolean flushSave) {
        return available && !flushSave;
    }

    /**
     * Waits for everything queued. Call before touching a storage file in place. Does nothing where
     * writes are never queued: the background closes alone need no waiting for (see {@link SableFileCloser}).
     */
    public static void settle() {
        if (available()) SableFileCloser.shared().drain();
    }

    /**
     * Stands in for {@code channel.write(source, position)}: takes all of {@code source}, as a full write
     * would, and gets it to the file through {@code closer}, or in place when the queue refuses.
     *
     * @return the number of bytes taken
     */
    public static int queue(SableFileCloser closer, String name, FileChannel channel, ByteBuffer source,
                            long position) throws IOException {
        byte[] copy = new byte[source.remaining()];
        source.get(copy);
        if (closer.submitWrite(name, copy.length, () -> writeFully(channel, copy, position))) {
            SableStorageSync.recordQueuedWrite();
            return copy.length;
        }
        closer.drain();
        writeFully(channel, copy, position);
        return copy.length;
    }

    static void writeFully(FileChannel channel, byte[] bytes, long position) throws IOException {
        devDelay();
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            int written = channel.write(buffer, position + buffer.position());
            if (written < 0) throw new IOException("write returned " + written);
        }
    }

    /** The dev builds' pretend slow disk; nothing in a release. */
    public static void devDelay() {
        long ms = devDelayMs;
        if (ms < 0) {
            ms = DungeonTrain.isDevBuild() ? Math.max(0L, Long.getLong(DEV_DELAY_PROPERTY, 0L)) : 0L;
            devDelayMs = ms;
        }
        if (ms == 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
