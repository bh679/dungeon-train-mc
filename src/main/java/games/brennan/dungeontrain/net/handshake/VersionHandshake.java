package games.brennan.dungeontrain.net.handshake;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.GeneratedProtocolVersion;
import net.minecraft.ChatFormatting;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Dungeon Train's own version check at login, in place of NeoForge's.
 *
 * <p>NeoForge compares one string per channel and, when they differ, shows a table of channel ids
 * that names no version and no fix. So every Dungeon Train payload is registered on a fixed
 * channel version ({@link DungeonTrainNet#WIRE_VERSION}) and the real one, the hash of the packet
 * code ({@link DungeonTrainNet#PROTOCOL_VERSION}), is compared here, where both mod versions are
 * known and the refusal can say which side should update. NeoForge also refuses a payload type only
 * one side has, so every payload but the two hello ones is registered optional: a build with a new
 * packet still gets as far as this check.</p>
 *
 * <p>Order, all in the configuration phase and on the server thread:</p>
 * <ol>
 *   <li>{@link #onRegisterTasks}: the hello goes out at once, ahead of the registry sync, so a
 *       client that is then refused over a registry difference still knows the host's version.</li>
 *   <li>The client answers with {@link HelloReplyPacket}, whenever it gets to it.</li>
 *   <li>{@link Task} holds the login until that answer is in, and finishes only on an equal
 *       protocol version. Anything else disconnects. <strong>No answer, no join</strong>: the task
 *       never finishes by itself, so a layout mismatch cannot reach the play phase.</li>
 * </ol>
 *
 * <p>{@link StreamCodec} is named here so that {@code scripts/net/protocol-version.py} counts this
 * file as packet code: changing the check changes the protocol version.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VersionHandshake {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String KEY = "gui.dungeontrain.version_mismatch.";

    /** Don't tell the host about the same refused player more often than this. */
    private static final long NOTICE_GAP_MS = 30_000L;

    /** One entry per login in flight; server thread only. Weak, so a dropped connection needs no cleanup. */
    private static final Map<Connection, Login> LOGINS = new WeakHashMap<>();
    private static final Map<String, Long> LAST_NOTICE = new LinkedHashMap<>();

    private VersionHandshake() {}

    /** What one login has so far: the client's answer, and whether the task is waiting for it. */
    private record Login(HelloReplyPacket reply, boolean waiting) {}

    /** The mod version this side runs, as {@code mods.toml} has it. */
    public static String localModVersion() {
        return ModList.get().getModContainerById(DungeonTrain.MOD_ID)
            .map(c -> c.getModInfo().getVersion().toString())
            .orElse(VersionVerdict.UNKNOWN);
    }

    /** This build's per-file packet fingerprints. */
    public static Map<String, String> localFingerprints() {
        String[] flat = GeneratedProtocolVersion.FINGERPRINTS;
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < flat.length; i += 2) {
            out.put(flat[i], flat[i + 1]);
        }
        return out;
    }

    public static HelloPacket localHello() {
        return new HelloPacket(localModVersion(), DungeonTrainNet.PROTOCOL_VERSION, localFingerprints(), new byte[0]);
    }

    /** Ahead of every other Dungeon Train login task: those may use packets the other build lacks. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRegisterTasks(RegisterConfigurationTasksEvent event) {
        ServerConfigurationPacketListener listener = event.getListener();
        if (!listener.hasChannel(HelloPacket.TYPE) || !listener.hasChannel(HelloReplyPacket.TYPE)) {
            // NeoForge already refuses a client without our channels; this is the belt to that brace.
            LOGGER.warn("[DungeonTrain] Version handshake: client has no hello channel, refusing the login.");
            listener.disconnect(Component.translatable(KEY + "reason.same", localModVersion()));
            return;
        }
        LOGINS.put(listener.getConnection(), new Login(null, false));
        listener.send(localHello());
        event.register(new Task(listener));
    }

    /** Holds the login until the client's answer is in. See the class comment for why it never times in. */
    record Task(ServerConfigurationPacketListener listener) implements ICustomConfigurationTask {

        static final ConfigurationTask.Type TYPE =
            new ConfigurationTask.Type(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "version_handshake").toString());

        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            Connection connection = listener.getConnection();
            Login login = LOGINS.get(connection);
            if (login != null && login.reply() != null) {
                decide(listener, login.reply());
            } else {
                LOGINS.put(connection, new Login(null, true));
            }
        }

        @Override
        public ConfigurationTask.Type type() {
            return TYPE;
        }
    }

    /** Server: the client's answer. Decided now if the task is already waiting, kept for it otherwise. */
    static void onReply(HelloReplyPacket reply, IPayloadContext ctx) {
        if (!(ctx.listener() instanceof ServerConfigurationPacketListener listener)) return;
        Connection connection = listener.getConnection();
        Login login = LOGINS.get(connection);
        if (login == null || login.reply() != null) return; // not a login we started, or a second answer
        if (login.waiting()) {
            decide(listener, reply);
        } else {
            LOGINS.put(connection, new Login(reply, false));
        }
    }

    private static void decide(ServerConfigurationPacketListener listener, HelloReplyPacket reply) {
        LOGINS.remove(listener.getConnection());
        String hostVersion = localModVersion();
        VersionVerdict verdict = VersionVerdict.of(
            reply.modVersion(), reply.protocol(), hostVersion, DungeonTrainNet.PROTOCOL_VERSION);
        if (verdict.matches()) {
            listener.finishCurrentTask(Task.TYPE);
            return;
        }
        String name = playerName(listener);
        List<String> differing = VersionVerdict.cleanNames(reply.differing());
        LOGGER.warn("[DungeonTrain] Refused {}: they have Dungeon Train {} (protocol {}), this side has {} (protocol {}). "
                + "Outcome {}. Packet files that differ: {}",
            name, verdict.joinerVersion(), VersionVerdict.clean(reply.protocol()), hostVersion,
            DungeonTrainNet.PROTOCOL_VERSION, verdict.outcome(), differing.isEmpty() ? "(none reported)" : differing);
        tellOperators(name, verdict);
        listener.disconnect(reason(verdict));
    }

    /** What the refused player reads if their client does not put its own screen up. */
    static Component reason(VersionVerdict verdict) {
        String joiner = "v" + verdict.joinerVersion();
        String host = "v" + verdict.hostVersion();
        return switch (verdict.outcome()) {
            case JOINER_BEHIND -> Component.translatable(KEY + "reason.behind", joiner, host);
            case JOINER_AHEAD -> Component.translatable(KEY + "reason.ahead", joiner, host);
            default -> Component.translatable(KEY + "reason.same", joiner);
        };
    }

    /** What the host reads: who was turned away and which of the two should update. */
    static Component hostNotice(String name, VersionVerdict verdict) {
        String joiner = "v" + verdict.joinerVersion();
        String host = "v" + verdict.hostVersion();
        Component text = switch (verdict.outcome()) {
            case JOINER_BEHIND -> Component.translatable(KEY + "host.behind", name, joiner, host);
            case JOINER_AHEAD -> Component.translatable(KEY + "host.ahead", name, joiner, host);
            default -> Component.translatable(KEY + "host.same", name, joiner);
        };
        return text.copy().withStyle(ChatFormatting.YELLOW);
    }

    /** The world's owner (LAN, Essential) and any operator online hear about it; a console has the log line. */
    private static void tellOperators(String name, VersionVerdict verdict) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        long now = System.currentTimeMillis();
        LAST_NOTICE.values().removeIf(at -> now - at > NOTICE_GAP_MS);
        if (LAST_NOTICE.putIfAbsent(name, now) != null) return;
        Component notice = hostNotice(name, verdict);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (server.isSingleplayerOwner(player.getGameProfile()) || server.getPlayerList().isOp(player.getGameProfile())) {
                player.sendSystemMessage(notice);
            }
        }
    }

    private static String playerName(ServerConfigurationPacketListener listener) {
        if (listener instanceof ServerConfigurationPacketListenerImpl impl && impl.getOwner() != null) {
            String name = impl.getOwner().getName();
            if (name != null && !name.isBlank()) return name;
        }
        return "A player";
    }
}
