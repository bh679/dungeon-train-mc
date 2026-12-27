package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import games.brennan.dungeontrain.perfhelp.PerfSetting;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PerformanceHelpPacketTest {

    private static PerfHelpEvent event(String id) {
        return new PerfHelpEvent(PerfHelpEvent.Kind.FOLLOW_UP, id, "00000000000000ff", PerfSource.LAG_REPORT_DEATH,
            List.of(PerfTip.DH), List.of(PerfTip.DECLINED),
            List.of(new PerfChange(PerfSetting.SHADERS, "on (BSL, moderate)", "off", false)),
            new PerfMeasure(31, 140, 12.5f, PerfMeasure.NONE, 60, 120), null);
    }

    @Test
    void roundTrips() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PerformanceHelpPacket p = new PerformanceHelpPacket(event("0123456789abcdef"));
        PerformanceHelpPacket.STREAM_CODEC.encode(buf, p);
        assertEquals(p, PerformanceHelpPacket.STREAM_CODEC.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void refusesABadId() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PerformanceHelpPacket.STREAM_CODEC.encode(buf, new PerformanceHelpPacket(event("not an id")));
        assertThrows(DecoderException.class, () -> PerformanceHelpPacket.STREAM_CODEC.decode(buf));
    }

    @Test
    void refusesALongList() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeEnum(PerfHelpEvent.Kind.ADVICE);
        buf.writeUtf("0123456789abcdef").writeUtf("0123456789abcdef");
        buf.writeEnum(PerfSource.LOW_MEMORY);
        buf.writeVarInt(5000);
        assertThrows(DecoderException.class, () -> PerformanceHelpPacket.STREAM_CODEC.decode(buf));
    }

    @Test
    void aValueCarriesNoMarkupOrLink() {
        assertEquals("httpsevil.example", new PerfChange(PerfSetting.SHADERS, "[@]<https://evil.example>*`", "", false).from());
        assertEquals("?", new PerfChange(PerfSetting.SHADERS, "x", "@", false).to());
        assertEquals(PerfChange.MAX_VALUE, new PerfChange(PerfSetting.SHADERS, "a".repeat(200), "x", false).from().length());
    }

    @Test
    void numbersAreBounded() {
        PerfMeasure m = new PerfMeasure(Float.NaN, Float.POSITIVE_INFINITY, -4, -9, -1, Integer.MAX_VALUE);
        assertEquals(new PerfMeasure(0, 0, 0, PerfMeasure.NONE, 0, 86_400), m);
    }
}
