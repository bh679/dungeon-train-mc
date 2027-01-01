package games.brennan.dungeontrain.cheat;

import com.mojang.brigadier.ParseResults;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.Locale;
import java.util.Set;

/**
 * Classifies a player-run command as cheat-tainting or not, by <b>allowlist</b>:
 * anything not explicitly allowed taints the run. This auto-covers every vanilla
 * cheat command ({@code /gamemode}, {@code /give}, {@code /tp}, {@code /effect},
 * …) and any future ones without enumerating them.
 *
 * <p>Allowed (clean):
 * <ul>
 *   <li>Dungeon Train: {@code cinematic} (on-rails intro replay) and {@code debug} (operator
 *       only, and an operator's world is Free Play already; from the server side only its
 *       reporting leaves stay clean, see {@link #SERVER_DT_DEBUG_READONLY}), plus the read-only {@code narrative list} / {@code narrative progress}. The
 *       editor-authoring commands ({@code editor}, {@code save}, {@code reset},
 *       {@code package}, {@code export}, {@code import}) are dev tools and
 *       <b>taint</b> — as does {@code cinematographer} (a free-fly spectator
 *       camera).</li>
 *   <li>Vanilla permission-0 social/info: {@code help}, {@code me},
 *       {@code msg}/{@code tell}/{@code w}, {@code teammsg}/{@code tm},
 *       {@code trigger}, {@code list}.</li>
 *   <li>{@code playanimation} and {@code stopsound}: purely cosmetic,
 *       no gameplay effect.</li>
 *   <li>{@code advancement revoke @s everything} <b>exactly</b>: wiping your own slate
 *       destroys progress and can never create it. Every other {@code /advancement} form
 *       taints — {@code grant}, {@code set}, a partial revoke, and any target but
 *       {@code @s} (you may only ever clear yourself, never someone else).</li>
 * </ul>
 *
 * <p>The classifier works off the raw command string so command aliases
 * (e.g. {@code /dt} for {@code /dungeontrain}) and namespaced ids
 * (e.g. {@code minecraft:give}) are handled uniformly, and so the core rule is
 * unit-testable without constructing Brigadier parse trees.</p>
 */
public final class CommandAllowlist {

    private static final Set<String> DT_ROOTS = Set.of("dungeontrain", "dt");

    /**
     * Dungeon Train subcommands that don't taint a run. Deliberately minimal: only the on-rails
     * {@code cinematic} intro replay and the {@code debug} tooling. {@code debug} is NOT read-only: a player
     * only reaches it as an operator (Free Play already), and the server side is held to
     * {@link #SERVER_DT_DEBUG_READONLY} instead. The editor/authoring
     * (and {@code server}, which shows an owner the server's mode and kick counts: {@code LiveServerCommand})
     * commands ({@code editor}, {@code save}, {@code reset}, {@code package}, and the
     * {@code export}/{@code import} nested under {@code editor}) are <b>not</b> here — they are
     * dev/authoring tools, so running one taints the run. In practice authoring happens in creative
     * (already Free Play), so the editor UI's own commands early-return in
     * {@code CheatDetectionEvents.onCommand}; the taint only bites when one is run from a clean run.

     */
    private static final Set<String> DT_ALLOWED_SUBS = Set.of("cinematic", "debug", "server");

    /**
     * The words of {@code /perks} and {@code /dungeontrain perks} that only pick how a cosmic apple shows
     * the perks ({@code perks/PerkDisplayMode} ids; {@code CommandAllowlistTest} keeps them in step).
     * Choosing a view gives nothing, so these never taint; every other {@code perks} form does
     * ({@code grant}, {@code revoke}, {@code points}).
     */
    static final Set<String> PERK_DISPLAY_WORDS = Set.of("2d", "3d", "sky", "auto");

    /** Read-only {@code narrative} subcommands (the rest of the tree taints). */
    private static final Set<String> NARRATIVE_READONLY = Set.of("list", "progress");

    /**
     * Non-DT-namespaced roots that don't taint a run: vanilla permission-0
     * social/info commands everyone may run, plus benign "end / reset the run"
     * actions — {@code /new-world} (the dev world-roll command) and bare
     * {@code /kill} (self-kill only — see {@link #isAllowed}). {@code /feedback}
     * and {@code /bug} (player feedback / bug-report submission) are also exempt,
     * as are the config-restore actions {@code /fixaisconfig} and {@code /fixconfig}
     * — putting the config back the way it shipped is the opposite of cheating, so
     * the fix must never taint the run it repairs.
     * {@code /playanimation} and {@code /stopsound} (cosmetic, no gameplay
     * effect) are exempt too. {@code /customcontent} is exempt because
     * turning custom editor content OFF gives a player nothing, and turning it ON
     * asks its own Free Play question ({@code CustomContentCommand}). {@code /weather} is deliberately <b>not</b>
     * exempt — unlike a dedicated server, DT's Free Play system relies on
     * cheat commands actually reaching a normal player (see the class
     * javadoc), so weather changes still need to gate behind the Free Play
     * confirmation like {@code /gamemode} and {@code /give} do.
     * {@code /dtbackup} and {@code /dtrestore} are exempt on the same principle: backing up your
     * own builds, or putting back builds a modpack update deleted, is recovering what you already
     * had. Neither can add anything that wasn't already yours — a restore only ever writes files
     * that are missing, from an archive this install wrote or an instance folder on this machine.
     * {@code /reportcarriage} (report the shared carriage underfoot) and {@code /dtrebuild} (re-upload
     * builds the relay lost) are player-facing and can give a player nothing, so they are exempt like
     * {@code /bug}; {@code /dungeonbackup} is the root the {@code /dtbackup}/{@code /dtrestore} aliases
     * point at. All of those are kept out of survival tab completion by {@link HiddenCommands}.
     * {@code /e4steam} and {@code /e4mc} belong to the approved world-hosting mods of those names
     * (see {@code approved_mods.curated.json}, group {@code multiplayer}). Every subcommand only
     * starts, stops, restarts, invites to or diagnoses the hosting connection, and only the world's
     * owner may run them: nothing in either tree changes the game. The ban/pardon/banlist/whitelist
     * commands both mods restore in single player stay off this list. They are not DT commands, so
     * {@link HiddenCommands} leaves them alone.
     * {@code advancement} is handled in {@link #isAllowed} rather than here:
     * only the exact form {@code /advancement revoke @s everything} is clean
     * (see {@link #isSelfRevokeEverything}) — every other spelling, target
     * included, still taints.
     */
    private static final Set<String> ALLOWED_ROOTS = Set.of(
        "help", "me", "msg", "tell", "w", "teammsg", "tm", "trigger", "list",
        "feedback", "bug", "log", "fixaisconfig", "fixconfig", "customcontent", "new-world",
        "playanimation", "stopsound", "dtbackup", "dtrestore", "dungeonbackup", "liveappeal", "livereport",
        "reportcarriage", "reporthack", "dtrebuild", "e4steam", "e4mc", "socials");

    /**
     * Roots DT registers <b>client-side only</b> ({@code RegisterClientCommandsEvent}) that players type
     * on purpose: the streamer, options and rewards commands, the Live Eye's {@code /liveeye gift} (once {@code /offereye}), the Twitch/Discord links, the framerate
     * throttle, and the client preview tools. NeoForge runs a client command on the client, but when the
     * typed form is incomplete ("unknown or incomplete command" on the client dispatcher) it hands the
     * string to the server instead. None of these roots exists on the server, so the command can do
     * nothing to the run, and it must not offer Free Play for it. Unknown commands in general still
     * taint by design; this is a by-name exemption for the game's own typed commands only. DT's chat
     * <em>buttons</em> (Live Eye takeover, vote, gift, log request, bug response, memory notice,
     * consent) are not commands at all — see {@code chat.ChatClick} — so there is nothing to exempt.
     */
    private static final Set<String> CLIENT_ONLY_ROOTS = Set.of(
        "streamer", "dungeontrain-options", "dungeontrain-rewards", "framerate-throttle", "twitch",
        "discord", "dt-ledger-preview", "dungeontrain-debug-contribute", "dungeontrain-debug-death-pages",
        "liveeye", "offereye", "livemute");

    /**
     * Roots that run from the <b>server side</b> (the console, RCON, a command block) without
     * tainting the world, on top of everything a player may run ({@link #ALLOWED_ROOTS} and friends).
     * They keep a server running, talk to its players, or decide who may play — none of them can put
     * anything into a run. A backup tool's {@code save-off}/{@code save-all}/{@code save-on} over RCON
     * is the case that matters most: a world must never go Free Play for being backed up.
     *
     * <p>{@code op} is clean here because {@link OperatorIntegrity} already answers for an operator the
     * moment they are online. {@code difficulty} is clean because difficulty is DT's own system
     * (separate leaderboards per difficulty), not a Free Play cause. See
     * {@link ServerCommandIntegrity}.</p>
     */
    private static final Set<String> SERVER_ALLOWED_ROOTS = Set.of(
        "stop", "save-all", "save-off", "save-on", "say", "tellraw", "title", "kick", "ban", "ban-ip",
        "banlist", "pardon", "pardon-ip", "whitelist", "op", "deop", "reload", "seed",
        "setidletimeout", "perf", "jfr", "difficulty", "forge", "neoforge", "spark");

    /**
     * {@code /debug start} and {@code /debug stop} only profile. {@code /debug function <id>} runs a
     * datapack function, so it is NOT clean.
     */
    private static final Set<String> SERVER_DEBUG_SUBS = Set.of("start", "stop");

    /** Stands for exactly one argument token in {@link #SERVER_DT_DEBUG_READONLY}. */
    private static final String ARG = "#";

    /**
     * The {@code /dungeontrain debug} leaves that only <b>report</b>, as the exact tokens after
     * {@code debug} ({@link #ARG} = one argument token). Whole-path matches only, never prefixes:
     * {@code chunk-saves} reports but {@code chunk-saves touch} does not, {@code wind} reports but
     * {@code wind drop} spawns entities.
     *
     * <p>Read only for the server side ({@link #taintsFromServer}). A player can only reach
     * {@code debug} as an operator, and an operator's world is already Free Play
     * ({@link OperatorIntegrity}); the console is not a player, so there every other leaf (re-rolls,
     * run-state edits, spawn and guard switches, spawned mobs, and the trace/wireframe toggles,
     * which broadcast to every player) taints. A leaf added later taints until it is listed here.
     * {@code CommandAllowlistTest} walks the real {@code DebugCommand} tree: every executable path
     * must be listed here or in the test's tainting set, and every pattern here must exist in the
     * tree, so a new or renamed leaf fails the build until someone classifies it.</p>
     */
    static final Set<String> SERVER_DT_DEBUG_READONLY = Set.of(
        "", "scan", "date-periods", "stage-placeholders", "track-stage-placeholders",
        "track-stage-placeholders #", "editor-locate", "editor-layer",
        "physicsfreeze status", "physicsfreeze rooms status", "colliderbatch status", "trackside status", "defer-contents status",
        "substep-tuner status", "contentsdespawn status", "gen-timing status", "mirror-drain status",
        "band-earlyout status", "band-spawn-gate status", "biome-memo status", "postprocess-fluid status", "lost-city-memo status",
        "disk-memo status", "lod-lite status", "traingen status", "dupe-guard status",
        "chunk-saves", "nether-passes", "room-visits", "wind", "wind export", "trade-values dump", "liveroom status",
        "mixin-guards", "fair-play", "mix-pick", "sphere-gravity", "comet", "transition-flatbeds", "overworld-laps",
        "event-countdown", "sampler-pool", "mailbox status", "memorial status", "perk list", "apples", "apples report", "carriage-id", "archive-bots status", "hacked info",
        "nap-gate # show", "market status", "market quote", "market box", "market browse",
        "market browse #", "market listing #", "lost-city-templates", "lost-city-templates status",
        "lost-city-templates at #", "cycle-layout", "cycle-layout #", "band-advancements",
        "band-advancements at #", "portal-sites", "portal-sites #", "portal-sites probe-end",
        "portal-sites probe-end #", "author-rooms", "author-rooms #", "author-rooms # #",
        "vault-roll enchants", "vault-roll trial", "vault-roll trial #", "vault-roll ominous",
        "vault-roll ominous #", "vault-roll green", "vault-roll green #",
        // Rolls loot off-world on far carriage indices and reports the Live Eye share.
        "live-eye-boost status", "live-eye-boost sample #", "live-eye-boost sample # #",
        // Switches that only change what goes to the server log (or set a flag to its own value).
        "ticktimers status", "ticktimers on", "ticktimers off", "ticktimers all", "ticktimers slow", "gen-timing on", "gen-timing off",
        "loot-rolls on", "loot-rolls off", "seamgap-trace on", "seamgap-trace off",
        "trains-trace on", "trains-trace off", "contents-entities on", "contents-entities off",
        // Asks for the caller's editor scan; needs a player, so it fails from the console.
        "unsaved-scan");

    private CommandAllowlist() {}

    /**
     * Does a command run from the server side (console, RCON, command block) put the world into Free
     * Play? Everything a player may run stays clean, as do the server-admin roots in
     * {@link #SERVER_ALLOWED_ROOTS}; everything else ({@code give}, {@code effect}, {@code tp},
     * {@code gamerule}, {@code time}…) taints. Unlike the player path there is nobody to ask, so a
     * tainting command is not held: it runs and the world goes Free Play for good.
     */
    public static boolean taintsFromServer(String rawCommand) {
        String[] parts = tokens(rawCommand);
        if (parts.length == 0) return false;
        String root = stripNamespace(parts[0]);
        if (SERVER_ALLOWED_ROOTS.contains(root)) return false;
        String sub = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
        if (root.equals("debug")) return !(parts.length == 2 && SERVER_DEBUG_SUBS.contains(sub));
        // The player rules let all of /dungeontrain debug through (only an operator can reach it);
        // from the server side only the leaves that just report stay clean.
        if (DT_ROOTS.contains(root) && sub.equals("debug")) return !isServerDebugReadOnly(parts);
        // "/gamerule <name>" with no value only reads the rule back.
        if (root.equals("gamerule")) return parts.length != 2;
        // Bare /kill from the console has no "self" to kill — it fails — so it is harmless too; the
        // player rules already allow it. Everything else falls through to the player classifier.
        return taints(rawCommand);
    }

    /**
     * {@code parts} is {@code [dungeontrain|dt, debug, …]}: is the rest one of the
     * {@link #SERVER_DT_DEBUG_READONLY} paths? Literal words compare case-insensitively; each
     * {@link #ARG} slot takes exactly one token, so an argument with spaces in it does not match.
     */
    private static boolean isServerDebugReadOnly(String[] parts) {
        String[] rest = new String[parts.length - 2];
        for (int i = 2; i < parts.length; i++) rest[i - 2] = parts[i].toLowerCase(Locale.ROOT);
        for (String pattern : SERVER_DT_DEBUG_READONLY) {
            if (matchesPath(pattern, rest)) return true;
        }
        return false;
    }

    private static boolean matchesPath(String pattern, String[] rest) {
        String[] want = pattern.isEmpty() ? new String[0] : pattern.split(" ");
        if (want.length != rest.length) return false;
        for (int i = 0; i < want.length; i++) {
            if (!want[i].equals(ARG) && !want[i].equals(rest[i])) return false;
        }
        return true;
    }

    /**
     * Would the server actually run this? False for an unknown command, a bad or missing argument,
     * and a command the sender has no permission for (the parser never enters a node whose
     * {@code requires} fails, so to it that command does not exist). {@code getParseException} alone
     * misses a half-typed command, which parses cleanly but has nothing to execute.
     */
    public static boolean wouldRun(ParseResults<CommandSourceStack> parse) {
        return Commands.getParseException(parse) == null
            && parse.getContext().getLastChild().getCommand() != null;
    }

    /** @return true when running this parsed command should mark the run cheated. */
    public static boolean taints(ParseResults<CommandSourceStack> parse) {
        return taints(rawString(parse));
    }

    /** Core, string-based classifier (unit-testable without Brigadier). */
    public static boolean taints(String rawCommand) {
        String[] parts = tokens(rawCommand);
        if (parts.length == 0) return false;
        String root = stripNamespace(parts[0]);
        String sub = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
        return !isAllowed(root, sub, parts);
    }

    private static boolean isAllowed(String root, String sub, String[] parts) {
        if (DT_ROOTS.contains(root)) {
            if (sub.isEmpty()) return true;                 // bare "/dungeontrain" just prints usage
            if (DT_ALLOWED_SUBS.contains(sub)) return true;
            if (sub.equals("narrative")) {
                String n = parts.length > 2 ? parts[2].toLowerCase(Locale.ROOT) : "";
                return NARRATIVE_READONLY.contains(n);
            }
            if (sub.equals("perks")) return isPerkDisplayForm(parts, 2);
            return false; // editor/save/reset/package, cinematographer, spawn, speed, carriages, tracks, narrative give/reset/…
        }
        if (root.equals("kill")) return sub.isEmpty(); // bare /kill (self) only; /kill @e taints
        if (root.equals("perks")) return isPerkDisplayForm(parts, 1);
        // Exactly "/advancement revoke @s everything" — see isSelfRevokeEverything.
        if (root.equals("advancement")) return isSelfRevokeEverything(root, parts);
        return ALLOWED_ROOTS.contains(root) || CLIENT_ONLY_ROOTS.contains(root);
    }

    /** {@code parts} ends at {@code perks} (index {@code at - 1}), or has exactly one display word after it. */
    private static boolean isPerkDisplayForm(String[] parts, int at) {
        if (parts.length == at) return true;
        return parts.length == at + 1 && PERK_DISPLAY_WORDS.contains(parts[at].toLowerCase(Locale.ROOT));
    }

    /**
     * Is this the one {@code /advancement} form that doesn't taint —
     * {@code /advancement revoke @s everything}, exactly?
     *
     * <p>Clearing your <em>own</em> slate destroys progress and can never create it, which is the
     * opposite of cheating; it is also how
     * {@link games.brennan.dungeontrain.advancement.StartAgainAdvancement "It's Not That Simple"}
     * is earned, and that reward cannot bank on a tainted run. Everything else under
     * {@code /advancement} stays cheating: {@code grant} and {@code set} hand progress out, a
     * partial revoke ({@code … only <id>}) isn't the wipe the advancement is about, and
     * <b>any target but {@code @s}</b> is reaching into someone else's profile.
     *
     * <p>Public because {@link games.brennan.dungeontrain.advancement.StartAgainAdvancement}
     * arms off the same rule: one classifier, two call sites, so the command that is forgiven and
     * the command that is rewarded can never drift apart. Lives here rather than there because
     * this class is deliberately free of Minecraft types, which keeps the rule unit-testable
     * without bootstrapping the game.
     */
    public static boolean isSelfRevokeEverything(String rawCommand) {
        String[] parts = tokens(rawCommand);
        if (parts.length == 0) return false;
        return isSelfRevokeEverything(stripNamespace(parts[0]), parts);
    }

    /** Shared body, off an already-tokenised command whose root is already namespace-stripped. */
    private static boolean isSelfRevokeEverything(String root, String[] parts) {
        return root.equals("advancement")
            && parts.length == 4
            && parts[1].equalsIgnoreCase("revoke")
            && parts[2].equals("@s")
            && parts[3].equalsIgnoreCase("everything");
    }

    /** A short label for the warning message, e.g. {@code "/give"} or {@code "/dungeontrain cinematographer"}. */
    public static String label(ParseResults<CommandSourceStack> parse) {
        String[] parts = tokens(rawString(parse));
        if (parts.length == 0) return "/";
        String root = stripNamespace(parts[0]);
        if (DT_ROOTS.contains(root) && parts.length > 1) {
            return "/" + root + " " + parts[1].toLowerCase(Locale.ROOT);
        }
        return "/" + root;
    }

    private static String[] tokens(String raw) {
        String cmd = raw == null ? "" : raw.strip();
        if (cmd.startsWith("/")) cmd = cmd.substring(1).strip();
        if (cmd.isEmpty()) return new String[0];
        return cmd.split("\\s+");
    }

    private static String stripNamespace(String token) {
        String t = token.toLowerCase(Locale.ROOT);
        int colon = t.indexOf(':');
        return colon >= 0 ? t.substring(colon + 1) : t;
    }

    private static String rawString(ParseResults<CommandSourceStack> parse) {
        return parse.getReader().getString();
    }
}
