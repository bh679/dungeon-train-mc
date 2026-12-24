package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.DungeonTrain;

import java.util.Set;

/**
 * Bundled loot prefabs that release builds keep out of the editor's loot list.
 *
 * <p>These came in with player-built rooms rather than from the mod's author. The rooms that link
 * them still roll their loot: links are read by id on the server ({@link LootPrefabStore#load}),
 * never from the list sent to clients. Only the list entry goes.</p>
 *
 * <p>A dev build shows everything, and so does an install that saved its own prefab under one of
 * these ids: that copy is the player's, not the bundled one.</p>
 */
public final class HiddenLootPrefabs {

    /** Ids of the bundled prefabs to leave out. Each must still have a bundled file. */
    static final Set<String> IDS = Set.of(
        "end", "gamble", "mining2", "netherloot", "random_shyzt", "upsidedown");

    private static final String EXT = ".json";

    private HiddenLootPrefabs() {}

    /** Whether the loot prefab {@code id} is left out of the list this install sends to clients. */
    public static boolean isHidden(String id) {
        if (!IDS.contains(id)) return false;
        return decide(id, DungeonTrain.isDevBuild(), isUserTier(id));
    }

    /** The rule, free of the filesystem and the build. */
    static boolean decide(String id, boolean devBuild, boolean userTier) {
        return IDS.contains(id) && !devBuild && !userTier;
    }

    private static boolean isUserTier(String id) {
        return UserContentPaths.provenanceOf(LootPrefabStore.SUBDIR, id + EXT)
            == UserContentPaths.Provenance.USER;
    }
}
