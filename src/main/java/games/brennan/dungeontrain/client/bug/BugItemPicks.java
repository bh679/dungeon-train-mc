package games.brennan.dungeontrain.client.bug;

import java.util.List;

/** Discord Presence's survey screen, as DT extends it: the inventory slots picked for the bug report. */
public interface BugItemPicks {

    List<Integer> dungeontrain$pickedItems();
}
