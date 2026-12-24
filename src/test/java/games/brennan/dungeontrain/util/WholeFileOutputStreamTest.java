package games.brennan.dungeontrain.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link WholeFileOutputStream}: the same bytes as before, in one write per block. */
final class WholeFileOutputStreamTest {

    /** Stands in for the file: counts the writes that reach it. */
    private static final class CountingSink extends OutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int writes;
        int closes;

        @Override
        public void write(int b) {
            writes++;
            bytes.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            writes++;
            bytes.write(b, off, len);
        }

        @Override
        public void close() {
            closes++;
        }
    }

    /** The chain {@code NbtIo.writeCompressed(tag, path)} builds over the file, fed {@code payload}. */
    private static void writeLikeVanilla(OutputStream overFile, byte[] payload) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(overFile)))) {
            out.write(payload);
        }
    }

    private static byte[] noise(int length) {
        byte[] out = new byte[length];
        new Random(7).nextBytes(out);
        return out;
    }

    @Test
    @DisplayName("a 200 KB file reaches the file in one write, where vanilla's buffer makes many")
    void oneWrite() throws IOException {
        byte[] payload = noise(200_000);

        CountingSink vanilla = new CountingSink();
        writeLikeVanilla(new BufferedOutputStream(vanilla), payload);

        CountingSink ours = new CountingSink();
        writeLikeVanilla(new WholeFileOutputStream(new BufferedOutputStream(ours)), payload);

        assertTrue(vanilla.writes > 10, "vanilla made " + vanilla.writes);
        assertEquals(1, ours.writes);
        assertArrayEquals(vanilla.bytes.toByteArray(), ours.bytes.toByteArray());
    }

    @Test
    @DisplayName("the smallest file is one write too: vanilla sends the gzip header ahead on its own")
    void smallFileOneWrite() throws IOException {
        byte[] payload = noise(300);

        CountingSink vanilla = new CountingSink();
        writeLikeVanilla(new BufferedOutputStream(vanilla), payload);

        CountingSink ours = new CountingSink();
        writeLikeVanilla(new WholeFileOutputStream(new BufferedOutputStream(ours)), payload);

        assertEquals(2, vanilla.writes);
        assertEquals(1, ours.writes);
        assertArrayEquals(vanilla.bytes.toByteArray(), ours.bytes.toByteArray());
    }

    @Test
    @DisplayName("a file over one block is written a block at a time, in order")
    void largeFileInBlocks() throws IOException {
        byte[] payload = noise(WholeFileOutputStream.BLOCK_BYTES * 2 + 5_000);

        CountingSink sink = new CountingSink();
        try (WholeFileOutputStream out = new WholeFileOutputStream(sink)) {
            out.write(payload, 0, 70_000);
            for (int i = 70_000; i < 70_010; i++) out.write(payload[i]);
            out.write(payload, 70_010, payload.length - 70_010);
        }

        assertEquals(3, sink.writes);
        assertArrayEquals(payload, sink.bytes.toByteArray());
    }

    @Test
    @DisplayName("nothing reaches the file before close, a flush included")
    void flushHoldsBack() throws IOException {
        CountingSink sink = new CountingSink();
        WholeFileOutputStream out = new WholeFileOutputStream(sink);
        out.write(noise(100), 0, 100);
        out.flush();
        assertEquals(0, sink.writes);
        out.close();
        assertEquals(1, sink.writes);
        assertEquals(100, sink.bytes.size());
    }

    @Test
    @DisplayName("closing twice writes once and closes the file once")
    void closeTwice() throws IOException {
        CountingSink sink = new CountingSink();
        WholeFileOutputStream out = new WholeFileOutputStream(sink);
        out.write(1);
        out.close();
        out.close();
        assertEquals(1, sink.writes);
        assertEquals(1, sink.closes);
    }

    @Test
    @DisplayName("an empty stream writes nothing and still closes the file")
    void empty() throws IOException {
        CountingSink sink = new CountingSink();
        new WholeFileOutputStream(sink).close();
        assertEquals(0, sink.writes);
        assertEquals(1, sink.closes);
    }

    @Test
    @DisplayName("a failed write still closes the file and reaches the caller")
    void failedWriteCloses() {
        int[] closes = {0};
        OutputStream broken = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }

            @Override
            public void close() {
                closes[0]++;
            }
        };
        WholeFileOutputStream out = new WholeFileOutputStream(broken);
        assertDoesNotThrow(() -> out.write(new byte[] {1, 2}, 0, 2));
        assertThrows(IOException.class, out::close);
        assertEquals(1, closes[0]);
    }

    @Test
    @DisplayName("writing after close is refused")
    void writeAfterClose() throws IOException {
        WholeFileOutputStream out = new WholeFileOutputStream(new CountingSink());
        out.close();
        assertThrows(IOException.class, () -> out.write(1));
    }
}
