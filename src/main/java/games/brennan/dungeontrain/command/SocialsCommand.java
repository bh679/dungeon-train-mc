package games.brennan.dungeontrain.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import games.brennan.dungeontrain.chat.OfficialSocials;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /socials [platform…]}: anyone posts Dungeon Train's official socials to everyone on this server, as
 * {@code <Name> YouTube@dungeontrain · TikTok@dungeontrain …}, each label a link to its account
 * ({@link OfficialSocials}). No words: all of them; {@code /socials tiktok twitch}: those.
 *
 * <p>The links are built here, so a player without DT's chat linker still gets them. Throttled so it can't flood
 * a server: once every {@link #SERVER_MS} for everyone and once every {@link #PLAYER_MS} per player; an operator
 * (the single-player host included) is never throttled and starts neither timer. Free of Free Play and hidden from
 * tab completion ({@code CommandAllowlist}, {@code HiddenCommands}).</p>
 */
public final class SocialsCommand {

    public static final String ROOT = "socials";
    static final long SERVER_MS = 60_000L;
    static final long PLAYER_MS = 5 * 60_000L;
    private static final String KEY = "command.dungeontrain.socials.";

    /** The throttle for one server: replaced whole when the server changes, so a new world starts fresh. */
    static final class Throttle {
        private final Map<UUID, Long> players = new HashMap<>();
        private long last = Long.MIN_VALUE;

        /** Milliseconds until {@code who} may ask again, or 0 (and the timers started) when they may now. */
        synchronized long waitMs(@Nullable UUID who, boolean exempt, long now) {
            if (exempt) return 0;
            long serverLeft = last == Long.MIN_VALUE ? 0 : last + SERVER_MS - now;
            Long mine = who == null ? null : players.get(who);
            long playerLeft = mine == null ? 0 : mine + PLAYER_MS - now;
            long left = Math.max(serverLeft, playerLeft);
            if (left > 0) return left;
            last = now;
            if (who != null) players.put(who, now);
            return 0;
        }
    }

    private static MinecraftServer throttledServer;
    private static Throttle throttle = new Throttle();

    private SocialsCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(ROOT)
            .requires(s -> true)
            .executes(ctx -> run(ctx.getSource(), null))
            .then(Commands.argument("platforms", StringArgumentType.greedyString())
                .executes(ctx -> run(ctx.getSource(), StringArgumentType.getString(ctx, "platforms")))));
    }

    private static int run(CommandSourceStack source, @Nullable String args) {
        List<OfficialSocials.Social> socials = OfficialSocials.parse(args);
        if (socials == null) {
            source.sendFailure(Component.translatable(KEY + "unknown", OfficialSocials.ids()));
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        long left = throttleFor(source.getServer()).waitMs(player == null ? null : player.getUUID(),
            source.hasPermission(2), System.currentTimeMillis());
        if (left > 0) {
            source.sendFailure(Component.translatable(KEY + "wait", waitText(left)));
            return 0;
        }
        source.getServer().getPlayerList().broadcastSystemMessage(message(source.getDisplayName(), socials), false);
        return socials.size();
    }

    private static synchronized Throttle throttleFor(MinecraftServer server) {
        if (server != throttledServer) {
            throttledServer = server;
            throttle = new Throttle();
        }
        return throttle;
    }

    /** {@code <Name> YouTube@dungeontrain · …}, each label a link. */
    static MutableComponent message(Component name, List<OfficialSocials.Social> socials) {
        MutableComponent out = Component.literal("<").append(name).append("> ");
        for (int i = 0; i < socials.size(); i++) {
            if (i > 0) out.append(Component.literal(OfficialSocials.SEPARATOR).withStyle(ChatFormatting.GRAY));
            out.append(link(socials.get(i)));
        }
        return out;
    }

    static MutableComponent link(OfficialSocials.Social social) {
        return Component.literal(social.label()).withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
            .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, social.url()))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(social.url()))));
    }

    /** {@code 1m 40s}, {@code 40s}. */
    static String waitText(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        long m = s / 60;
        return m > 0 ? m + "m " + (s % 60) + "s" : s + "s";
    }
}
