package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.PerformanceHelpReport;
import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import games.brennan.dungeontrain.perfhelp.PerfSetting;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Client → server: the player was given performance advice, changed a setting after it, or has played long enough
 * to say how the game runs now. Everything in it is an enum, a number or a scrubbed setting value: a client has no
 * way to put its own words into the Discord post {@link PerformanceHelpReport} makes from it.
 */
public record PerformanceHelpPacket(PerfHelpEvent event) implements CustomPacketPayload {

    public static final Type<PerformanceHelpPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "performance_help"));

    public static final StreamCodec<FriendlyByteBuf, PerformanceHelpPacket> STREAM_CODEC =
        StreamCodec.of(PerformanceHelpPacket::encode, PerformanceHelpPacket::decode);

    private static final int ID_LENGTH = 16;

    private static void encode(FriendlyByteBuf buf, PerformanceHelpPacket p) {
        PerfHelpEvent e = p.event;
        buf.writeEnum(e.kind());
        buf.writeUtf(e.eventId(), ID_LENGTH);
        buf.writeUtf(e.watchId(), ID_LENGTH);
        buf.writeEnum(e.source());
        writeTips(buf, e.tips());
        writeTips(buf, e.clicked());
        buf.writeVarInt(e.changes().size());
        for (PerfChange c : e.changes()) {
            buf.writeEnum(c.setting());
            buf.writeUtf(c.from(), PerfChange.MAX_VALUE);
            buf.writeUtf(c.to(), PerfChange.MAX_VALUE);
            buf.writeBoolean(c.auto());
        }
        writeMeasure(buf, e.before());
        writeMeasure(buf, e.after());
    }

    private static PerformanceHelpPacket decode(FriendlyByteBuf buf) {
        PerfHelpEvent.Kind kind = buf.readEnum(PerfHelpEvent.Kind.class);
        String eventId = buf.readUtf(ID_LENGTH);
        String watchId = buf.readUtf(ID_LENGTH);
        if (!PerfHelpEvent.isId(eventId) || !PerfHelpEvent.isId(watchId)) throw new DecoderException("performance help with a bad id");
        PerfSource source = buf.readEnum(PerfSource.class);
        List<PerfTip> tips = readList(buf, b -> b.readEnum(PerfTip.class));
        List<PerfTip> clicked = readList(buf, b -> b.readEnum(PerfTip.class));
        List<PerfChange> changes = readList(buf, b -> new PerfChange(b.readEnum(PerfSetting.class),
            b.readUtf(PerfChange.MAX_VALUE), b.readUtf(PerfChange.MAX_VALUE), b.readBoolean()));
        return new PerformanceHelpPacket(new PerfHelpEvent(kind, eventId, watchId, source, tips, clicked, changes,
            readMeasure(buf), readMeasure(buf)));
    }

    private static void writeTips(FriendlyByteBuf buf, List<PerfTip> tips) {
        buf.writeVarInt(tips.size());
        for (PerfTip t : tips) buf.writeEnum(t);
    }

    private static <T> List<T> readList(FriendlyByteBuf buf, Function<FriendlyByteBuf, T> item) {
        int n = buf.readVarInt();
        if (n < 0 || n > PerfHelpEvent.MAX_LIST) throw new DecoderException("performance help lists " + n + " things");
        List<T> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(item.apply(buf));
        return out;
    }

    private static void writeMeasure(FriendlyByteBuf buf, PerfMeasure m) {
        buf.writeBoolean(m != null);
        if (m == null) return;
        buf.writeFloat(m.fps()).writeFloat(m.worstMs()).writeFloat(m.stutters()).writeFloat(m.tickMs());
        buf.writeVarInt(m.cap());
        buf.writeVarInt(m.seconds());
    }

    private static PerfMeasure readMeasure(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) return null;
        return new PerfMeasure(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PerformanceHelpPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) PerformanceHelpReport.accept(player, packet.event);
        });
    }
}
