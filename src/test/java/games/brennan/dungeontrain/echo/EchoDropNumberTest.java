package games.brennan.dungeontrain.echo;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The drop number on an echo's gear: waits, is written once, and is replaced by the next drop. */
final class EchoDropNumberTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void waitsThenCarriesTheNumber() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        UUID claim = UUID.randomUUID();
        EchoDropNumber.await(sword, claim);
        assertEquals(claim, EchoDropNumber.pendingClaim(sword).orElseThrow());
        assertEquals(OptionalInt.empty(), EchoDropNumber.serialOf(sword));
        EchoDropNumber.stamp(sword, 4);
        assertEquals(OptionalInt.of(4), EchoDropNumber.serialOf(sword));
        assertTrue(EchoDropNumber.pendingClaim(sword).isEmpty());
    }

    @Test
    void theNextDropForgetsTheOldNumber() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        EchoDropNumber.stamp(sword, 4);
        EchoDropNumber.await(sword, UUID.randomUUID());
        assertEquals(OptionalInt.empty(), EchoDropNumber.serialOf(sword));
        EchoDropNumber.clear(sword);
        assertTrue(EchoDropNumber.pendingClaim(sword).isEmpty());
        assertNull(sword.get(DataComponents.CUSTOM_DATA), "nothing left behind");
    }

    @Test
    void onlyGearThatDoesNotStack() {
        assertTrue(EchoDropNumber.eligible(new ItemStack(Items.DIAMOND_SWORD)));
        assertTrue(EchoDropNumber.eligible(new ItemStack(Items.ELYTRA)));
        assertFalse(EchoDropNumber.eligible(new ItemStack(Items.BREAD)));
        assertFalse(EchoDropNumber.eligible(new ItemStack(Items.ARROW)));
        assertFalse(EchoDropNumber.eligible(ItemStack.EMPTY));
    }
}
