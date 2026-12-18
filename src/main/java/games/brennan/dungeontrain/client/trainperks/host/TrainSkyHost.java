package games.brennan.dungeontrain.client.trainperks.host;

import games.brennan.dungeontrain.block.SkyboxSky;
import games.brennan.dungeontrain.client.ShaderCompat;
import games.brennan.dungeontrain.client.perks.host.SkyHost;
import games.brennan.dungeontrain.client.skybox.SkyboxBlockIndex;
import games.brennan.dungeontrain.client.skybox.SkyboxStencil;
import java.util.ArrayList;
import java.util.List;

/** Dungeon Train's skybox blocks and shader checks, for the perk sky. Render thread only. */
public final class TrainSkyHost implements SkyHost {

    /** The index frame {@link #windows} and {@link #stars} were last read from; it changes twice a second. */
    private SkyboxBlockIndex.Snapshot read;
    private Cubes windows = Cubes.NONE;
    private Cubes stars = Cubes.NONE;

    @Override
    public Cubes windows() {
        refresh();
        return windows;
    }

    @Override
    public Cubes stars() {
        refresh();
        return stars;
    }

    private void refresh() {
        SkyboxBlockIndex.Snapshot now = SkyboxBlockIndex.snapshot();
        if (now == read) return;
        windows = of(now, SkyboxSky.CONSTELLATION);
        stars = of(now, SkyboxSky.ENGINE_STAR);
        read = now;
    }

    private static Cubes of(SkyboxBlockIndex.Snapshot snapshot, SkyboxSky sky) {
        SkyboxBlockIndex.CubeSet main = snapshot.main().get(sky);
        List<CarriageCubes> carriages = new ArrayList<>();
        for (SkyboxBlockIndex.SubLevelCubes sub : snapshot.subLevels()) {
            SkyboxBlockIndex.CubeSet cubes = sub.byVariant().get(sky);
            if (cubes != null) carriages.add(new CarriageCubes(sub.subLevelId(), cubes.positions()));
        }
        if (main == null && carriages.isEmpty()) return Cubes.NONE;
        return new Cubes(main == null ? new long[0] : main.positions(), carriages);
    }

    @Override
    public boolean stencilAvailable() {
        return SkyboxStencil.isAvailable();
    }

    @Override
    public void beginMarkPass(int bit) {
        SkyboxStencil.beginMarkPass(bit);
    }

    @Override
    public String boundStencil() {
        return SkyboxStencil.boundFramebufferStencil();
    }

    @Override
    public boolean shadersActive() {
        return ShaderCompat.active();
    }

    @Override
    public String shaderPackName() {
        return ShaderCompat.packName();
    }

    @Override
    public boolean allowsHiddenBlocks() {
        return ShaderCompat.allows(ShaderCompat.Feature.CONSTELLATION_HIDDEN_BLOCKS);
    }
}
