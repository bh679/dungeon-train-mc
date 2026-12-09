package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModHotkeyToggleTest {

    @Test
    @DisplayName("TrashSlot matches all four of its keys and nothing else")
    void trashSlotKeys() {
        for (String key : new String[]{"key.trashslot.toggle", "key.trashslot.toggle_lock",
                "key.trashslot.delete", "key.trashslot.delete_all"}) {
            assertTrue(ModHotkeyToggle.Target.TRASH_SLOT.matches(key), key);
        }
        assertFalse(ModHotkeyToggle.Target.TRASH_SLOT.matches("key.inventory"));
        assertFalse(ModHotkeyToggle.Target.TRASH_SLOT.matches(null));
    }

    @Test
    @DisplayName("Ragdoll and Weapon Master match only their one key, the same ones DT unbinds on first launch")
    void singleKeys() {
        assertTrue(ModHotkeyToggle.Target.RAGDOLL.matches(RagdollKeybindDefault.RAGDOLL_KEY_NAME));
        assertFalse(ModHotkeyToggle.Target.RAGDOLL.matches(RagdollKeybindDefault.RAGDOLL_KEY_NAME + "_other"));
        assertTrue(ModHotkeyToggle.Target.WEAPON_MASTER.matches(WeaponMasterCreativeKeyGate.KEY_NAME));
        assertFalse(ModHotkeyToggle.Target.WEAPON_MASTER.matches("key.weaponmaster_ydm.other"));
    }
}
