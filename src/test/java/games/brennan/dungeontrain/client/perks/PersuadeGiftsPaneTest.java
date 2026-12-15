package games.brennan.dungeontrain.client.perks;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.perks.effects.trader.PersuadeGifts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The gifts menu's faces against the perk's gift groups, and how they wrap. */
final class PersuadeGiftsPaneTest {

    private static final Path MOBS = Path.of(System.getProperty("dungeontrain.test.repoDir", "."))
        .resolve("src/main/resources/data/dungeontrain/tags/entity_type/persuade");

    private static Set<String> mobs(String group) throws IOException {
        Set<String> out = new HashSet<>();
        String json = Files.readString(MOBS.resolve(group + ".json"), StandardCharsets.UTF_8);
        for (JsonElement e : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("values")) {
            out.add(e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString());
        }
        return out;
    }

    @Test
    @DisplayName("every gift group has one face, in order, of a mob that takes its gifts")
    void everyGroupHasAFace() throws IOException {
        assertEquals(PersuadeGifts.GROUP_NAMES, MobFaces.ALL.stream().map(MobFaces.Face::group).toList());
        for (MobFaces.Face f : MobFaces.ALL) {
            // by name, or through vanilla's tag of the same name (#minecraft:skeletons)
            Set<String> in = mobs(f.group());
            assertTrue(in.contains(f.mob().toString()) || in.contains("#minecraft:" + f.group()), f.mob() + " is not in " + f.group());
        }
        assertEquals(MobFaces.ALL.size(), MobFaces.ALL.stream().map(MobFaces.Face::mob).collect(Collectors.toSet()).size());
    }

    @Test
    @DisplayName("zombified piglins and crimson walkers are zombies too, so meat is listed with their own gifts")
    void sharedMobsTakeBoth() throws IOException {
        assertTrue(mobs("zombies").containsAll(List.of("minecraft:zombified_piglin", "luminous_monsters:crimson_walker")));
    }

    @Test
    @DisplayName("no face patch reaches past its texture or its face")
    void patchesFit() {
        for (MobFaces.Face f : MobFaces.ALL) {
            for (MobFaces.Layer l : f.layers()) {
                assertTrue(l.u() + l.w() <= l.texW() && l.v() + l.h() <= l.texH(), f.group());
                assertTrue(l.dx() + l.w() <= f.w() && l.dy() + l.h() <= f.h(), f.group());
            }
        }
    }

    @Test
    @DisplayName("faces share a row when they fit, else split into even rows")
    void columnsWrapEvenly() {
        assertEquals(25, PersuadeGiftsPane.columns(25, 25 * PersuadeGiftsPane.CELL));
        assertEquals(13, PersuadeGiftsPane.columns(25, 25 * PersuadeGiftsPane.CELL - 1));
        assertEquals(13, PersuadeGiftsPane.columns(25, 320 - 19)); // the narrowest screen: still two rows
    }
}
