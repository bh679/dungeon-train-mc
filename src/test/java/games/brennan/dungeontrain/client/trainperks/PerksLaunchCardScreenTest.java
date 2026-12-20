package games.brennan.dungeontrain.client.trainperks;

import games.brennan.dungeontrain.client.version.compare.UpdatePage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class PerksLaunchCardScreenTest {

    @Test
    @DisplayName("the clip plays every frame in order, then starts again")
    void framesLoop() {
        assertEquals(0, PerksLaunchCardScreen.frameAt(0));
        assertEquals(0, PerksLaunchCardScreen.frameAt(-50));
        assertEquals(12, PerksLaunchCardScreen.frameAt(1000));
        assertEquals(PerksLaunchCardScreen.FRAMES - 1, PerksLaunchCardScreen.frameAt(7999));
        assertEquals(0, PerksLaunchCardScreen.frameAt(8000));
    }

    @Test
    @DisplayName("the clip shrinks to the room it has, and goes when there is next to none")
    void clipFitsTheRoom() {
        assertEquals(120, PerksLaunchCardScreen.clipHeight(500));
        assertEquals(60, PerksLaunchCardScreen.clipHeight(60));
        assertEquals(0, PerksLaunchCardScreen.clipHeight(10));
        assertEquals(0, PerksLaunchCardScreen.clipHeight(-40));
    }

    @Test
    @DisplayName("the picture is the grid the card reads")
    void pictureMatchesTheGrid() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/assets/dungeontrain/textures/gui/perks_launch_card.png")) {
            assertNotNull(in);
            BufferedImage image = ImageIO.read(in);
            assertEquals(PerksLaunchCardScreen.COLUMNS * PerksLaunchCardScreen.FRAME_W, image.getWidth());
            assertEquals(PerksLaunchCardScreen.ROWS * PerksLaunchCardScreen.FRAME_H, image.getHeight());
        }
    }

    @Test
    @DisplayName("Read more goes to the update page's perks release")
    void link() {
        assertEquals("https://dungeon.training/update/#perks", UpdatePage.PERKS_URL);
    }
}
