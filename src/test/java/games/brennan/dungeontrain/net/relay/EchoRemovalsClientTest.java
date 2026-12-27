package games.brennan.dungeontrain.net.relay;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EchoRemovalsClientTest {

    private static final UUID PLAYER = new UUID(2, 2);

    private static CompoundTag life() {
        CompoundTag tag = new CompoundTag();
        tag.putString("CustomName", "Echo");
        tag.putInt("Health", 5);
        return tag;
    }

    private static String entry(String player, String snapshot) {
        return "{\"playerId\":\"" + player + "\",\"snapshot\":\"" + snapshot + "\"}";
    }

    private static String encoded() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(life(), out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    @Test
    void readsAListedLife() throws IOException {
        assertEquals(List.of(new EchoRemovalsClient.Life(PLAYER, life())),
            EchoRemovalsClient.parse("{\"ok\":true,\"lives\":[" + entry(PLAYER.toString(), encoded()) + "]}"));
    }

    @Test
    void skipsBrokenEntriesAndKeepsTheRest() throws IOException {
        String body = "{\"lives\":[" + entry("not-a-uuid", encoded()) + "," + entry(PLAYER.toString(), "!!")
            + "," + entry(PLAYER.toString(), "AAAA") + ",7,{}," + entry(PLAYER.toString(), encoded()) + "]}";
        assertEquals(1, EchoRemovalsClient.parse(body).size());
    }

    @Test
    void aBrokenAnswerIsAnEmptyList() {
        for (String body : new String[] {"", "null", "[]", "{}", "<html>", "{\"lives\":7}", "{\"ok\":true,\"lives\":[]}"}) {
            assertEquals(List.of(), EchoRemovalsClient.parse(body), body);
        }
    }
}
