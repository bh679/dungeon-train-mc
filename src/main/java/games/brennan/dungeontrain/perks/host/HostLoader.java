package games.brennan.dungeontrain.perks.host;

import java.util.ServiceLoader;

/** Finds the one host of a kind, named in {@code META-INF/services}. */
public final class HostLoader {

    private HostLoader() {}

    /** The host for {@code type}; throws when none is installed, since perks can't answer without one. */
    public static <T> T load(Class<T> type) {
        return ServiceLoader.load(type, type.getClassLoader()).findFirst()
            .orElseThrow(() -> new IllegalStateException("[DungeonTrain] no perks host for " + type.getName()));
    }
}
