package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.net.DeathNarrative;
import games.brennan.dungeontrain.net.DeathStatsPacket;
import games.brennan.dungeontrain.net.relay.TributeRoomClient.Drawn;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** A stranger's tribute room as it arrives: emptied again, checked, and kept. */
class FoundTributeRoomsTest {

    private static final Vec3i SIZE = new Vec3i(11, 11, 13);
    private static final String OWNER = "0123456789abcdef0123456789abcdef";
    private static final String HASH = "ab".repeat(32);
    private static RegistryAccess registries;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static CompoundTag tag(String snbt) {
        try {
            return TagParser.parseTag(snbt);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalArgumentException(snbt, e);
        }
    }

    /** What a relay that forgot to strip anything would send. */
    private static CompoundTag leaky() {
        return tag("""
            {v:2,l:11,h:11,w:13,cells:[
              {p:[I;0,0,0],s:{Name:"minecraft:chest"},b:{id:"minecraft:chest",Items:[{Slot:0b,id:"minecraft:diamond",count:64}]}},
              {p:[I;1,0,0],s:{Name:"minecraft:oak_sign"},b:{id:"minecraft:sign",front_text:{messages:['"hello"','""','""','""']}}},
              {p:[I;2,0,0],s:{Name:"minecraft:lectern"},b:{id:"minecraft:lectern",Page:0,Book:{id:"minecraft:written_book",count:1,
                components:{"minecraft:written_book_content":{title:{raw:"t"},author:"a",pages:[]},"minecraft:custom_data":{secret:"diamond"}}}}},
              {p:[I;3,0,0],s:{Name:"vista:television"},b:{id:"vista:television",ConnectionWidth:3,Items:[{Slot:0b,id:"minecraft:diamond",count:1}]}},
              {p:[I;4,0,0],s:{Name:"dungeontrain:photograph_frame"},b:{id:"dungeontrain:photograph_frame",Size:1b,
                FrameItem:{id:"exposure:photograph_frame",count:1},
                Item:{id:"exposure:photograph",count:1,components:{"exposure:photograph_frame":{identifier:"dt_album_%s"}}}}}
            ],ents:[
              {id:"minecraft:item_frame",p:[1.0d,1.0d,1.0d],y:0f,n:{id:"minecraft:item_frame",Item:{id:"minecraft:shulker_box",count:1,
                components:{"minecraft:container":[{slot:0,item:{id:"minecraft:diamond",count:1}}]}}}},
              {id:"minecraft:armor_stand",p:[1.0d,1.0d,1.0d],y:0f,n:{id:"minecraft:armor_stand",Passengers:[{id:"minecraft:zombie"}],
                ArmorItems:[{},{},{id:"minecraft:elytra",count:1,components:{"minecraft:bundle_contents":[{id:"minecraft:diamond",count:1}]}},{}]}},
              {id:"minecraft:chest_minecart",p:[1.0d,1.0d,1.0d],y:0f,n:{id:"minecraft:chest_minecart",Items:[{Slot:0b,id:"minecraft:diamond",count:1}]}},
              {id:"minecraft:zombie",p:[1.0d,1.0d,1.0d],y:0f,n:{id:"minecraft:zombie"}}
            ]}""".formatted(HASH));
    }

    private static Drawn drawn(CompoundTag room, Map<String, String> photos) {
        try {
            return new Drawn(7, OWNER, "Alex", "hard", CarriageBlockSnapshot.encode(room), photos);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static CompoundTag room(CompoundTag snap) {
        CompoundTag out = new CompoundTag();
        out.put("snap", snap);
        return out;
    }

    @Test
    void nothingStoredComesInEvenWhenTheRelaySendsIt() {
        CompoundTag before = leaky();
        CompoundTag after = FoundRoomLock.lock(before, Set.of(HASH));
        String text = after.toString();
        assertFalse(text.contains("diamond"), text);
        assertFalse(text.contains("zombie") || text.contains("chest_minecart"), text);
        assertTrue(text.contains("hello") && text.contains("minecraft:elytra") && text.contains("minecraft:written_book"), text);
        assertTrue(text.contains("ConnectionWidth:3"), text);
        assertEquals(4, after.getList("ents", 10).getCompound(1).getCompound("n").getList("ArmorItems", 10).size(), "each slot stays its own");
        assertEquals(leaky(), before, "the tag it was given is not touched");
    }

    @Test
    void aPhotoShowsOnlyWhenItsPictureMayBeShown() {
        CompoundTag shown = FoundRoomLock.lock(leaky(), Set.of(HASH)).getList("cells", 10).getCompound(4).getCompound("b");
        assertTrue(shown.contains("Item"));
        CompoundTag held = FoundRoomLock.lock(leaky(), Set.of()).getList("cells", 10).getCompound(4).getCompound("b");
        assertFalse(held.contains("Item"));
        assertTrue(held.contains("FrameItem"), "the frame itself hangs there, empty");
    }

    @Test
    void opensOnlyARoomOfThisWorldsKindAndSize() {
        Drawn good = drawn(room(leaky()), Map.of());
        assertEquals("Alex", FoundTributeRooms.open(good, "hard", SIZE, registries).orElseThrow().blob().ownerName());
        assertTrue(FoundTributeRooms.open(good, "easy", SIZE, registries).isEmpty());
        assertTrue(FoundTributeRooms.open(good, "hard", new Vec3i(11, 7, 13), registries).isEmpty());
        assertTrue(FoundTributeRooms.open(new Drawn(7, OWNER, "§cAlex", "hard", good.blob(), Map.of()), "hard", SIZE, registries).isEmpty());
        assertTrue(FoundTributeRooms.open(new Drawn(7, "../x", "Alex", "hard", good.blob(), Map.of()), "hard", SIZE, registries).isEmpty());
        assertTrue(FoundTributeRooms.open(new Drawn(7, OWNER, "Alex", "hard", "junk!", Map.of()), "hard", SIZE, registries).isEmpty());
    }

    @Test
    void keptInTheWorldAndReadBackTheSame(@TempDir Path dir) {
        FoundTributeRooms.Found found = FoundTributeRooms.open(drawn(room(leaky()), Map.of(HASH, "cd".repeat(32))), "hard", SIZE, registries).orElseThrow();
        FoundTributeRooms.write(dir, found);
        Map<Integer, FoundTributeRooms.Found> back = FoundTributeRooms.readAll(dir, Set.of(7, 8));
        assertEquals(Set.of(7), back.keySet());
        assertEquals(found.blob().snapshot(), back.get(7).blob().snapshot());
        assertEquals(found.photos(), back.get(7).photos());
        assertEquals(OWNER, back.get(7).blob().owner());
    }

    @Test
    void leavesOutEverybodyOnceAndNoMoreThanTheRelayTakes() {
        assertEquals(List.of("a", "b", "c"), FoundTributeRooms.exclude(List.of("a", "b"), List.of("b", "c")));
        List<String> many = java.util.stream.IntStream.range(0, 500).mapToObj(Integer::toString).toList();
        assertEquals(128, FoundTributeRooms.exclude(List.of("me"), many).size());
        assertEquals("me", FoundTributeRooms.exclude(List.of("me"), many).get(0));
    }

    // ---- the last death ----

    private static DeathStatsPacket death() {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("Bitey"));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(NonNullList.of(ItemStack.EMPTY, new ItemStack(Items.DIAMOND))));
        CompoundTag none = new CompoundTag();
        DeathStatsPacket empty = TributeRecap.decode(none, registries);
        return new DeathStatsPacket(7, 12, 345.5, 6000L, empty.containersOpened(), 1, 2, sword, ItemStack.EMPTY, box, ItemStack.EMPTY, ItemStack.EMPTY,
            3, 0, 0, 10.0, 20.0, 4L, 5L, 6.0, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0.0, 0.0,
            new DeathNarrative("secret question", "", "", "", "", "", "", "", "", "", "", ""), "You died", (byte) 0, null, List.of(), 0, List.of(), List.of(),
            0, 0, 0, 0, 0, 0, 0, 0, null);
    }

    @Test
    void aDeathTravelsAsNumbersAndGearAndNothingElse() {
        CompoundTag recap = TributeRecap.encode(death(), registries);
        assertFalse(recap.toString().contains("diamond"), "what the gear holds stays home");
        assertFalse(recap.toString().contains("secret") || recap.toString().contains("You died"));
        DeathStatsPacket back = TributeRecap.decode(recap, registries);
        assertEquals(7, back.mobKills());
        assertEquals(345.5, back.distanceBlocks());
        assertEquals(6000L, back.trainTimeTicks());
        assertTrue(back.mostUsedWeapon().is(Items.IRON_SWORD));
        assertFalse(back.mostUsedWeapon().has(DataComponents.CUSTOM_NAME), "what it is called stays home too");
        assertTrue(back.armorChest().is(Items.SHULKER_BOX));
        assertEquals(DeathNarrative.EMPTY, back.narrative());
        assertNull(back.echo());
        assertNotNull(LastDeathReports.decode(LastDeathReports.encode(back, registries), registries), "the TV can read it");
    }

    @Test
    void aStrangersNumbersAreNeverOutOfRange() {
        CompoundTag stats = new CompoundTag();
        stats.putInt("mobKills", -5);
        stats.putDouble("distanceBlocks", Double.NaN);
        stats.putDouble("damageDealt", Double.POSITIVE_INFINITY);
        CompoundTag recap = new CompoundTag();
        recap.put("stats", stats);
        DeathStatsPacket back = TributeRecap.decode(recap, registries);
        assertEquals(0, back.mobKills());
        assertEquals(0.0, back.distanceBlocks());
        assertEquals(0.0, back.damageDealt());
    }

    @Test
    void theRecapReachesTheTvOfTheRoomItCameWith() {
        CompoundTag tag = room(leaky());
        CompoundTag recap = TributeRecap.encode(death(), registries);
        recap.putString("message", "Alex was slain by Zombie");
        tag.put("recap", recap);
        TributeRoomBlob blob = FoundTributeRooms.open(drawn(tag, Map.of()), "hard", SIZE, registries).orElseThrow().blob();
        assertEquals("Alex was slain by Zombie", blob.reportMessage());
        assertEquals(7, LastDeathReports.decode(blob.report(), registries).mobKills());
    }

    @Test
    void kidModeShowsOnlyRoomsDrawnKidSafe() {
        assertTrue(FoundTributeRooms.shows(true, true));
        assertFalse(FoundTributeRooms.shows(false, true), "drawn for grown-ups, Kid mode on since");
        assertTrue(FoundTributeRooms.shows(false, false));
        assertTrue(FoundTributeRooms.shows(true, false));
    }

    @Test
    void whetherARoomWasDrawnKidSafeIsKeptInTheWorld(@TempDir Path dir) {
        FoundTributeRooms.Found kidSafe = FoundTributeRooms.open(drawn(room(leaky()), Map.of()), "hard", SIZE, registries, true).orElseThrow();
        FoundTributeRooms.write(dir, kidSafe);
        assertTrue(FoundTributeRooms.readAll(dir, Set.of(7)).get(7).kidSafe());
        FoundTributeRooms.Found grownUp = FoundTributeRooms.open(drawn(room(leaky()), Map.of()), "hard", SIZE, registries).orElseThrow();
        FoundTributeRooms.write(dir, grownUp);
        assertFalse(FoundTributeRooms.readAll(dir, Set.of(7)).get(7).kidSafe());
    }
}
