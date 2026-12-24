package games.brennan.dungeontrain.util;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Holds what is written to it and hands it to the stream underneath in as few {@code write}s as it can:
 * one for a file up to {@link #BLOCK_BYTES}, one per block for a larger file.
 *
 * <h2>Why</h2>
 * <p>Vanilla's {@code NbtIo.writeCompressed(tag, path)} opens the file with {@code SYNC} and writes through
 * an 8 KB buffer, so every 8 KB of a save file waits for the disk on its own, and so does the 10-byte gzip
 * header, which a flush pushes out ahead of the rest: two waits for the smallest file, about 13 for a
 * 100 KB player file. On a slow disk that froze the server thread for 1 to 5 s at a time (player logs of
 * 16 to 24 Dec 2026: the autosave's player save, {@code level.dat}, and every chest store, which all end
 * in that one call).</p>
 *
 * <h2>What does not change</h2>
 * <p>The file is opened as before, by vanilla, still {@code SYNC}; the bytes, their order, the thread and
 * the moment the write is on disk (before the caller's next line) are the same. A writer that fails half
 * way still leaves what it produced, as it did before.</p>
 *
 * <h2>Why blocks and not the whole file</h2>
 * <p>A fixed block keeps the memory for a many-megabyte file at {@link #BLOCK_BYTES}. Measured on a real
 * file opened {@code SYNC}, 256 KB writes cost within a few percent of a single write and a tenth of 8 KB
 * ones.</p>
 *
 * <p>One writer at a time, like the stream it stands in for. See {@code mixin/NbtIoWholeFileWriteMixin}.</p>
 */
public final class WholeFileOutputStream extends OutputStream {

    /** {@code -Ddungeontrain.nbt.wholeFileWrite=false} leaves vanilla's 8 KB writes as they were. */
    public static final String PROPERTY = "dungeontrain.nbt.wholeFileWrite";

    /** The most held before a write. Player files and {@code level.dat} are well under it. */
    static final int BLOCK_BYTES = 256 * 1024;

    /** What a small file needs; the block grows from here only as far as the file does. */
    private static final int INITIAL_BYTES = 16 * 1024;

    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty(PROPERTY));

    private final OutputStream sink;
    private byte[] block = new byte[INITIAL_BYTES];
    private int held;
    private boolean closed;

    WholeFileOutputStream(OutputStream sink) {
        if (sink == null) throw new IllegalArgumentException("sink is null");
        this.sink = sink;
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    /** {@code sink} itself when switched off, else a stream that writes to it a block at a time. */
    public static OutputStream wrap(OutputStream sink) {
        return ENABLED ? new WholeFileOutputStream(sink) : sink;
    }

    @Override
    public void write(int b) throws IOException {
        if (closed) throw new IOException("Stream closed");
        if (held == block.length) makeRoom();
        block[held++] = (byte) b;
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        if (closed) throw new IOException("Stream closed");
        if ((offset | length) < 0 || length > bytes.length - offset) throw new IndexOutOfBoundsException();
        int from = offset;
        int left = length;
        while (left > 0) {
            if (held == block.length) makeRoom();
            int taken = Math.min(left, block.length - held);
            System.arraycopy(bytes, from, block, held, taken);
            held += taken;
            from += taken;
            left -= taken;
        }
    }

    /** Grow the block, or once it is full size, write it out and start again. */
    private void makeRoom() throws IOException {
        if (block.length < BLOCK_BYTES) {
            block = Arrays.copyOf(block, Math.min(BLOCK_BYTES, block.length * 2));
            return;
        }
        sink.write(block, 0, held);
        held = 0;
    }

    /** Nothing leaves early: a flush half way would be one more wait for the disk. */
    @Override
    public void flush() {
    }

    /** Writes what is held, then closes the stream underneath. A second call does nothing. */
    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            if (held > 0) sink.write(block, 0, held);
        } finally {
            sink.close();
        }
    }
}
