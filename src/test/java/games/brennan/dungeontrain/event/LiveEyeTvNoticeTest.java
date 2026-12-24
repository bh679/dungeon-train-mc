package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which line explains what a picked-up Live Eye became. */
final class LiveEyeTvNoticeTest {

    @Test
    @DisplayName("worn or live wins, then one kept in the same pass, else no reason is given")
    void whyItBecameATv() {
        assertEquals(LiveEyeTvNotice.WORN, LiveEyeTvNotice.whyTv(true, false));
        assertEquals(LiveEyeTvNotice.WORN, LiveEyeTvNotice.whyTv(true, true));
        assertEquals(LiveEyeTvNotice.EXTRA, LiveEyeTvNotice.whyTv(false, true));
        assertEquals(LiveEyeTvNotice.NOT_NOW, LiveEyeTvNotice.whyTv(false, false));
    }

    @Test
    @DisplayName("a swap is the line told when several things happened at once")
    void swapComesFirst() {
        assertEquals(List.of(LiveEyeTvNotice.SWAPPED, LiveEyeTvNotice.WORN, LiveEyeTvNotice.EXTRA, LiveEyeTvNotice.NOT_NOW),
            List.of(LiveEyeTvNotice.values()));
    }
}
