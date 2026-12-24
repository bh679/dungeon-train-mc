package games.brennan.dungeontrain.client.oldtextures;

import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * The old Minecraft builds whose block textures an old-version band is drawn with, and where Mojang hosts
 * each one.
 *
 * <p>Nothing of Mojang's is in the Dungeon Train jar. Each build is fetched on the player's own computer
 * from Mojang's servers ({@link OldTextureDownload}, behind the internet consent), and only the block
 * textures cut out of it are kept. The address holds the file's SHA-1, so a build can only ever be the
 * exact file pinned here.</p>
 *
 * <p>Mojang hosts no Indev build, so Indev's floating islands wear the Infdev textures, the nearest
 * build there is. Amplified, Superflat, Void and Lost City stay modern and have no era.</p>
 */
public enum OldTextureEra {
    /** Beta 1.7.3. */
    BETA("beta", "43db9b498cb67058d2e12d394e6507722e71bb45", Host.LAUNCHER,
            EnumSet.of(LegacyBandKind.BETA, LegacyBandKind.FAR_LANDS, LegacyBandKind.SKYLANDS)),
    /** Alpha 1.1.2_01. */
    ALPHA("alpha", "daa4b9f192d2c260837d3b98c39432324da28e86", Host.LAUNCHER,
            EnumSet.of(LegacyBandKind.ALPHA)),
    /** Infdev 20100618. */
    INFDEV("infdev", "89eab2c1a353707cc00f074dffba9cb7a4f5e304", Host.LAUNCHER,
            EnumSet.of(LegacyBandKind.INFDEV, LegacyBandKind.FLOATING)),
    /** Classic 0.30. */
    CLASSIC("classic", "54622801f5ef1bcc1549a842c5b04cb5d5583005", Host.LAUNCHER,
            EnumSet.of(LegacyBandKind.CLASSIC)),
    /** Release 1.12.2, the last build of the Customized world type Caves of Chaos comes from. */
    RELEASE_112("release112", "0f275bc1547d01fa5f56ba34bdc87d981ee12daf", Host.PISTON,
            EnumSet.of(LegacyBandKind.CAVES_OF_CHAOS));

    /** The two Mojang download hosts; both serve a file at {@code /v1/objects/<sha1>/client.jar}. */
    private enum Host {
        LAUNCHER("https://launcher.mojang.com"),
        PISTON("https://piston-data.mojang.com");

        private final String base;

        Host(String base) {
            this.base = base;
        }
    }

    /** No build is larger than 11 MB; anything past this is not the file we asked for. */
    public static final int MAX_DOWNLOAD_BYTES = 16 * 1024 * 1024;

    private final String token;
    private final String sha1;
    private final Host host;
    private final Set<LegacyBandKind> bands;

    OldTextureEra(String token, String sha1, Host host, Set<LegacyBandKind> bands) {
        this.token = token;
        this.sha1 = sha1;
        this.host = host;
        this.bands = bands;
    }

    /** Folder and table name: {@code beta}, {@code alpha}, {@code infdev}, {@code classic}, {@code release112}. */
    public String token() {
        return token;
    }

    /** SHA-1 of the build, as Mojang's version list publishes it. */
    public String sha1() {
        return sha1;
    }

    /** Where Mojang serves the build. */
    public String url() {
        return host.base + "/v1/objects/" + sha1 + "/client.jar";
    }

    /** The era a band is drawn with, or {@code null} for a band that stays modern (and for no band). */
    @Nullable
    public static OldTextureEra of(@Nullable LegacyBandKind kind) {
        if (kind == null) return null;
        for (OldTextureEra era : values()) {
            if (era.bands.contains(kind)) return era;
        }
        return null;
    }
}
