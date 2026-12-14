package games.brennan.dungeontrain.compat.photo.album;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("AlbumCaptionText: the credit caption in the album owner's language")
class AlbumCaptionTextTest {

    @Test
    void englishCaption() {
        assertEquals("Photo by Steve", AlbumCaptionText.photoBy("en_us", "Steve"));
    }

    @Test
    void anotherLocaleReadsItsOwnLangFile() {
        assertEquals("Foto von Steve", AlbumCaptionText.photoBy("de_de", "Steve"));
    }

    @Test
    void unknownOrOddLocaleFallsBackToEnglish() {
        assertEquals("Photo by Steve", AlbumCaptionText.photoBy("xx_zz", "Steve"));
        assertEquals("Photo by Steve", AlbumCaptionText.photoBy("../../etc", "Steve"));
        assertEquals("Photo by Steve", AlbumCaptionText.photoBy(null, "Steve"));
    }

    @Test
    void aBrokenTemplateFallsBackToEnglish() {
        assertEquals("Photo by Steve", AlbumCaptionText.format("%d by", "Steve"));
    }

    @Test
    void aNameWithPercentSignsIsKeptAsIs() {
        assertEquals("Photo by 100%s", AlbumCaptionText.photoBy("en_us", "100%s"));
    }

    @Test
    void aVeryLongNameIsCut() {
        assertTrue(AlbumCaptionText.photoBy("en_us", "x".repeat(2000)).length() <= AlbumCaptionText.MAX_LENGTH);
    }
}
