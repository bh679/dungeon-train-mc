package games.brennan.dungeontrain.train;

import com.google.gson.JsonObject;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Rooms that used to have no guaranteed light carry a torch against the block above a door. The torch
 * has to sit in the template itself: a cell the variants sidecar also names is re-rolled on every
 * stamp, so the light would no longer be certain.
 */
class RoomDoorTorchTest {

    /** Height and depth of the cell in front of the block above a door, in a room's own coordinates. */
    private static final int TORCH_Y = 2;
    private static final int TORCH_Z = 2;

    private static final String TORCH = """
        alley armor12 bed2 bed3 bedbooks bedhigh blaze bookroom books2 cagedzombie camp cave cherry
        collums craft2 craftcraft craftingmaze crafty crates crates2 creeper creeper_badlands
        creeper_bamboo creeper_beach creeper_cave creeper_dark_oak creeper_desert creeper_deserttemple
        creeper_dripstone creeper_hills creeper_jungle creeper_savannah creeper_spruce default
        default_full enemies enemies2 enemies3 enemies_group enemies_path enemies_walled enemiesgroup2
        fishing hiddenbed ironarmor ironarmorfull ironhelm ironhelm2 kitchen lounge maze10 maze12wall
        maze7 maze8 maze9 minerzombs minger nature new passanger piglin piglin2 piglings piglingtrader2
        pillager pinglings2 pistonoff pistonwall prison_broken savanaledge seating skeleton skeleton2
        slimes smirth2 spiders swamp table things tntfull treeenemies trees tribute tripwire tv tv2 tv3
        tv4 tv5 twotvs well zombie zombie4 zombiejail zombieroom zombieroom2 zombieroom3 zombiesroom3
        """;

    /** Too dim to melt ice or snow. Never in a piglin room: piglins run from it. */
    private static final String SOUL = """
        amberslime betternether creekingroom creeper_mushroom creeper_snowy crimszomb crystal dark deep
        deepdarktrain deeper deeper2 deeper3 dungeonchest enderbooks endslime endtower evoker2 forrest
        icefeature icey lakeslime mossslime nagaspawn oblisk raveroom respawnanchor sculkmobs shulker
        winterskeleton witherreal
        """;

    private static final String COPPER = """
        trailvault4 vindicator weaponssmith
        """;

    @Test
    void everyRoomKeepsATorchAboveADoor() throws IOException {
        List<String> dark = new ArrayList<>();
        for (String rooms : List.of(TORCH, SOUL, COPPER)) {
            for (String id : rooms.trim().split("\\s+")) {
                if (!hasDoorTorch(id)) dark.add(id);
            }
        }
        assertEquals(List.of(), dark, "rooms with no fixed torch above either door");
    }

    private static boolean hasDoorTorch(String id) throws IOException {
        Path contents = contentsDir();
        CompoundTag nbt = NbtIo.readCompressed(contents.resolve(id + ".nbt"), NbtAccounter.unlimitedHeap());
        int farX = nbt.getList("size", Tag.TAG_INT).getInt(0) - 1;
        ListTag palette = nbt.getList("palette", Tag.TAG_COMPOUND);
        Path sidecar = contents.resolve(id + ".variants.json");
        JsonObject rolled = Files.exists(sidecar)
            ? JsonParser.parseString(Files.readString(sidecar)).getAsJsonObject().getAsJsonObject("variants")
            : new JsonObject();
        for (Tag t : nbt.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag block = (CompoundTag) t;
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            int x = pos.getInt(0);
            if ((x != 0 && x != farX) || pos.getInt(1) != TORCH_Y || pos.getInt(2) != TORCH_Z) continue;
            CompoundTag state = palette.getCompound(block.getInt("state"));
            String wantFacing = x == 0 ? "east" : "west";
            if (state.getString("Name").endsWith("wall_torch")
                && wantFacing.equals(state.getCompound("Properties").getString("facing"))
                && !rolled.has(x + "," + TORCH_Y + "," + TORCH_Z)) return true;
        }
        return false;
    }

    private static Path contentsDir() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("gradle.properties"))) dir = dir.getParent();
        if (dir == null) throw new IllegalStateException("repo root not found");
        return dir.resolve("src/main/resources/data/dungeontrain/contents");
    }
}
