package games.brennan.dungeontrain.trainperks.host;

import games.brennan.dungeonperks.client.perks.host.PerksClientHost;
import games.brennan.dungeonperks.client.perks.host.SkyHost;
import games.brennan.dungeonperks.perks.host.CarriageHost;
import games.brennan.dungeonperks.perks.host.HostLoader;
import games.brennan.dungeonperks.perks.host.PerksHost;
import games.brennan.dungeontrain.client.trainperks.host.TrainPerksClientHost;
import games.brennan.dungeontrain.client.trainperks.host.TrainSkyHost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Dungeon Perks asks the train everything through four hosts, named in {@code META-INF/services}. If one is not
 * found the mod falls back to its standalone host (perks on for everyone), so each must load as the train's own
 * class: not just any host. Renaming a host interface in Dungeon Perks breaks the services file names here.
 */
class TrainHostsTest {

    @Test
    void perksHostIsTheTrains() {
        assertEquals(TrainPerksHost.class, HostLoader.load(PerksHost.class).getClass());
    }

    @Test
    void carriageHostIsTheTrains() {
        assertEquals(TrainCarriageHost.class, HostLoader.load(CarriageHost.class).getClass());
    }

    @Test
    void perksClientHostIsTheTrains() {
        assertEquals(TrainPerksClientHost.class, HostLoader.load(PerksClientHost.class).getClass());
    }

    @Test
    void skyHostIsTheTrains() {
        assertEquals(TrainSkyHost.class, HostLoader.load(SkyHost.class).getClass());
    }
}
