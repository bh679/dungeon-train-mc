package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModKeysLinkTest {

    @Test
    @DisplayName("TrashSlot matches all four of its keys and nothing else")
    void trashSlotKeys() {
        for (String key : new String[]{"key.trashslot.toggle", "key.trashslot.toggle_lock",
                "key.trashslot.delete", "key.trashslot.delete_all"}) {
            assertTrue(ModKeysLink.Target.TRASH_SLOT.matches(key), key);
        }
        assertFalse(ModKeysLink.Target.TRASH_SLOT.matches("key.inventory"));
        assertFalse(ModKeysLink.Target.TRASH_SLOT.matches(null));
    }

    @Test
    @DisplayName("Weapon Master matches only its one key, the same one DT unbinds on first launch")
    void weaponMasterKey() {
        assertTrue(ModKeysLink.Target.WEAPON_MASTER.matches(WeaponMasterCreativeKeyGate.KEY_NAME));
        assertFalse(ModKeysLink.Target.WEAPON_MASTER.matches("key.weaponmaster_ydm.other"));
    }
}
