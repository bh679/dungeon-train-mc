package games.brennan.dungeontrain.compat.photo.album;

import games.brennan.dungeontrain.compat.photo.PhotoPngCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlbumPictureRescueTest {

    private static final String A = "a".repeat(64);
    private static final String B = "b".repeat(64);

    private final AlbumPictureRescue.Asks asks = new AlbumPictureRescue.Asks();

    @Test
    @DisplayName("a picture is asked for once, however often it is seen missing")
    void askedOnce() {
        assertTrue(asks.begin(A, 0));
        assertFalse(asks.begin(A, 0));
        assertFalse(asks.begin(A, Long.MAX_VALUE - 1));
        assertTrue(asks.begin(B, 0));
    }

    @Test
    @DisplayName("after a failed request it may be asked for again, but not straight away")
    void retriesLater() {
        assertTrue(asks.begin(A, 1000));
        asks.failed(A, 2000);
        assertFalse(asks.begin(A, 2000 + AlbumPictureRescue.RETRY_MS - 1));
        assertTrue(asks.begin(A, 2000 + AlbumPictureRescue.RETRY_MS));
    }

    @Test
    @DisplayName("a new world may ask again for a picture the relay did not have")
    void clearedWithTheWorld() {
        asks.begin(A, 0);
        asks.clear();
        assertTrue(asks.begin(A, 0));
    }

    @Test
    @DisplayName("something that is not a picture hash is never asked for")
    void onlyHashes() {
        assertFalse(asks.begin("../secrets", 0));
        assertFalse(asks.begin(null, 0));
    }

    @Test
    @DisplayName("an answer is only taken when its pixels are the picture asked for")
    void verified() throws IOException {
        byte[] pixels = {0, 1, 2, 3};
        byte[] png = PhotoPngCodec.encode(2, 2, pixels, new int[256]);
        assertTrue(AlbumPictureRescue.verified(AlbumImageHash.of(2, 2, pixels), png).isPresent());
        assertTrue(AlbumPictureRescue.verified(A, png).isEmpty());
    }
}
