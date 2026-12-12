package games.brennan.dungeontrain.world;

/** Test access to a fresh {@link DungeonTrainWorldData} from other packages. */
public final class WorldDataFixtures {

    private WorldDataFixtures() {}

    public static DungeonTrainWorldData fresh() {
        return DungeonTrainWorldData.createDefault();
    }
}
