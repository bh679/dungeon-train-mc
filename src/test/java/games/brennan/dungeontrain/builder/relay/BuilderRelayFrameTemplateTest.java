package games.brennan.dungeontrain.builder.relay;

import games.brennan.dungeontrain.builder.BuilderPhotoPaths;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An old version of a build keeps the same entities its newest version would. */
final class BuilderRelayFrameTemplateTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static int entitiesOf(BuilderPhotoPaths.Kind kind) throws Exception {
        CompoundTag boat = new CompoundTag();
        boat.putString("id", "minecraft:boat");
        ListTag pos = new ListTag();
        for (double v : new double[] {1.5, 1.0, 1.5}) pos.add(DoubleTag.valueOf(v));
        CompoundTag ent = new CompoundTag();
        ent.put("p", pos);
        ent.put("n", boat);
        ListTag ents = new ListTag();
        ents.add(ent);
        CompoundTag snapshot = new CompoundTag();
        snapshot.putInt("v", 2);
        snapshot.putInt("l", 3);
        snapshot.putInt("h", 3);
        snapshot.putInt("w", 3);
        snapshot.put("cells", new ListTag());
        snapshot.put("ents", ents);
        SharedCarriageClient.HistoryFrame frame = new SharedCarriageClient.HistoryFrame(
                2, 2, CarriageBlockSnapshot.encode(snapshot), List.of());
        return BuilderRelayPreview.templateOf(BuiltInRegistries.BLOCK.asLookup(), frame, kind)
                .save(new CompoundTag()).getList("entities", Tag.TAG_COMPOUND).size();
    }

    @Test
    @DisplayName("a room reloaded at an old version keeps its boat, a carriage does not")
    void boatsFollowTheKind() throws Exception {
        assertEquals(1, entitiesOf(BuilderPhotoPaths.Kind.PORTAL_ROOM));
        assertEquals(0, entitiesOf(BuilderPhotoPaths.Kind.CARRIAGE));
        assertEquals(0, entitiesOf(null));
    }
}
