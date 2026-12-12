package games.brennan.dungeontrain.client.render.archivist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.client.render.archivist.ArchivistFaces.Face;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchivistFacesTest {

    private static JsonArray faceSpec() throws IOException {
        Path json = RepoPaths.root().resolve("scripts/archivist/faces.json");
        JsonObject root = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
        return root.getAsJsonArray("faces");
    }

    @Test
    void timingsMatchFacesJson() throws IOException {
        JsonArray faces = faceSpec();
        assertEquals(Face.values().length, faces.size(), "one atlas row per Face");
        for (Face face : Face.values()) {
            JsonArray frames = faces.get(face.ordinal()).getAsJsonObject().getAsJsonArray("frames");
            assertEquals(frames.size(), face.frameCount(), face + " frame count");
            int i = 0;
            for (JsonElement frame : frames) {
                assertEquals(frame.getAsJsonObject().get("ms").getAsInt(), face.frameMs(i), face + " frame " + i);
                i++;
            }
        }
    }

    @Test
    void atlasFitsEveryFrame() throws IOException {
        Path png = RepoPaths.root().resolve(
                "src/main/resources/assets/dungeontrain/textures/entity/archivist/archivist_face.png");
        BufferedImage atlas = ImageIO.read(png.toFile());
        assertEquals(ArchivistFaces.ATLAS_W, atlas.getWidth());
        assertEquals(ArchivistFaces.ATLAS_H, atlas.getHeight());
        for (Face face : Face.values()) {
            assertTrue(face.frameCount() * ArchivistFaces.FRAME_W <= ArchivistFaces.ATLAS_W, face + " fits across");
            assertTrue((face.ordinal() + 1) * ArchivistFaces.FRAME_H <= ArchivistFaces.ATLAS_H, face + " fits down");
        }
    }

    @Test
    void statesPickTheirFace() {
        assertEquals(Face.SCAN, ArchivistFaces.frameFor(ArchivistFaces.STATE_SCANNING, 0, 1).face());
        assertEquals(Face.HAPPY, ArchivistFaces.frameFor(ArchivistFaces.STATE_RECEIVING, 0, 1).face());
        assertEquals(Face.MENU, ArchivistFaces.frameFor(ArchivistFaces.STATE_INTERACT, 0, 1).face());
        assertEquals(Face.ERROR, ArchivistFaces.frameFor(ArchivistFaces.STATE_ERROR, 0, 1).face());
        assertEquals(Face.IDLE1, ArchivistFaces.frameFor(ArchivistFaces.STATE_IDLE, 0, 1).face());
        assertEquals(Face.IDLE1, ArchivistFaces.frameFor(ArchivistFaces.STATE_WALKING, 0, 1).face());
    }

    @Test
    void sleepsOnlyAfterLongIdle() {
        long justBefore = ArchivistFaces.SLEEP_AFTER_MS - 1;
        assertFalse(ArchivistFaces.frameFor(ArchivistFaces.STATE_IDLE, justBefore, 7).face() == Face.SLEEP);
        assertEquals(Face.SLEEP, ArchivistFaces.frameFor(ArchivistFaces.STATE_IDLE, ArchivistFaces.SLEEP_AFTER_MS, 7).face());
        assertFalse(ArchivistFaces.frameFor(ArchivistFaces.STATE_WALKING, 10 * ArchivistFaces.SLEEP_AFTER_MS, 7).face()
                == Face.SLEEP, "walking never sleeps");
    }

    @Test
    void idle2IsAboutOneLoopInFour() {
        int glances = 0;
        int loops = 0;
        for (int seed = 0; seed < 2000; seed++) {
            assertFalse(ArchivistFaces.isIdle2Loop(seed, 0), "never glances on the first loop");
            for (int loop = 1; loop < ArchivistFaces.IDLE_SCHEDULE_LOOPS; loop++) {
                loops++;
                if (ArchivistFaces.isIdle2Loop(seed, loop)) {
                    glances++;
                }
            }
        }
        double rate = glances / (double) loops;
        assertTrue(rate > 0.2 && rate < 0.3, "Idle 2 rate " + rate);
    }

    @Test
    void menuTypesOnceThenBlinksTheCursor() {
        Face menu = Face.MENU;
        long intro = 0;
        for (int i = 0; i < menu.loopFrom(); i++) {
            intro += menu.frameMs(i);
        }
        assertEquals(0, menu.frameAt(0));
        assertEquals(menu.loopFrom(), menu.frameAt(intro));
        for (long t = intro; t < intro + 20_000; t += 37) {
            assertTrue(menu.frameAt(t) >= menu.loopFrom(), "never re-types at " + t);
        }
    }

    @Test
    void loopingFacesWrap() {
        Face scan = Face.SCAN;
        assertEquals(scan.frameAt(5), scan.frameAt(5 + scan.totalMs() * 3));
        assertEquals(scan.frameCount() - 1, scan.frameAt(scan.totalMs() - 1));
    }
}
