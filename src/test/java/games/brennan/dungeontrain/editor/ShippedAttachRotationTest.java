package games.brennan.dungeontrain.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every shipped button, lever and grindstone row written with the older {@code "dirs"} places exactly
 * what it did when those directions only turned the block. The older roll is replayed on a furnace,
 * which has the same four facings and nothing else to turn.
 */
final class ShippedAttachRotationTest {

    private static final String DATA_REL = "src/main/resources/data/dungeontrain";
    private static final long SEED = 0xC0FFEE_1234L;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("shipped buttons, levers and grindstones look the same as before")
    void unchanged() throws IOException {
        int[] checked = {0};
        List<Path> files;
        try (Stream<Path> walk = Files.walk(dataDir())) {
            files = walk.filter(p -> p.toString().endsWith(".json")).toList();
        }
        for (Path file : files) {
            String text = Files.readString(file);
            if (text.contains("_button[") || text.contains("lever[") || text.contains("grindstone[")) {
                visit(JsonParser.parseString(text), file.toString(), checked);
            }
        }
        assertTrue(checked[0] >= 50, "only found " + checked[0]);
    }

    private static void visit(JsonElement el, String file, int[] checked) {
        if (el.isJsonArray()) {
            el.getAsJsonArray().forEach(e -> visit(e, file, checked));
        } else if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("state") && obj.get("state").isJsonPrimitive() && obj.has("rotation")) check(obj, file, checked);
            obj.entrySet().forEach(e -> visit(e.getValue(), file, checked));
        }
    }

    private static void check(JsonObject obj, String file, int[] checked) {
        var blocks = BuiltInRegistries.BLOCK.asLookup();
        VariantState captured = CarriageVariantBlocks.parseVariantElement(obj.get("state"), blocks, file, BlockPos.ZERO);
        if (captured == null || !AttachFacing.isAttach(captured.state())) return;
        if (obj.getAsJsonObject("rotation").has("attach")) return; // names surfaces on purpose
        VariantState now = CarriageVariantBlocks.parseVariantElement(obj, blocks, file, BlockPos.ZERO);
        VariantRotation dirs = CarriageVariantBlocks.parseRotation(obj.get("rotation"), false, file, BlockPos.ZERO);
        BlockState furnace = Blocks.FURNACE.defaultBlockState();
        for (int i = 0; i < 40; i++) {
            BlockPos pos = new BlockPos(i, 1, i * 3);
            BlockState before = captured.state().setValue(BlockStateProperties.HORIZONTAL_FACING,
                RotationApplier.apply(furnace, dirs, pos, SEED, i, 0).getValue(BlockStateProperties.HORIZONTAL_FACING));
            assertEquals(before, RotationApplier.apply(now.state(), now.rotation(), pos, SEED, i, 0), file + " " + obj);
        }
        checked[0]++;
    }

    /** Walk up from the test working dir to locate the source data dir (cwd varies by runner). */
    private static Path dataDir() {
        for (Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve(DATA_REL))) return dir.resolve(DATA_REL);
        }
        throw new IllegalStateException("data dir '" + DATA_REL + "' not found");
    }
}
