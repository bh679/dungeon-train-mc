package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CooldownIconTintTest {

    @Test
    void transparentPixelsStayUntouched() {
        assertEquals(0x00123456, CooldownIconTint.tint(0x00123456, 0xA07CFF));
        assertEquals(0x00123456, CooldownIconTint.recolour(0x00123456, 0xFF7AA8));
    }

    @Test
    void tintKeepsAlphaAndTakesTheHue() {
        int out = CooldownIconTint.tint(0x80808080, 0xA07CFF);
        assertEquals(0x80, out >>> 24);
        assertTrue(CooldownIconTint.blue(out) > CooldownIconTint.red(out), "purple keeps blue above red");
        assertTrue(CooldownIconTint.red(out) > CooldownIconTint.green(out), "and red above green");
    }

    @Test
    void tintKeepsDarkPixelsDark() {
        int out = CooldownIconTint.tint(0xFF101010, 0xA07CFF);
        assertTrue(CooldownIconTint.blue(out) < 40);
    }

    @Test
    void recolourTurnsFullRedIntoThePink() {
        assertEquals(0xFFFF7AA8, CooldownIconTint.recolour(0xFFFF0000, 0xFF7AA8));
    }

    @Test
    void recolourKeepsWhiteShine() {
        assertEquals(0xFFFFFFFF, CooldownIconTint.recolour(0xFFFFFFFF, 0xFF7AA8));
    }

    @Test
    void fullFadeIsGreyAndKeepsTransparency() {
        int out = CooldownIconTint.fade(0xFFFF0000, 1.0, 1.0);
        assertEquals(CooldownIconTint.red(out), CooldownIconTint.green(out));
        assertEquals(CooldownIconTint.green(out), CooldownIconTint.blue(out));
        assertEquals(0x00ABCDEF, CooldownIconTint.fade(0x00ABCDEF, 0.5, 0.5));
    }

    @Test
    void cooldownFadeLeavesNoColourAndLowersAlpha() {
        int out = CooldownIconTint.fade(0xFFA07CFF, PerkCooldownIcons.FADE_TO_GREY, PerkCooldownIcons.FADE_ALPHA);
        assertEquals(204, out >>> 24);
        assertEquals(CooldownIconTint.red(out), CooldownIconTint.green(out));
        assertEquals(CooldownIconTint.green(out), CooldownIconTint.blue(out));
    }
}
