package games.brennan.dungeontrain.client;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class VisibleSlotsTest {

    private static Slot slot(int index, boolean active) {
        return new Slot(new SimpleContainer(9), index, 0, 0) {
            @Override
            public boolean isActive() {
                return active;
            }
        };
    }

    @Test
    void dropsHiddenSlotsFromBothGroupsAndKeepsOrder() {
        Slot match = slot(0, true);
        Slot first = slot(1, true);
        Slot second = slot(2, true);

        Map<Boolean, List<Slot>> shown = VisibleSlots.only(Map.of(
            true, List.of(slot(3, false), match),
            false, List.of(first, slot(4, false), second)));

        assertEquals(List.of(match), shown.get(true));
        assertEquals(List.of(first, second), shown.get(false));
    }

    @Test
    void keepsBothGroupsWhenEverySlotIsHidden() {
        Map<Boolean, List<Slot>> shown = VisibleSlots.only(Map.of(
            true, List.of(), false, List.of(slot(0, false))));

        assertEquals(List.of(), shown.get(true));
        assertEquals(List.of(), shown.get(false));
    }
}
