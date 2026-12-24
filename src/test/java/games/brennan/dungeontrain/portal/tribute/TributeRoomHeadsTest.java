package games.brennan.dungeontrain.portal.tribute;

import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.world.item.component.ResolvableProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whose face a tribute room's heads wear. */
class TributeRoomHeadsTest {

    private static final UUID ID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    @DisplayName("A dashless owner id reads back as the uuid the room was saved under")
    void dashlessParses() {
        assertEquals(ID, TributeRoomHeads.parseDashless("123e4567e89b12d3a456426614174000"));
        assertEquals(ID, TributeRoomHeads.parseDashless(ID.toString()));
        assertNull(TributeRoomHeads.parseDashless("not-an-id"));
        assertNull(TributeRoomHeads.parseDashless(null));
    }

    @Test
    @DisplayName("An offline owner's head carries their name and uuid for the skull to resolve")
    void lazyProfileCarriesIdentity() {
        ResolvableProfile p = TributeRoomHeads.lazy(ID, "Wren");
        assertEquals(Optional.of("Wren"), p.name());
        assertEquals(Optional.of(ID), p.id());
        assertTrue(p.properties().isEmpty());
    }

    @Test
    @DisplayName("A name that is not a username leaves the head untitled, never un-faced")
    void badNameStaysUntitled() {
        ResolvableProfile p = TributeRoomHeads.lazy(ID, "not a name!");
        assertTrue(p.name().isEmpty());
        assertEquals(Optional.of(ID), p.id());
    }

    /** A head as a live skin dresses it: titled with the name, its id made from the skin and not the player's. */
    private static ResolvableProfile skinned(String name) {
        PropertyMap textures = new PropertyMap();
        textures.put("textures", new Property("textures", "e30="));
        return new ResolvableProfile(Optional.ofNullable(name), Optional.of(new UUID(1, 2)), textures);
    }

    @Test
    @DisplayName("A blank head gets the owner's face")
    void blankHeadIsDressed() {
        assertTrue(TributeRoomHeads.isOwnersToDress(null, ID, "Wren", "Wren"));
        ResolvableProfile empty = new ResolvableProfile(Optional.empty(), Optional.empty(), new PropertyMap());
        assertTrue(TributeRoomHeads.isOwnersToDress(empty, ID, "Wren", "Wren"));
    }

    @Test
    @DisplayName("The owner's own head is dressed again, so it follows their skin and their name")
    void ownersHeadIsDressedAgain() {
        assertTrue(TributeRoomHeads.isOwnersToDress(TributeRoomHeads.lazy(ID, null), ID, "", null));
        assertTrue(TributeRoomHeads.isOwnersToDress(skinned("wren"), ID, "Wren", "Wren"));
        assertTrue(TributeRoomHeads.isOwnersToDress(skinned("Wren"), ID, "Wren", "Robin"), "saved under the old name");
        assertTrue(TributeRoomHeads.isOwnersToDress(skinned("Robin"), ID, "Wren", "Robin"), "already under the new name");
    }

    @Test
    @DisplayName("Another player's head, or a custom nameless one, keeps its face")
    void otherHeadsAreKept() {
        assertFalse(TributeRoomHeads.isOwnersToDress(skinned("Robin"), ID, "Wren", "Wren"));
        assertFalse(TributeRoomHeads.isOwnersToDress(skinned("Robin"), ID, "", null), "owner's name unknown");
        assertFalse(TributeRoomHeads.isOwnersToDress(skinned(null), ID, "Wren", "Wren"));
        assertFalse(TributeRoomHeads.isOwnersToDress(TributeRoomHeads.lazy(new UUID(3, 4), "Robin"), ID, "Wren", "Wren"));
    }
}
