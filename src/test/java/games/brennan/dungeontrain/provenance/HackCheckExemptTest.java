package games.brennan.dungeontrain.provenance;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which items never count as out of the game, however DT treats them elsewhere. */
class HackCheckExemptTest {

    @Test
    void betterNetherItemsAreNeverFlagged() {
        assertTrue(HackCheck.exempt(ResourceLocation.parse("betternether:cincinnasite_sword")));
        assertTrue(HackCheck.exempt(ResourceLocation.parse("betternether:cincinnasite_helmet")));
        assertTrue(HackCheck.exempt(ResourceLocation.parse("betternether:respawn_statue")));
    }

    @Test
    void respawnObeliskAndLibrarySlidesAreExempt() {
        assertTrue(HackCheck.exempt(ResourceLocation.parse("betterend:respawn_obelisk")));
        assertTrue(HackCheck.exempt(ResourceLocation.parse("exposure_polaroid:instant_color_slide")));
    }

    @Test
    void itemsPlayersOnceGotFairlyAreExempt() {
        assertTrue(HackCheck.exempt(ResourceLocation.parse("vista:mirror")));
        assertTrue(HackCheck.exempt(ResourceLocation.parse("betterend:infusion_pedestal")));
        assertFalse(HackCheck.exempt(ResourceLocation.parse("vista:viewfinder")));
    }

    @Test
    void betterEndGearAndOtherDisabledContentStillCount() {
        assertFalse(HackCheck.exempt(ResourceLocation.parse("betterend:aeternium_sword")));
        assertFalse(HackCheck.exempt(ResourceLocation.parse("betterend:aeternium_helmet")));
        assertFalse(HackCheck.exempt(ResourceLocation.parse("betterend:thallasium_anvil")));
        assertFalse(HackCheck.exempt(ResourceLocation.parse("deeperdarker:warden_helmet")));
        assertFalse(HackCheck.exempt(null));
    }
}
