package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.editor.MirrorDefaults;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantPick;
import games.brennan.dungeontrain.editor.VariantState;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A dimensional room's mob cells honour each egg's authored minimum difficulty, through the tiered
 * {@link VariantDoc#resolve(BlockPos, long, int, int)} that
 * {@code PortalCarriageBuilder.applyRoomVariants} now rolls with. The water parkour room's cell
 * {@code 11,1,6} holds drowned (min 3), guardian (min 35) and elder guardian (min 50): a player
 * before the Nether (level &lt; 10) must only ever meet drowned there.
 */
final class PortalRoomMobDifficultyTest {

    private static final Path SIDECAR = RepoPaths.resources()
        .resolve("data/dungeontrain/portals/room/waterparkour.variants.json");
    private static final BlockPos CELL = new BlockPos(11, 1, 6);
    private static final int ROLLS = 2000;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static VariantDoc load() throws IOException {
        try (Reader r = Files.newBufferedReader(SIDECAR, StandardCharsets.UTF_8)) {
            return VariantDoc.parse(r, MirrorDefaults.NONE, VariantPick.PLAIN, "portals/room/waterparkour", "test");
        }
    }

    private static Set<String> mobsAt(VariantDoc doc, int tier) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < ROLLS; i++) {
            VariantState s = doc.resolve(CELL, 12345L, i, tier);
            if (s != null && s.isMob()) seen.add(s.entityId().toString());
        }
        return seen;
    }

    @Test
    @DisplayName("before the Nether (level 5) the water parkour room never rolls a guardian or elder guardian")
    void lowLevelRollsDrownedOnly() throws IOException {
        Set<String> seen = mobsAt(load(), 5);
        assertFalse(seen.contains("minecraft:elder_guardian"), "elder guardian at level 5: " + seen);
        assertFalse(seen.contains("minecraft:guardian"), "guardian at level 5: " + seen);
        assertTrue(seen.contains("minecraft:drowned"), "drowned should still spawn at level 5: " + seen);
    }

    @Test
    @DisplayName("once its level is reached (60) the elder guardian can roll")
    void highLevelCanRollElderGuardian() throws IOException {
        Set<String> seen = mobsAt(load(), 60);
        assertTrue(seen.contains("minecraft:elder_guardian"), "no elder guardian at level 60: " + seen);
    }
}
