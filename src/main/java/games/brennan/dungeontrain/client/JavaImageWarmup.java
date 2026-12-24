package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Starts Java's own image code on a background thread while the game loads.
 *
 * <p>Minecraft never touches {@code java.awt} or {@code javax.imageio}, so the first mod to use them
 * pays for their start-up (class loading, the drawing loops' native tables, the image reader
 * registry). In play that was the Vista TV: the first time one came into view it decoded its
 * 96x96 colour-bars GIF on the render thread and the client stopped for up to 5 seconds (2026-12
 * player logs, three players; every stack was inside that start-up, not the decode). Doing the same
 * calls here once leaves the TV only its real work, a few milliseconds.</p>
 *
 * <p>Touches no game state and no other mod's code. If it fails the first TV costs what it did before.</p>
 */
public final class JavaImageWarmup {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String THREAD_NAME = "DT-Image-Warmup";
    private static final String FORMAT = "gif";
    private static final int SIZE = 4;

    private JavaImageWarmup() {}

    /** Run {@link #warm} on a daemon thread. Call once, at client setup. */
    public static void start() {
        Thread thread = new Thread(JavaImageWarmup::warmLogged, THREAD_NAME);
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static void warmLogged() {
        long t0 = System.nanoTime();
        try {
            warm();
            LOGGER.info("[DungeonTrain] Java image code warmed in {} ms", (System.nanoTime() - t0) / 1_000_000L);
        } catch (IOException | RuntimeException | LinkageError e) {
            LOGGER.warn("[DungeonTrain] Could not warm Java image code; the first TV on screen may hitch: {}",
                    e.toString());
        }
    }

    /**
     * Encode a tiny GIF in memory, then read it back the way an animated-GIF loader does: reader by
     * format name, frame count, per-frame metadata tree, frame pixels, and a draw into an ARGB image.
     *
     * @return the frames read, for tests
     */
    static int warm() throws IOException {
        BufferedImage source = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(source, FORMAT, bytes)) throw new IOException("no GIF writer");

        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(FORMAT);
            if (!readers.hasNext()) throw new IOException("no GIF reader");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, false);
                int frames = reader.getNumImages(true);
                BufferedImage canvas = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
                for (int i = 0; i < frames; i++) {
                    reader.getImageMetadata(i).getAsTree(reader.getImageMetadata(i).getNativeMetadataFormatName());
                    drawOnto(canvas, reader.read(i));
                }
                reader.getStreamMetadata();
                canvas.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
                return frames;
            } finally {
                reader.dispose();
            }
        }
    }

    private static void drawOnto(BufferedImage canvas, BufferedImage frame) {
        Graphics2D g = canvas.createGraphics();
        try {
            g.drawImage(frame, 0, 0, null);
        } finally {
            g.dispose();
        }
    }
}
