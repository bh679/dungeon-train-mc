package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.narrative.FlowerTributePool;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageGenerationConfig;
import games.brennan.dungeontrain.train.CarriageGenerationMode;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.ContentsFlip;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A wipe in one dimension leaves the memorials of a train in another alone. */
final class MemorialRoomsWipeTest {

    private static final UUID RIDDEN = new UUID(1, 1);
    private static final UUID WIPED = new UUID(2, 2);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void clear() {
        MemorialRooms.clear();
    }

    @Test
    @DisplayName("Rooms and riders of the surviving train stay, the wiped train's go")
    void keepsTheSurvivor() throws ReflectiveOperationException {
        Map<GlobalPos, MemorialRoom> rooms = store("ROOMS");
        Map<UUID, MemorialCourse> courses = store("COURSES");
        GlobalPos kept = GlobalPos.of(Level.OVERWORLD, BlockPos.ZERO);
        rooms.put(kept, room(RIDDEN));
        rooms.put(GlobalPos.of(Level.NETHER, BlockPos.ZERO), room(WIPED));
        UUID rider = new UUID(3, 1);
        courses.put(rider, MemorialCourse.start(RIDDEN, 60));
        courses.put(new UUID(3, 2), MemorialCourse.start(WIPED, 60));

        MemorialRooms.retainTrains(Set.of(RIDDEN));

        assertEquals(Set.of(kept), rooms.keySet());
        assertEquals(Set.of(rider), courses.keySet());
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Map<K, V> store(String name) throws ReflectiveOperationException {
        Field f = MemorialRooms.class.getDeclaredField(name);
        f.setAccessible(true);
        return (Map<K, V>) f.get(null);
    }

    private static MemorialRoom room(UUID train) {
        MemorialRoom.Site site = new MemorialRoom.Site(train, 60, BlockPos.ZERO, CarriageVariant.custom("pen"),
            new CarriageDims(9, 7, 7), new CarriageGenerationConfig(CarriageGenerationMode.values()[0], 3, 1L), 0, false);
        FlowerTributePool.Book book = new FlowerTributePool.Book(1, 2L, "Steve", "Steve died", null, List.of());
        return new MemorialRoom(site, book, ContentsFlip.Flip.NONE, null, Map.of(), false, false);
    }
}
