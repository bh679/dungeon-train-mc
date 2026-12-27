package games.brennan.dungeontrain.train;

import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A respawn spot that only works in one band explodes everywhere else, so a contents room holding one must be
 * gated to that band: a BetterEnd Respawn Obelisk room to {@code END}, a respawn anchor room to {@code NETHER}.
 * An ungated {@code oblisk} room once rolled in the first carriages of a fresh overworld train. Rooms outside
 * any group have no gate at all, so they must hold neither block.
 */
final class RespawnRoomGateTest {

    private static final String CONTENTS_REL = "src/main/resources/data/dungeontrain/contents";

    /** Respawn block id → the only phase its rooms may roll in. */
    private static final Map<String, String> BAND_BLOCKS = Map.of(
        "betterend:respawn_obelisk", "END",
        "minecraft:respawn_anchor", "NETHER");

    @Test
    void groupedRespawnRoomsAreGatedToTheirBand() throws IOException {
        Path contents = contentsDir();
        List<String> wrong = new ArrayList<>();
        for (Path group : groupFiles(contents)) {
            CarriageContentsGroup g = CarriageContentsGroup.fromJson(
                JsonParser.parseString(Files.readString(group)).getAsJsonObject());
            for (CarriageContentsGroup.Member m : g.members()) {
                Optional<String> phase = requiredPhase(contents, m.id());
                if (phase.isEmpty()) continue;
                List<String> phases = m.gate().phases().stream().map(Enum::name).sorted().toList();
                if (!phases.equals(List.of(phase.get()))) {
                    wrong.add(group.getFileName() + ":" + m.id() + " phases=" + phases + " want=[" + phase.get() + "]");
                }
            }
        }
        assertEquals(List.of(), wrong, "respawn rooms rolling outside the band their respawn spot works in");
    }

    @Test
    void ungroupedRoomsHoldNoBandRespawnBlock() throws IOException {
        Path contents = contentsDir();
        Set<String> grouped = new HashSet<>();
        for (Path group : groupFiles(contents)) {
            CarriageContentsGroup g = CarriageContentsGroup.fromJson(
                JsonParser.parseString(Files.readString(group)).getAsJsonObject());
            for (CarriageContentsGroup.Member m : g.members()) grouped.add(m.id());
        }
        List<String> loose = new ArrayList<>();
        try (var files = Files.list(contents)) {
            for (Path nbt : files.filter(f -> f.toString().endsWith(".nbt")).toList()) {
                String id = nbt.getFileName().toString().replace(".nbt", "");
                if (!grouped.contains(id) && requiredPhase(contents, id).isPresent()) loose.add(id);
            }
        }
        assertEquals(List.of(), loose, "ungated rooms holding a band-only respawn spot");
    }

    /** The phase {@code id}'s respawn block needs, if its variants or nbt palette hold one. */
    private static Optional<String> requiredPhase(Path contents, String id) throws IOException {
        Set<String> blocks = new HashSet<>(paletteNames(contents.resolve(id + ".nbt")));
        Path variants = contents.resolve(id + ".variants.json");
        String variantText = Files.isRegularFile(variants) ? Files.readString(variants) : "";
        for (Map.Entry<String, String> e : BAND_BLOCKS.entrySet()) {
            if (blocks.contains(e.getKey()) || variantText.contains("\"" + e.getKey())) return Optional.of(e.getValue());
        }
        return Optional.empty();
    }

    private static List<String> paletteNames(Path nbt) throws IOException {
        if (!Files.isRegularFile(nbt)) return List.of();
        CompoundTag tag = NbtIo.readCompressed(nbt, NbtAccounter.unlimitedHeap());
        ListTag palette = tag.getList("palette", Tag.TAG_COMPOUND);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < palette.size(); i++) out.add(palette.getCompound(i).getString("Name"));
        return out;
    }

    private static List<Path> groupFiles(Path contents) throws IOException {
        try (var files = Files.list(contents)) {
            return files.filter(f -> f.toString().endsWith(".group.json")).sorted().toList();
        }
    }

    private static Path contentsDir() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve(CONTENTS_REL);
            if (Files.isDirectory(candidate)) return candidate;
        }
        throw new IllegalStateException("contents dir '" + CONTENTS_REL + "' not found from user.dir="
            + System.getProperty("user.dir"));
    }
}
