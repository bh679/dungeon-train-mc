package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ClientModIntegrity;
import games.brennan.dungeontrain.cheat.ModFileFingerprint;
import games.brennan.dungeontrain.cheat.ModIds;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Client → server: what this client has installed, so a dedicated server can judge a guest's own
 * mods ({@link ClientModIntegrity}). Sent in parts, because a client-to-server payload is capped at
 * 32 KiB and a big modpack's file list is larger: {@code last} closes the report.
 *
 * <p>Everything here is the client's word and is bounded and checked before use: how many parts,
 * how many entries, how long each string, and that a hash looks like one.</p>
 *
 * @param first   this part starts a new report (anything half-received is dropped)
 * @param last    this part completes it
 * @param scanned the client's file scan had finished, so {@code files} is the whole list
 * @param mods    mod id and version pairs
 * @param files   one entry per installed mod file
 */
public record ClientModReportPacket(boolean first, boolean last, boolean scanned,
                                    List<Mod> mods, List<File> files) implements CustomPacketPayload {

    public record Mod(String id, String version) {}

    /** {@code carrierSha1} is empty for a file installed as itself. */
    public record File(String fileName, long size, String sha1, String carrierSha1, List<String> modIds) {}

    public static final int MAX_MODS_PER_PART = 150;
    public static final int MAX_FILES_PER_PART = 60;
    static final int MAX_PARTS = 64;
    static final int MAX_VERSION = 64;
    static final int MAX_FILE_NAME = 160;
    static final int MAX_IDS_PER_FILE = 48;
    private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");

    public static final Type<ClientModReportPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "client_mod_report"));

    public static final StreamCodec<FriendlyByteBuf, ClientModReportPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeBoolean(p.first);
            buf.writeBoolean(p.last);
            buf.writeBoolean(p.scanned);
            buf.writeVarInt(p.mods.size());
            for (Mod m : p.mods) {
                buf.writeUtf(m.id, ModIds.MAX_ID_LEN);
                buf.writeUtf(clip(m.version, MAX_VERSION), MAX_VERSION);
            }
            buf.writeVarInt(p.files.size());
            for (File f : p.files) {
                buf.writeUtf(clip(f.fileName, MAX_FILE_NAME), MAX_FILE_NAME);
                buf.writeVarLong(f.size);
                buf.writeUtf(f.sha1, 40);
                buf.writeUtf(f.carrierSha1, 40);
                buf.writeVarInt(f.modIds.size());
                for (String id : f.modIds) buf.writeUtf(id, ModIds.MAX_ID_LEN);
            }
        },
        buf -> {
            boolean first = buf.readBoolean();
            boolean last = buf.readBoolean();
            boolean scanned = buf.readBoolean();
            int modCount = bounded(buf.readVarInt(), MAX_MODS_PER_PART);
            List<Mod> mods = new ArrayList<>(modCount);
            for (int i = 0; i < modCount; i++) {
                mods.add(new Mod(buf.readUtf(ModIds.MAX_ID_LEN), buf.readUtf(MAX_VERSION)));
            }
            int fileCount = bounded(buf.readVarInt(), MAX_FILES_PER_PART);
            List<File> files = new ArrayList<>(fileCount);
            for (int i = 0; i < fileCount; i++) {
                String name = buf.readUtf(MAX_FILE_NAME);
                long size = buf.readVarLong();
                String sha1 = buf.readUtf(40);
                String carrier = buf.readUtf(40);
                int idCount = bounded(buf.readVarInt(), MAX_IDS_PER_FILE);
                List<String> ids = new ArrayList<>(idCount);
                for (int j = 0; j < idCount; j++) ids.add(buf.readUtf(ModIds.MAX_ID_LEN));
                files.add(new File(name, size, sha1, carrier, ids));
            }
            return new ClientModReportPacket(first, last, scanned, mods, files);
        });

    private static int bounded(int n, int max) {
        if (n < 0 || n > max) throw new io.netty.handler.codec.DecoderException("mod report part too large: " + n);
        return n;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Reports still arriving, by player. Server thread only, apart from the map itself. */
    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private static final class Pending {
        final Map<String, String> mods = new LinkedHashMap<>();
        final List<ModFileFingerprint> files = new ArrayList<>();
        int parts;
    }

    public static void handle(ClientModReportPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            UUID id = player.getUUID();
            if (packet.first) PENDING.remove(id);
            Pending pending = PENDING.computeIfAbsent(id, k -> new Pending());
            if (++pending.parts > MAX_PARTS) {
                PENDING.remove(id);
                return;
            }
            collect(packet, pending.mods, pending.files);
            if (!packet.last) return;
            PENDING.remove(id);
            ClientModIntegrity.onReport(player,
                new ClientModIntegrity.Report(packet.scanned, pending.mods, pending.files));
        });
    }

    /** Pure: add one part's well-formed entries. Anything malformed is left out, never guessed at. */
    static void collect(ClientModReportPacket packet, Map<String, String> mods, List<ModFileFingerprint> files) {
        for (Mod m : packet.mods) {
            if (ModIds.isValid(m.id)) mods.put(ModIds.normalise(m.id), m.version == null ? "" : m.version);
        }
        for (File f : packet.files) {
            if (f.sha1 == null || !SHA1.matcher(f.sha1).matches()) continue;
            String carrier = f.carrierSha1 != null && SHA1.matcher(f.carrierSha1).matches() ? f.carrierSha1 : null;
            List<String> ids = new ArrayList<>();
            for (String modId : f.modIds) {
                if (ModIds.isValid(modId)) ids.add(ModIds.normalise(modId));
            }
            files.add(new ModFileFingerprint(f.fileName, f.size, f.sha1, 0L, ids, List.of(), carrier, null));
        }
    }

    /** A player who left mid-report has nothing half-received kept for them. */
    public static void forget(UUID player) {
        PENDING.remove(player);
    }
}
