package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.builder.BuilderPhotoPaths.Kind;
import games.brennan.dungeontrain.builder.relay.BuilderRelayReconcile;
import games.brennan.dungeontrain.template.TemplateDecor.Rule;
import games.brennan.playermob.player.SourceProfileSkin;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a build restored from its file sends besides blocks. Both ways it can go wrong are quiet: too
 * little loses an author's mobs, too much hands a real player's identity to the pool.
 */
final class TemplateEntityUploadTest {

    private static final UUID REAL_PLAYER = UUID.fromString("e79d74ab-ff78-4cf8-b96f-a36e343dfcef");
    private static final String GUARD = "{id:\"playermob:player_mob\",Health:20f,CustomName:'\"Guard\"',Friendliness:9,"
            + "UUID:[I;1,2,3,4],Pos:[100d,64d,100d],Motion:[0d,1d,0d],Rotation:[90f,0f],Feelings:[{Feeling:0.5f}],"
            + "StayNear:1,Inventory:[{id:\"minecraft:diamond\",count:1,components:{\"minecraft:custom_name\":'\"Gem\"'}}]}";
    private static final String BOAT = "{id:\"minecraft:boat\",Type:\"oak\"}";
    private static final String VILLAGER = "{id:\"minecraft:villager\",Health:20f}";

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("a room's boat, villager and player mob survive a restore and the download after it")
    void roomRoundTrip() throws Exception {
        CompoundTag template = template(BOAT, VILLAGER, GUARD);
        CompoundTag before = template.copy();

        CompoundTag blob = BuilderRelayReconcile.snapshotForRestore(Kind.PORTAL_ROOM, template);
        CompoundTag back = CarriageSnapshotTemplate.toTemplateTag(blob, Rule.ROOM);

        assertEquals(List.of("minecraft:boat", "minecraft:villager", "playermob:player_mob"), ids(back));
        CompoundTag mob = back.getList("entities", Tag.TAG_COMPOUND).getCompound(2);
        assertEquals(9, mob.getCompound("nbt").getInt("Friendliness"));
        assertEquals(template.getList("entities", Tag.TAG_COMPOUND).getCompound(2).get("pos"), mob.get("pos"));
        assertEquals(before, template, "the file's own tag is not changed");
        // And again, from the file that download wrote.
        assertEquals(blob, BuilderRelayReconcile.snapshotForRestore(Kind.PORTAL_ROOM, back));
    }

    @Test
    @DisplayName("an entry has the shape a capture gives it, without ids, place or world memory")
    void entryShape() throws Exception {
        CompoundTag entry = ents(Rule.CARRIAGE, 64, GUARD).getCompound(0);
        assertEquals("Guard", entry.getString("dn"));
        assertEquals(90f, entry.getFloat("y"));
        assertEquals(2, entry.getList("bb", Tag.TAG_FLOAT).size());
        for (String gone : List.of("UUID", "Pos", "Motion", "Feelings", "StayNear")) {
            assertFalse(entry.getCompound("n").contains(gone), gone);
        }
    }

    @Test
    @DisplayName("no echo leaves the install, alone or riding something")
    void echoesStay() throws Exception {
        String echo = "{id:\"playermob:player_mob\",Health:20f,SkinTextureUrl:\""
                + SourceProfileSkin.encode(REAL_PLAYER, "Someone") + "\"}";
        String cart = "{id:\"minecraft:minecart\",Passengers:[" + echo + "]}";
        assertEquals(1, ents(Rule.ROOM, 64, echo, cart, VILLAGER).size());
    }

    @Test
    @DisplayName("what an upload refuses, a restore refuses")
    void refusals() throws Exception {
        String owner = "Owner:[I;1,2,3,4]";
        assertEquals(0, ents(Rule.ROOM, 64,
                "{id:\"minecraft:wither\",Health:300f}",
                "{id:\"minecraft:item\"}",
                "{id:\"minecraft:wolf\",Health:8f,Sitting:0b," + owner + "}",
                "{id:\"minecraft:zombie\",Health:20f,NeoForgeData:{\"dungeontrain:minion\":{a:1}}}",
                "{id:\"minecraft:zombie\",Health:20f,NeoForgeData:{\"dungeontrain:converted\":{until:9L}}}").size());
        assertEquals(3, ents(Rule.ROOM, 64,
                "{id:\"minecraft:wolf\",Health:8f,Sitting:1b," + owner + "}",
                "{id:\"minecraft:wolf\",Health:8f,Sitting:0b}",
                "{id:\"minecraft:horse\",Health:20f," + owner + "}").size(), "sitting, wild, and a horse stay put");
        assertEquals(0, ents(Rule.CARRIAGE, 64, BOAT).size(), "a carriage keeps no boats");
    }

    @Test
    @DisplayName("the cap and the size limit hold")
    void limits() throws Exception {
        assertEquals(2, ents(Rule.ROOM, 2, VILLAGER, VILLAGER, VILLAGER).size());
        assertEquals(0, ents(Rule.ROOM, 0, VILLAGER).size());
        String huge = "{id:\"minecraft:villager\",Health:20f,Junk:\"" + "x".repeat(70_000) + "\"}";
        assertEquals(1, ents(Rule.ROOM, 1, huge, VILLAGER).size(), "a refused entity uses up none of the cap");
    }

    @Test
    @DisplayName("moderation reads entity text with no registries loaded")
    void textWithoutRegistries() throws Exception {
        String frame = "{id:\"minecraft:item_frame\",Item:{id:\"minecraft:written_book\",count:1,components:{"
                + "\"minecraft:written_book_content\":{title:{raw:\"My title\"},author:\"a\",pages:[{raw:'{\"text\":\"Signed page\"}'}]}}}}";
        String cart = "{id:\"minecraft:chest_minecart\",Items:[{id:\"minecraft:writable_book\",count:1,components:{"
                + "\"minecraft:writable_book_content\":{pages:[{raw:\"Draft page\"}]}}}],"
                + "Passengers:[{id:\"minecraft:villager\",Health:20f,CustomName:'not json {'}]}";
        String text = CarriageSnapshotTemplate.textOf(
                BuilderRelayReconcile.snapshotForRestore(Kind.PORTAL_ROOM, template(GUARD, frame, cart)), null);
        for (String said : List.of("Guard", "Gem", "My title", "Signed page", "Draft page", "not json {")) {
            assertTrue(text.contains(said), said + " in: " + text);
        }
        assertFalse(text.contains("\"text\""), "words, not JSON");
    }

    @Test
    @DisplayName("a restored building sends its file's blocks and its mobs")
    void buildingKeepsItsMobs() throws Exception {
        CompoundTag blob = BuilderRelayReconcile.snapshotForRestore(Kind.BUILDING, template(VILLAGER));
        assertEquals(CarriageSnapshotTemplate.fromTemplateTag(template()).get("cells"), blob.get("cells"));
        assertEquals(1, blob.getList("ents", Tag.TAG_COMPOUND).size());
    }

    private static ListTag ents(Rule rule, int max, String... entities) throws Exception {
        return TemplateEntityUpload.entsOf(template(entities), rule, max);
    }

    private static List<String> ids(CompoundTag template) {
        return template.getList("entities", Tag.TAG_COMPOUND).stream()
                .map(t -> ((CompoundTag) t).getCompound("nbt").getString("id")).toList();
    }

    private static CompoundTag template(String... entities) throws Exception {
        CompoundTag t = TagParser.parseTag("{size:[4,4,4],palette:[{Name:\"minecraft:stone\"}],"
                + "blocks:[{pos:[0,0,0],state:0}],entities:[]}");
        ListTag list = t.getList("entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < entities.length; i++) {
            CompoundTag e = TagParser.parseTag("{pos:[" + i + ".5d,1d,1.5d],blockPos:[" + i + ",1,1]}");
            e.put("nbt", TagParser.parseTag(entities[i]));
            list.add(e);
        }
        t.put("entities", list);
        return t;
    }
}
