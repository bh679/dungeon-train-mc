package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.RepoPaths;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every bundled stairs platform fits the stairs chunk's own worldgen window (the chunk and one either
 * side), wherever in its chunk the staircase lands. A platform that reaches further is finished later
 * by {@link StairsPlatformPending} on the live level, on the server thread: a measured 1.3 s tick stall
 * during a ride. So a bundled platform may reach at most 16 blocks either side of the stairs' centre.
 */
final class StairsPlatformReachTest {

    private static final Path DIR =
        RepoPaths.resources().resolve("data/dungeontrain/pillars/adjunct_stairs_platform");
    private static final String MARKER = "minecraft:bedrock";

    private record Shipped(String name, Vec3i size, BlockPos anchor) {}

    @Test
    @DisplayName("No bundled stairs platform ever defers part of itself past the stairs chunk's window")
    void everyBundledPlatformFitsTheStairsChunkWindow() throws IOException {
        List<Shipped> platforms = shipped();
        assertFalse(platforms.isEmpty(), "no stairs platform templates found in " + DIR.toAbsolutePath());
        List<String> failures = new ArrayList<>();
        for (Shipped p : platforms) {
            if (p.size().getX() <= 0 || p.size().getY() <= 0 || p.size().getZ() <= 0) continue;
            String miss = firstDeferral(p);
            if (miss != null) failures.add(miss);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /** A description of the first stairs position whose platform reaches past the window, or null. */
    private static String firstDeferral(Shipped p) {
        int chunkX = 10;
        int chunkZ = -3;
        for (boolean flipped : new boolean[] {false, true}) {
            for (int localX = 0; localX < 16; localX++) {
                for (int localZ = 0; localZ < 16; localZ++) {
                    int centreX = (chunkX << 4) + localX;
                    int centreZ = (chunkZ << 4) + localZ;
                    BoundingBox box = StairsPlatformStamp.box(centreX, centreZ, 64, p.size(), p.anchor(), flipped);
                    if (!StairsPlatformStamp.chunksBeyond(box, new ChunkPos(chunkX, chunkZ)).isEmpty()) {
                        return String.format(
                            "%s (size %s, anchor %s) reaches X %d..%+d, Z %d..%+d of the stairs: at chunk-local "
                                + "(%d, %d)%s it spills past the stairs chunk +-1. Keep the bedrock marker within "
                                + "16 blocks of both ends.",
                            p.name(), p.size().toShortString(), p.anchor().toShortString(),
                            box.minX() - centreX, box.maxX() - centreX, box.minZ() - centreZ, box.maxZ() - centreZ,
                            localX, localZ, flipped ? " on the -Z side" : "");
                    }
                }
            }
        }
        return null;
    }

    private static List<Shipped> shipped() throws IOException {
        List<Shipped> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(DIR)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".nbt")).sorted().toList()) {
                CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                ListTag sizeTag = root.getList("size", Tag.TAG_INT);
                Vec3i size = new Vec3i(sizeTag.getInt(0), sizeTag.getInt(1), sizeTag.getInt(2));
                String name = file.getFileName().toString().replaceFirst("\\.nbt$", "");
                out.add(new Shipped(name, size, anchor(root, size)));
            }
        }
        return out;
    }

    /** The first bedrock block, as {@link StairsPlatformStamp#anchorOf} finds it, else the default anchor. */
    private static BlockPos anchor(CompoundTag root, Vec3i size) {
        ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
        ListTag blocks = root.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag block = blocks.getCompound(i);
            if (!MARKER.equals(palette.getCompound(block.getInt("state")).getString("Name"))) continue;
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            return new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2));
        }
        return StairsPlatformStamp.defaultAnchor(size);
    }
}
