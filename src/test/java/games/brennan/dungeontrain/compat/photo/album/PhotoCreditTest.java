package games.brennan.dungeontrain.compat.photo.album;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("PhotoCredit: who someone else's photo in an album is credited to")
class PhotoCreditTest {

    @Test
    void anotherPlayersPhotoIsCreditedToThem() {
        assertEquals(Optional.of("Steve"), PhotoCredit.creditFor("", "Steve", "Alex"));
    }

    @Test
    void aFoundPhotoIsCreditedToItsAuthorOverTheFramePhotographer() {
        assertEquals(Optional.of("Steve"), PhotoCredit.creditFor("Steve", "playermob:player_mob", "Alex"));
    }

    @Test
    void theOwnersOwnPhotoIsNotCredited() {
        assertEquals(Optional.empty(), PhotoCredit.creditFor("", "Alex", "Alex"));
        assertEquals(Optional.empty(), PhotoCredit.creditFor("", "alex", "Alex"));
        assertEquals(Optional.empty(), PhotoCredit.creditFor("Alex", "Steve", "Alex"));
    }

    @Test
    void aPhotoWithNobodyNamedIsNotCredited() {
        assertEquals(Optional.empty(), PhotoCredit.creditFor("", "", "Alex"));
        assertEquals(Optional.empty(), PhotoCredit.creditFor(null, "  ", "Alex"));
    }

    @Test
    void aNamedMobPhotographerIsCredited() {
        assertEquals(Optional.of("Notch"), PhotoCredit.creditFor(null, " Notch ", "Alex"));
    }
}
