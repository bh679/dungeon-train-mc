package games.brennan.dungeontrain.client.oldtextures;

import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OldTextureEraTest {

    @Test
    void eachOldGeneratorBandHasItsVersion() {
        assertEquals(OldTextureEra.BETA, OldTextureEra.of(LegacyBandKind.BETA));
        assertEquals(OldTextureEra.BETA, OldTextureEra.of(LegacyBandKind.FAR_LANDS));
        assertEquals(OldTextureEra.BETA, OldTextureEra.of(LegacyBandKind.SKYLANDS));
        assertEquals(OldTextureEra.ALPHA, OldTextureEra.of(LegacyBandKind.ALPHA));
        assertEquals(OldTextureEra.INFDEV, OldTextureEra.of(LegacyBandKind.INFDEV));
        assertEquals(OldTextureEra.INFDEV, OldTextureEra.of(LegacyBandKind.FLOATING));
        assertEquals(OldTextureEra.CLASSIC, OldTextureEra.of(LegacyBandKind.CLASSIC));
        assertEquals(OldTextureEra.RELEASE_112, OldTextureEra.of(LegacyBandKind.CAVES_OF_CHAOS));
    }

    @Test
    void modernBandsAndNoBandStayModern() {
        assertNull(OldTextureEra.of(null));
        assertNull(OldTextureEra.of(LegacyBandKind.SUPERFLAT));
        assertNull(OldTextureEra.of(LegacyBandKind.AMPLIFIED));
        assertNull(OldTextureEra.of(LegacyBandKind.LARGE_BIOMES));
        assertNull(OldTextureEra.of(LegacyBandKind.VOID));
        assertNull(OldTextureEra.of(LegacyBandKind.LOST_CITY));
    }

    /** A band with an old generator and no era would silently keep modern textures. */
    @Test
    void everyOldGeneratorBandButSuperflatAndVoidIsCovered() {
        for (LegacyBandKind kind : LegacyBandKind.values()) {
            boolean expected = kind.usesOldGenerator()
                    && kind != LegacyBandKind.SUPERFLAT && kind != LegacyBandKind.VOID;
            assertEquals(expected, OldTextureEra.of(kind) != null, kind.name());
        }
    }

    @Test
    void downloadsComeOnlyFromMojangAndCarryTheirHash() {
        for (OldTextureEra era : OldTextureEra.values()) {
            assertEquals(40, era.sha1().length(), era.name());
            assertTrue(era.url().startsWith("https://launcher.mojang.com/v1/objects/")
                    || era.url().startsWith("https://piston-data.mojang.com/v1/objects/"), era.url());
            assertTrue(era.url().endsWith("/" + era.sha1() + "/client.jar"), era.url());
        }
    }
}
