package games.brennan.dungeontrain.block;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Which right-clicks change a photo frame, and so are a tribute room's to refuse. */
class PhotographFrameUseTest {

    @Test
    void aPhotoTurnsWhateverIsInHand() {
        assertTrue(PhotographFrameBlock.changesOnUse(true, false, false, false));
        assertTrue(PhotographFrameBlock.changesOnUse(true, true, false, true));
    }

    @Test
    void anEmptyFrameTakesAPhotoOrGlowInk() {
        assertTrue(PhotographFrameBlock.changesOnUse(false, false, true, false));
        assertTrue(PhotographFrameBlock.changesOnUse(false, false, false, true));
    }

    @Test
    void anythingElseLeavesAnEmptyFrameAlone() {
        assertFalse(PhotographFrameBlock.changesOnUse(false, false, false, false));
        assertFalse(PhotographFrameBlock.changesOnUse(false, true, false, true), "already lit");
    }
}
