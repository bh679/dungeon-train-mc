package games.brennan.dungeontrain.event;

import games.brennan.adventureitemnames.api.NameComposer;
import games.brennan.dungeontrain.narrative.AinBackerOverlay;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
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

    private static final ResourceLocation MOB_NAME = ResourceLocation.fromNamespaceAndPath("adventureitemnames", "mob_name");
    private static final ResourceLocation PLAYER_MOB_NAME = ResourceLocation.fromNamespaceAndPath("adventureitemnames", "playermob_name");
    /** Enough: about one made-up name in a thousand has a viewer in it. */
    private static final int REMAKES = 8;

    private static final Map<Mob, Component> NAMES = Collections.synchronizedMap(new WeakHashMap<>());

    private GeneratedMobNames() {}

    /**
     * {@code mob} was just given the made-up {@code name}. A made-up title can borrow item text, which may name
     * a viewer; a viewer is on one mob a stream and never as part of a longer name, so such a name is made again.
     */
    public static void accept(Mob mob, Component name, RandomSource rng) {
        Component clean = name;
        for (int i = 0; i < REMAKES && AinBackerOverlay.namesStreamViewer(clean.getString()); i++) {
            String again = NameComposer.composeChainPreview(mob instanceof PlayerMobEntity ? PLAYER_MOB_NAME : MOB_NAME, rng);
            if (again != null && !again.isBlank()) clean = Component.literal(again).withStyle(name.getStyle());
        }
        if (clean != name) mob.setCustomName(clean);
        NAMES.put(mob, clean);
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
