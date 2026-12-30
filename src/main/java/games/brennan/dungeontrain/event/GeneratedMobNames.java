package games.brennan.dungeontrain.event;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Mobs Adventure Item Names has just given a made-up name, and that name, until
 * {@link StreamViewerNameEvents} has decided whether a viewer's name replaces it.
 *
 * <p>In memory only, and weak: a mob that unloads is forgotten and keeps its name. Synchronized because
 * mobs spawned by world generation are named off the server thread.</p>
 */
public final class GeneratedMobNames {

    private static final Map<Mob, Component> NAMES = Collections.synchronizedMap(new WeakHashMap<>());

    private GeneratedMobNames() {}

    public static void remember(Mob mob, Component name) {
        NAMES.put(mob, name);
    }

    static void forget(Mob mob) {
        NAMES.remove(mob);
    }

    static Map<Mob, Component> snapshot() {
        synchronized (NAMES) {
            return new LinkedHashMap<>(NAMES);
        }
    }

    static void clear() {
        NAMES.clear();
    }
}
