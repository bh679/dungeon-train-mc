package games.brennan.dungeontrain.client.perks.host;

import games.brennan.dungeontrain.perks.host.HostLoader;
import java.util.List;
import java.util.UUID;

/** What the perk sky asks the renderer that draws sky through blocks. */
public interface SkyHost {

    static SkyHost get() {
        return Holder.HOST;
    }

    /** Loaded on first use, so it does not matter which mod loads first. */
    final class Holder {
        private static final SkyHost HOST = HostLoader.load(SkyHost.class);

        private Holder() {}
    }

    /** Packed positions of one kind of sky block: in the world, and in each carriage's own plot. */
    record Cubes(long[] world, List<CarriageCubes> carriages) {

        public static final Cubes NONE = new Cubes(new long[0], List.of());

        public boolean isEmpty() {
            return world.length == 0 && carriages.isEmpty();
        }
    }

    record CarriageCubes(UUID subLevelId, long[] positions) {}

    /** The constellation windows near the camera. */
    Cubes windows();

    /** The Engine Star floors near the camera. */
    Cubes stars();

    /** Can pixels be marked in the stencil buffer? */
    boolean stencilAvailable();

    /** Start drawing that only marks {@code bit} in the stencil buffer. */
    void beginMarkPass(int bit);

    /** What stencil the bound framebuffer carries, {@code "none"} without one. */
    String boundStencil();

    boolean shadersActive();

    String shaderPackName();

    /** May blocks in front of a star be hidden under the current shader pack? */
    boolean allowsHiddenBlocks();
}
