package games.brennan.dungeontrain.trader.consign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SellerTextTest {

    @Test
    void formattingCodesGo() {
        assertEquals("red bold text", SellerText.plain("§cred §lbold§r text"));
        assertEquals("obfuscated", SellerText.plain("§kobfuscated"));
    }

    @Test
    void aLoneSectionSignGoes() {
        assertEquals("price 5", SellerText.plain("price 5§"));
        assertEquals("ab", SellerText.plain("a§§b"));
    }

    @Test
    void plainTextIsUntouched() {
        assertEquals("food or arrows", SellerText.plain("food or arrows"));
        assertNull(SellerText.plain(null));
    }

    @Test
    void aNoteIsCleanedBeforeItIsCapped() {
        assertEquals("food", ConsignmentActions.cleanNote(" §afood "));
        assertNull(ConsignmentActions.cleanNote("§a§b"));
        assertEquals(ConsignmentActions.MAX_NOTE,
            ConsignmentActions.cleanNote("§c".repeat(50) + "x".repeat(400)).length());
    }
}
