package games.brennan.dungeontrain.trainperks.host;

import games.brennan.dungeonperks.client.perks.host.PerksClientHost;
import games.brennan.dungeonperks.client.perks.host.SkyHost;
import games.brennan.dungeonperks.perks.host.CarriageHost;
import games.brennan.dungeonperks.perks.host.HostLoader;
import games.brennan.dungeonperks.perks.host.HostMismatch;
import games.brennan.dungeonperks.perks.host.PerksHost;
import games.brennan.dungeontrain.client.trainperks.host.TrainPerksClientHost;
import games.brennan.dungeontrain.client.trainperks.host.TrainSkyHost;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Dungeon Perks asks the train everything through four hosts, named in {@code META-INF/services}. A missing one, or
 * one that lacks a method, switches perks off for every player (or stops loading, for PerksHost), so each must load
 * as the train's own class and answer everything. Renaming a host interface in Dungeon Perks breaks the services
 * file names here.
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

    @Test
    void everyHostAnswersEverythingThisDungeonPerksAsks() {
        for (Class<?> type : List.of(PerksHost.class, CarriageHost.class, PerksClientHost.class, SkyHost.class)) {
            assertEquals(Set.of(), HostLoader.gapsOf(type), type.getSimpleName());
        }
    }

    @Test
    void perksAreNotSwitchedOffByAMismatch() {
        assertFalse(HostMismatch.present());
    }
}
