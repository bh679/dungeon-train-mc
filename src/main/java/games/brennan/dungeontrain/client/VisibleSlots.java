package games.brennan.dungeontrain.client;

import net.minecraft.world.inventory.Slot;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Drops the slots a screen is not showing. A menu can hold more slots than it draws: Edible Backpacks always adds
 * all 108 of its slots, and the locked or closed ones are only inactive ({@link Slot#isActive()}).
 */
public final class VisibleSlots {

    private VisibleSlots() {}

    /** The same groups without their hidden slots, in the same order. The given map and lists are left alone. */
    public static Map<Boolean, List<Slot>> only(Map<Boolean, List<Slot>> groups) {
        return groups.entrySet().stream().collect(Collectors.toUnmodifiableMap(
            Map.Entry::getKey,
            group -> group.getValue().stream().filter(Slot::isActive).toList()));
    }
}
