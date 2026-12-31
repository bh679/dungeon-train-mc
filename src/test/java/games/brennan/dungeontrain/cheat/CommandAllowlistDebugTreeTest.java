package games.brennan.dungeontrain.cheat;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import games.brennan.dungeontrain.command.DebugCommand;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps {@link CommandAllowlist#SERVER_DT_DEBUG_READONLY} in step with the real
 * {@code /dungeontrain debug} tree ({@link DebugCommand#build()}). Every executable path must be
 * classified exactly once: read-only (the allowlist) or tainting ({@link #SERVER_DT_DEBUG_TAINTING}).
 * A new or renamed leaf fails here until someone reads its body and puts it in one of the two.
 * Paths use the allowlist's own convention: literal words, {@code #} for each argument.
 */
class CommandAllowlistDebugTreeTest {

    /**
     * Leaves that change the game, or send output to players, so from the server side they put the
     * world into Free Play. Only a leaf whose body just reports, or just writes the server log,
     * belongs in the allowlist instead.
     */
    private static final Set<String> SERVER_DT_DEBUG_TAINTING = Set.of(
        "apples seed", "archive-bots interact", "archive-bots spawn", "band-earlyout off", "band-earlyout on", "band-spawn-gate off", "band-spawn-gate on", "biome-memo off", "biome-memo on", "brokers lineup",
        "brokers pack close", "brokers pack open", "carriage-id back", "carriage-id rebuild #",
        "carriage-id verify", "chatlogs all off", "chatlogs all on", "chatlogs collision off",
        "chatlogs collision on", "chatlogs stall off", "chatlogs stall on", "chatlogs train-spawn off",
        "chatlogs train-spawn on", "chunk-saves leveldata off", "chunk-saves leveldata on",
        "chunk-saves pacer off", "chunk-saves pacer on", "chunk-saves touch", "colliderbatch off", "trackside off", "trackside on", "defer-contents off", "defer-contents on",
        "colliderbatch on", "comet ahead", "comet aimed", "comet miss", "comet shower",
        "contentsdespawn disk fail", "contentsdespawn disk normal", "contentsdespawn disk slow #",
        "contentsdespawn off", "contentsdespawn on", "date #", "date clear", "disk-memo off",
        "disk-memo on", "disk-memo verify", "dupe-guard off", "dupe-guard on", "hack-check", "hacked mark",
        "hacked registry", "live-moderation force off", "live-moderation force on",
        "live-moderation strike", "liveroom cancel", "liveroom look #", "liveroom say #", "live-eye-boost stream start", "live-eye-boost stream stop", "lod-lite auto", "lod-lite force", "lod-lite off", "lost-city-memo off",
        "lost-city-memo on", "lost-city-templates legacy", "lost-city-templates reach",
        "lost-city-templates reset", "lucky-gear #", "lucky-gear # #", "lucky-gear # # #", "mailbox clear",
        "mailbox goto", "mailbox goto #", "mailbox mail add #", "mailbox mail clear", "mailbox mail note",
        "mailbox mail note #", "mailbox mail note # #", "mailbox mine", "mailbox mine #", "mailbox place",
        "mailbox press", "chat-spawn # #", "memorial add #", "memorial add # #", "memorial goto", "market accept #", "market buy #", "market cancel #", "market collect",
        "market offer #", "market reject #", "market report #", "market sell-ask # #",
        "market sell-book # #", "market sell-price # #", "market visit close", "market visit open",
        "market withdraw #", "mirror-drain legacy", "mirror-drain ready", "nap-gate # clear",
        "nap-gate # set # #", "nap-gate # wake #", "pair", "pair #", "perk clear", "perk set # #",
        "perk unlock #", "physicsfreeze off", "physicsfreeze on", "physicsfreeze rooms off",
        "physicsfreeze rooms on", "postprocess-fluid off", "postprocess-fluid on", "puppet-trace off",
        "puppet-trace on", "portal turn-copy", "reroll #", "room-visits reset", "sealedspawns off", "sealedspawns on", "spawnmode auto", "spawnmode manual",
        "sphere-gravity off", "sphere-gravity on", "spider-jockey", "substep-tuner off",
        "substep-tuner on", "ticktimers stall #", "traingen off", "traingen on", "wind drop", "wind off",
        "wind on", "wind reload", "wind start #", "wind start auto", "wind start here", "wind trace off",
        "wind trace on", "wireframes all off", "wireframes all on", "wireframes collision off",
        "wireframes collision on", "wireframes gap-cubes off", "wireframes gap-cubes on",
        "wireframes gap-line off", "wireframes gap-line on", "wireframes hud-distance off",
        "wireframes hud-distance on", "wireframes next-spawn off", "wireframes next-spawn on",
        "wireframes off", "wireframes on"
    );

    /** Bare {@code debug} is not executable (it only prints "incomplete command"), but stays clean. */
    private static final String BARE_DEBUG = "";

    private static Set<String> treePaths;

    @BeforeAll
    static void buildTree() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        List<String> out = new ArrayList<>();
        walk(DebugCommand.build().build(), "", out);
        treePaths = new TreeSet<>(out);
        assertEquals(out.size(), treePaths.size(), "two debug paths collapse to the same pattern");
    }

    private static void walk(CommandNode<CommandSourceStack> node, String path, List<String> out) {
        if (node.getCommand() != null) out.add(path.strip());
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            String word = child instanceof LiteralCommandNode ? child.getName() : "#";
            walk(child, path + " " + word, out);
        }
    }

    @Test
    @DisplayName("every executable debug path is classified as read-only or tainting")
    void everyLeafClassified() {
        List<String> unclassified = new ArrayList<>();
        for (String path : treePaths) {
            boolean ro = CommandAllowlist.SERVER_DT_DEBUG_READONLY.contains(path);
            boolean taint = SERVER_DT_DEBUG_TAINTING.contains(path);
            if (ro == taint) unclassified.add(path);
        }
        assertTrue(unclassified.isEmpty(), "classify each debug path as read-only "
            + "(CommandAllowlist.SERVER_DT_DEBUG_READONLY) or tainting (SERVER_DT_DEBUG_TAINTING "
            + "here), exactly once: " + unclassified);
    }

    @Test
    @DisplayName("no classified path is stale: each one still exists in the debug tree")
    void noStalePaths() {
        List<String> stale = new ArrayList<>();
        for (String p : CommandAllowlist.SERVER_DT_DEBUG_READONLY) {
            if (!p.equals(BARE_DEBUG) && !treePaths.contains(p)) stale.add("read-only: " + p);
        }
        for (String p : SERVER_DT_DEBUG_TAINTING) {
            if (!treePaths.contains(p)) stale.add("tainting: " + p);
        }
        assertTrue(stale.isEmpty(), "paths no longer in the debug tree (renamed or removed?): " + stale);
    }

    @Test
    @DisplayName("the classifier agrees with the classification for every real path")
    void classifierAgrees() {
        for (String path : treePaths) {
            String cmd = ("dungeontrain debug " + path.replace("#", "1")).strip();
            assertEquals(SERVER_DT_DEBUG_TAINTING.contains(path), CommandAllowlist.taintsFromServer(cmd), cmd);
        }
        assertFalse(CommandAllowlist.taintsFromServer("dungeontrain debug"));
    }
}
