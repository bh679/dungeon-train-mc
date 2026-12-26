package games.brennan.dungeontrain.cheat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Allowlist classification for {@link CommandAllowlist#taints(String)}: anything
 * not explicitly allowed taints a run. Covers the DT exempt set, the vanilla
 * social/info exempt set, aliases, namespaced ids, and the
 * cinematic-vs-cinematographer split that the feature hinges on.
 */
class CommandAllowlistTest {

    // ---- Cheating commands taint ---------------------------------------

    @Test
    @DisplayName("Vanilla cheat commands taint (allowlist auto-covers them)")
    void vanillaCheatsTaint() {
        assertTrue(CommandAllowlist.taints("gamemode creative"));
        assertTrue(CommandAllowlist.taints("give @s minecraft:diamond 64"));
        assertTrue(CommandAllowlist.taints("tp @s 0 100 0"));
        assertTrue(CommandAllowlist.taints("effect give @s strength"));
        assertTrue(CommandAllowlist.taints("summon zombie"));
        assertTrue(CommandAllowlist.taints("time set day"));
        assertTrue(CommandAllowlist.taints("execute as @p run kill"));
    }

    @Test
    @DisplayName("/dtp (teleport-onto-train) taints, same as vanilla /tp")
    void dtpTaints() {
        assertTrue(CommandAllowlist.taints("dtp 3000"));
        assertTrue(CommandAllowlist.taints("/dtp 3000"));
        assertTrue(CommandAllowlist.taints("dtp -1500.5"));
    }

    @Test
    @DisplayName("every perks command is a Free Play command, points reset and unlimited included")
    void perksCommandsTaint() {
        assertTrue(CommandAllowlist.taints("dungeontrain perks grant @s everything"));
        assertTrue(CommandAllowlist.taints("dungeontrain perks revoke @s everything"));
        assertTrue(CommandAllowlist.taints("dungeontrain perks points @s unlimited"));
        assertTrue(CommandAllowlist.taints("dungeontrain perks points @s normal"));
        assertTrue(CommandAllowlist.taints("dungeontrain perks points @s reset"));
        assertTrue(CommandAllowlist.taints("/dt perks points @a reset"));
    }

    @Test
    @DisplayName("choosing how perks show never taints: /perks and /dt perks with 2d, 3d, sky, auto or nothing")
    void perkDisplayIsClean() {
        assertFalse(CommandAllowlist.taints("perks"));
        assertFalse(CommandAllowlist.taints("/perks sky"));
        assertFalse(CommandAllowlist.taints("perks 2D"));
        assertFalse(CommandAllowlist.taints("perks auto"));
        assertFalse(CommandAllowlist.taints("dt perks 3d"));
        assertFalse(CommandAllowlist.taints("/dungeontrain perks auto"));
        assertFalse(CommandAllowlist.taints("dungeontrain perks"));
    }

    @Test
    @DisplayName("any other /perks form taints, and so does a display word with more after it")
    void otherPerksFormsTaint() {
        assertTrue(CommandAllowlist.taints("perks grant @s everything"));
        assertTrue(CommandAllowlist.taints("perks 4d"));
        assertTrue(CommandAllowlist.taints("perks sky extra"));
        assertTrue(CommandAllowlist.taints("dt perks sky @a"));
        assertTrue(CommandAllowlist.taints("dt perks points @s unlimited"));
    }

    @Test
    @DisplayName("the clean display words are exactly the PerkDisplayMode ids")
    void displayWordsMatchModes() {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (games.brennan.dungeonperks.perks.PerkDisplayMode m : games.brennan.dungeonperks.perks.PerkDisplayMode.values()) {
            ids.add(m.id());
        }
        org.junit.jupiter.api.Assertions.assertEquals(ids, CommandAllowlist.PERK_DISPLAY_WORDS);
    }

    @Test
    @DisplayName("Leading slash and explicit minecraft: namespace still taint")
    void slashAndNamespace() {
        assertTrue(CommandAllowlist.taints("/give @s diamond"));
        assertTrue(CommandAllowlist.taints("minecraft:give @s diamond"));
        assertTrue(CommandAllowlist.taints("/minecraft:gamemode creative"));
    }

    @Test
    @DisplayName("Cheaty DT subcommands taint")
    void dtCheatSubsTaint() {
        assertTrue(CommandAllowlist.taints("dungeontrain spawn 5"));
        assertTrue(CommandAllowlist.taints("dungeontrain speed 12"));
        assertTrue(CommandAllowlist.taints("dungeontrain carriages 8"));
        assertTrue(CommandAllowlist.taints("dungeontrain tracks off"));
        // Retuning how often portals arrive re-shapes the run, so it has to route through the Free
        // Play prompt like any other. The world-level taint that PortalCommand adds on top only
        // fires once the command actually runs, which this gate is what allows.
        assertTrue(CommandAllowlist.taints("dungeontrain portal carriage 5"));
        assertTrue(CommandAllowlist.taints("dungeontrain portal carriage creative 5"));
        assertTrue(CommandAllowlist.taints("dt spawn"));               // alias
        assertTrue(CommandAllowlist.taints("dungeontrain:spawn"));     // namespaced root alias
    }

    @Test
    @DisplayName("Cinematographer (free-fly spectator camera) taints — unlike the cinematic intro")
    void cinematographerTaints() {
        assertTrue(CommandAllowlist.taints("dungeontrain cinematographer"));
        assertTrue(CommandAllowlist.taints("dungeontrain cinematographer 50"));
        assertTrue(CommandAllowlist.taints("dt cinematographer clearview on"));
    }

    @Test
    @DisplayName("Cheaty narrative subcommands taint (give / reset / lectern)")
    void narrativeCheatsTaint() {
        assertTrue(CommandAllowlist.taints("dungeontrain narrative book"));
        assertTrue(CommandAllowlist.taints("dungeontrain narrative reset"));
        assertTrue(CommandAllowlist.taints("dungeontrain narrative randombook give"));
        assertTrue(CommandAllowlist.taints("dungeontrain narrative startingbook fire welcome"));
    }

    // ---- Allowed commands stay clean -----------------------------------

    @Test
    @DisplayName("Cinematic intro replay is allowed")
    void cinematicAllowed() {
        assertFalse(CommandAllowlist.taints("dungeontrain cinematic"));
        assertFalse(CommandAllowlist.taints("dungeontrain cinematic spawn"));
        assertFalse(CommandAllowlist.taints("dt cinematic current"));
    }

    @Test
    @DisplayName("Debug DT commands are allowed")
    void debugAllowed() {
        assertFalse(CommandAllowlist.taints("dungeontrain debug scan"));
        assertFalse(CommandAllowlist.taints("dungeontrain debug wireframes all on"));
        assertFalse(CommandAllowlist.taints("dt debug reroll foo"));
    }

    @Test
    @DisplayName("Editor/dev DT commands taint (editor, save, reset, package, editor export/import)")
    void editorDevSubsTaint() {
        assertTrue(CommandAllowlist.taints("dungeontrain editor"));
        assertTrue(CommandAllowlist.taints("dungeontrain editor enter cargo"));
        assertTrue(CommandAllowlist.taints("dungeontrain editor review"), "a review hands out creative");
        assertTrue(CommandAllowlist.taints("dungeontrain save default"));
        assertTrue(CommandAllowlist.taints("dungeontrain reset"));
        assertTrue(CommandAllowlist.taints("dungeontrain package list"));
        assertTrue(CommandAllowlist.taints("dungeontrain editor export"));
        assertTrue(CommandAllowlist.taints("dungeontrain editor import"));
        assertTrue(CommandAllowlist.taints("dt save all"));          // alias
    }

    @Test
    @DisplayName("Read-only narrative subcommands are allowed; bare DT root is allowed")
    void narrativeReadonlyAndBareRoot() {
        assertFalse(CommandAllowlist.taints("dungeontrain narrative list"));
        assertFalse(CommandAllowlist.taints("dungeontrain narrative progress"));
        assertFalse(CommandAllowlist.taints("dungeontrain"));   // bare root just prints usage
        assertFalse(CommandAllowlist.taints("dt"));
    }

    @Test
    @DisplayName("Vanilla social/info commands are allowed")
    void vanillaSocialAllowed() {
        assertFalse(CommandAllowlist.taints("help"));
        assertFalse(CommandAllowlist.taints("help give"));
        assertFalse(CommandAllowlist.taints("me waves"));
        assertFalse(CommandAllowlist.taints("msg Steve hi"));
        assertFalse(CommandAllowlist.taints("tell Steve hi"));
        assertFalse(CommandAllowlist.taints("w Steve hi"));
        assertFalse(CommandAllowlist.taints("trigger objective"));
        assertFalse(CommandAllowlist.taints("list"));
        assertFalse(CommandAllowlist.taints("feedback"));
        assertFalse(CommandAllowlist.taints("feedback some bug report text"));
    }

    @Test
    @DisplayName("/bug (jump-to-bug-question submission) is allowed")
    void bugCommandAllowed() {
        assertFalse(CommandAllowlist.taints("bug"));
        assertFalse(CommandAllowlist.taints("/bug"));
        assertFalse(CommandAllowlist.taints("log"));
        assertFalse(CommandAllowlist.taints("/log"));
    }

    @Test
    @DisplayName("/fixaisconfig (AIS-data Free Play fix action) is allowed")
    void fixAisConfigAllowed() {
        assertFalse(CommandAllowlist.taints("fixaisconfig"));
        assertFalse(CommandAllowlist.taints("/fixaisconfig"));
    }

    @Test
    @DisplayName("/fixconfig (config-reset Free Play fix action) is allowed")
    void fixConfigAllowed() {
        // Putting the config back the way it shipped must never taint the run it repairs.
        assertFalse(CommandAllowlist.taints("fixconfig"));
        assertFalse(CommandAllowlist.taints("/fixconfig"));
    }

    @Test
    @DisplayName("/playanimation (cosmetic entity animation) is allowed")
    void playAnimationAllowed() {
        assertFalse(CommandAllowlist.taints("playanimation @s minecraft:humanoid.emote sneeze"));
        assertFalse(CommandAllowlist.taints("/playanimation @s minecraft:humanoid.emote sneeze"));
        assertFalse(CommandAllowlist.taints("minecraft:playanimation @s minecraft:humanoid.emote sneeze"));
    }

    @Test
    @DisplayName("/stopsound (cosmetic, silences a sound) is allowed")
    void stopSoundAllowed() {
        assertFalse(CommandAllowlist.taints("stopsound @s"));
        assertFalse(CommandAllowlist.taints("/stopsound @s master"));
        assertFalse(CommandAllowlist.taints("minecraft:stopsound @s"));
    }

    @Test
    @DisplayName("/e4steam and /e4mc (approved hosting mods' connection controls) are allowed")
    void hostingModCommandsAllowed() {
        for (String sub : new String[]{"start", "stop", "restart", "invite", "doctor"}) {
            assertFalse(CommandAllowlist.taints("e4steam " + sub), "e4steam " + sub);
            assertFalse(CommandAllowlist.taints("/e4steam " + sub), "/e4steam " + sub);
        }
        assertFalse(CommandAllowlist.taints("e4steam:e4steam doctor"));
        for (String sub : new String[]{"stop", "restart", "doctor", "conninfo SomePlayer"}) {
            assertFalse(CommandAllowlist.taints("e4mc " + sub), "e4mc " + sub);
        }
        assertFalse(CommandAllowlist.taints("/e4mc:e4mc stop"));
    }

    @Test
    @DisplayName("the moderation commands those hosting mods restore still taint")
    void hostingModModerationCommandsTaint() {
        assertTrue(CommandAllowlist.taints("ban SomePlayer"));
        assertTrue(CommandAllowlist.taints("ban-ip 1.2.3.4"));
        assertTrue(CommandAllowlist.taints("banlist"));
        assertTrue(CommandAllowlist.taints("pardon SomePlayer"));
        assertTrue(CommandAllowlist.taints("whitelist add SomePlayer"));
    }

    @Test
    @DisplayName("/weather still taints (has real gameplay effects, unlike playanimation/stopsound)")
    void weatherTaints() {
        assertTrue(CommandAllowlist.taints("weather clear"));
        assertTrue(CommandAllowlist.taints("/weather thunder 300"));
        assertTrue(CommandAllowlist.taints("minecraft:weather rain"));
    }

    @Test
    @DisplayName("/kill (bare, self-only) and /new-world (end / reset the run) are allowed")
    void runControlAllowed() {
        assertFalse(CommandAllowlist.taints("kill"));
        assertFalse(CommandAllowlist.taints("/kill"));
        assertFalse(CommandAllowlist.taints("new-world"));
        assertFalse(CommandAllowlist.taints("new-world fresh"));
    }

    @Test
    @DisplayName("/kill with a target selector or player name taints")
    void killWithTargetTaints() {
        assertTrue(CommandAllowlist.taints("kill @e"));
        assertTrue(CommandAllowlist.taints("kill SomePlayer"));
        assertTrue(CommandAllowlist.taints("/kill @e[type=zombie]"));
    }

    @Test
    @DisplayName("WorldEdit's // commands taint — the modpack's map editor needs no special case")
    void worldEditCommandsTaint() {
        // WorldEdit registers into the vanilla dispatcher (CommandWrapper -> Commands.literal),
        // so CommandEvent fires and the deny-by-default allowlist covers it with no WorldEdit
        // -specific code. These pin that down: an allowlist edit must not silently un-gate it.
        assertTrue(CommandAllowlist.taints("//set stone"));
        assertTrue(CommandAllowlist.taints("//replace dirt stone"));
        assertTrue(CommandAllowlist.taints("//brush sphere stone 5"));
        assertTrue(CommandAllowlist.taints("//paste"));
        assertTrue(CommandAllowlist.taints("//undo"));
        // Selection / info commands taint too — the prompt lands the moment WorldEdit is touched.
        assertTrue(CommandAllowlist.taints("//wand"));
        assertTrue(CommandAllowlist.taints("//pos1"));
        assertTrue(CommandAllowlist.taints("//size"));
        // …as do the non-slash-prefixed roots.
        assertTrue(CommandAllowlist.taints("worldedit reload"));
        assertTrue(CommandAllowlist.taints("we reload"));
    }

    @Test
    @DisplayName("/customcontent never taints — it is the way OUT of Free Play")
    void customContentNeverTaints() {
        // The Free Play notice links straight to this command. Tainting a player for clicking the
        // "turn my custom content off" line would be exactly backwards — same reasoning that keeps
        // /fixaisconfig allowlisted. It is a ROOT command, not a /dt subcommand, because /dt is
        // gated at permission 2 and the player it exists for is an ordinary survival player.
        assertFalse(CommandAllowlist.taints("/customcontent off"));
        assertFalse(CommandAllowlist.taints("/customcontent on"));
        assertFalse(CommandAllowlist.taints("/customcontent status"));
        // …while the DT authoring commands still do.
        assertTrue(CommandAllowlist.taints("/dt package disable my-pack"));
    }

    @Test
    @DisplayName("Only /advancement revoke @s everything is clean — every other form taints")
    void onlySelfRevokeEverythingIsClean() {
        // Wiping your OWN slate destroys progress and can never create it, so it is the opposite
        // of cheating — and it is how "It's Not That Simple" is earned, which cannot bank on a
        // tainted run. Namespace tolerated, since /minecraft:advancement is the same command.
        assertFalse(CommandAllowlist.taints("/advancement revoke @s everything"));
        assertFalse(CommandAllowlist.taints("advancement revoke @s everything"));
        assertFalse(CommandAllowlist.taints("/minecraft:advancement revoke @s everything"));
        assertFalse(CommandAllowlist.taints("  /advancement   revoke   @s   everything  "));

        // Any other target is reaching into someone else's profile — still cheating.
        assertTrue(CommandAllowlist.taints("/advancement revoke Brennan everything"));
        assertTrue(CommandAllowlist.taints("/advancement revoke @a everything"));
        assertTrue(CommandAllowlist.taints("/advancement revoke @p everything"));
        // A partial revoke isn't the wipe the advancement is about.
        assertTrue(CommandAllowlist.taints("/advancement revoke @s only minecraft:story/root"));
        assertTrue(CommandAllowlist.taints("/advancement revoke @s from minecraft:story/root"));
        // Handing progress out is straightforwardly cheating.
        assertTrue(CommandAllowlist.taints("/advancement grant @s everything"));
        assertTrue(CommandAllowlist.taints("advancement set @s everything"));
        assertTrue(CommandAllowlist.taints("/advancement"));
        assertTrue(CommandAllowlist.taints("/advancement revoke"));
    }

    @Test
    @DisplayName("The self-revoke rule is shared with the advancement that rewards it")
    void selfRevokeClassifierIsTheSameRule() {
        // StartAgainAdvancement arms off this exact predicate, so the command that is forgiven
        // and the command that is rewarded can never drift apart.
        assertTrue(CommandAllowlist.isSelfRevokeEverything("/advancement revoke @s everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("/advancement revoke @a everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("/advancement grant @s everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("/give @s everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything(""));
        assertFalse(CommandAllowlist.isSelfRevokeEverything(null));
    }

    @Test
    @DisplayName("A near-miss never matches — this predicate also opens a permission bypass")
    void nearMissesNeverMatchTheSelfRevokeRule() {
        // CommandsSelfRevokeMixin lets a capstone-holder run this ONE command without cheats, by
        // cancelling before Brigadier ever sees it. A false positive here would therefore hand a
        // non-operator a command path vanilla never authorised — so the near misses matter more
        // than for the taint check alone. Every target but @s, and every selection but everything.
        assertFalse(CommandAllowlist.isSelfRevokeEverything("advancement revoke @s[type=player] everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("advancement revoke @e everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("advancement revoke @s everythingelse"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("advancement revoke @s only everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("advancement revoke @s everything extra"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("execute as @a run advancement revoke @s everything"));
        assertFalse(CommandAllowlist.isSelfRevokeEverything("advancement @s revoke everything"));
    }

    @Test
    @DisplayName("Empty / blank input never taints")
    void emptyNeverTaints() {
        assertFalse(CommandAllowlist.taints(""));
        assertFalse(CommandAllowlist.taints("   "));
        assertFalse(CommandAllowlist.taints("/"));
    }

    // ---- DT client-only commands --------------------------------------

    @Test
    @DisplayName("DT typed client-only commands (/streamer, /twitch, ...) never taint, bare or with args")
    void clientOnlyCommandsAreClean() {
        for (String root : new String[] {
                "streamer", "dungeontrain-options", "dungeontrain-rewards", "framerate-throttle", "twitch",
                "discord", "dt-ledger-preview", "dungeontrain-debug-contribute", "dungeontrain-debug-death-pages",
                "offereye"}) {
            assertFalse(CommandAllowlist.taints(root), root);
            assertFalse(CommandAllowlist.taints("/" + root), "/" + root);
            assertFalse(CommandAllowlist.taints(root + " abc123"), root + " abc123");
        }
    }

    @Test
    @DisplayName("The chat buttons' old command names are plain unknown commands: they taint")
    void retiredButtonCommandsTaint() {
        for (String root : new String[] {
                "dungeontrain-live-takeover", "dungeontrain-live-vote", "dtlivegift", "dtlogs",
                "dt-bug-response", "dt-memory-notice", "dungeontrain-consent"}) {
            assertTrue(CommandAllowlist.taints(root), root);
            assertTrue(CommandAllowlist.taints(root + " abc123"), root + " abc123");
        }
    }

    @Test
    @DisplayName("Unknown commands and typos still taint (deny by default)")
    void unknownCommandsStillTaint() {
        assertTrue(CommandAllowlist.taints("giev @s stone"));
        assertTrue(CommandAllowlist.taints("givee"));
        assertTrue(CommandAllowlist.taints("give"));
        assertTrue(CommandAllowlist.taints("dungeontrain-live-takeoverx"));
    }

    @Test
    @DisplayName("Player-facing /reportcarriage, /dtrebuild and /dungeonbackup never taint")
    void playerFacingRootsAreClean() {
        assertFalse(CommandAllowlist.taints("reportcarriage"));
        assertFalse(CommandAllowlist.taints("reportcarriage the floor is missing"));
        assertFalse(CommandAllowlist.taints("reporthack"));
        assertFalse(CommandAllowlist.taints("dtrebuild"));
        assertFalse(CommandAllowlist.taints("dtrebuild backups"));
        assertFalse(CommandAllowlist.taints("dungeonbackup backup"));
        assertFalse(CommandAllowlist.taints("socials"));
        assertFalse(CommandAllowlist.taints("socials tiktok twitch"));
    }

    // ---- Server-side (console / RCON / command block) -------------------

    @Test
    @DisplayName("server-side cheat commands put the world into Free Play")
    void serverCheatsTaint() {
        assertTrue(CommandAllowlist.taintsFromServer("give @a minecraft:diamond 64"));
        assertTrue(CommandAllowlist.taintsFromServer("/effect give Dev minecraft:resistance 3000 255"));
        assertTrue(CommandAllowlist.taintsFromServer("xp add Dev 100 levels"));
        assertTrue(CommandAllowlist.taintsFromServer("tp Dev 0 100 0"));
        assertTrue(CommandAllowlist.taintsFromServer("gamerule fallDamage false"));
        assertTrue(CommandAllowlist.taintsFromServer("minecraft:gamemode creative Dev"));
        assertTrue(CommandAllowlist.taintsFromServer("execute as Dev run give @s diamond"));
        assertTrue(CommandAllowlist.taintsFromServer("time set day"));
        assertTrue(CommandAllowlist.taintsFromServer("dungeontrain perks grant Dev x"));
    }

    @Test
    @DisplayName("routine server admin never taints (a backup over RCON must stay clean)")
    void serverAdminClean() {
        for (String cmd : new String[] {
                "stop", "save-off", "save-all flush", "save-on", "say restarting soon", "list",
                "kick Griefer", "ban Griefer", "pardon Griefer", "whitelist add Friend", "op Admin",
                "deop Admin", "reload", "seed", "difficulty hard", "tellraw @a {\"text\":\"hi\"}",
                "neoforge tps", "spark profiler", "dtbackup", "help"}) {
            assertFalse(CommandAllowlist.taintsFromServer(cmd), cmd);
        }
        assertFalse(CommandAllowlist.taintsFromServer(""));
    }

    @Test
    @DisplayName("server /debug: start/stop profile only; debug function runs code and taints")
    void serverDebug() {
        assertFalse(CommandAllowlist.taintsFromServer("debug start"));
        assertFalse(CommandAllowlist.taintsFromServer("debug stop"));
        assertTrue(CommandAllowlist.taintsFromServer("debug function mypack:give_all"));
    }

    @Test
    @DisplayName("server-side /dungeontrain debug: leaves that change the game put the world into Free Play")
    void serverDtDebugMutatingTaints() {
        for (String cmd : new String[] {
                "dungeontrain debug reroll dungeontrain:chest", "dt debug nap-gate Dev set 5 1",
                "dungeontrain debug nap-gate Dev clear", "dungeontrain debug nap-gate Dev wake 1",
                "dungeontrain debug dupe-guard off", "dungeontrain debug spawnmode manual",
                "dungeontrain debug brokers lineup", "dungeontrain debug chunk-saves touch",
                "dungeontrain debug wind drop", "dungeontrain debug comet aimed",
                "dungeontrain debug wireframes next-spawn on", "dungeontrain debug contentsdespawn on",
                "dungeontrain debug physicsfreeze on", "dungeontrain debug date 12-25",
                "dungeontrain debug lucky-gear 50", "dungeontrain debug room-visits reset",
                "dungeontrain debug no-such-leaf", "/minecraft:dungeontrain debug sphere-gravity off",
                // chat to players, a test detection sent on, a server-thread sleep: not log-only
                "dungeontrain debug traingen on", "dungeontrain debug hack-check",
                "dungeontrain debug ticktimers stall 500", "dungeontrain debug chatlogs all on",
                // a selector with spaces is more than one token, so it never matches an argument slot
                "dungeontrain debug nap-gate @p[name=\"a b\"] show"}) {
            assertTrue(CommandAllowlist.taintsFromServer(cmd), cmd);
        }
    }

    @Test
    @DisplayName("server-side /dungeontrain debug: reporting leaves stay clean")
    void serverDtDebugReadOnlyClean() {
        for (String cmd : new String[] {
                "dungeontrain debug", "dungeontrain debug scan", "dt debug dupe-guard status",
                "dungeontrain debug nap-gate Dev show", "dungeontrain debug cycle-layout 3",
                "dungeontrain debug vault-roll green 100", "dungeontrain debug chunk-saves",
                "/dungeontrain debug Nether-Passes", "dungeontrain debug author-rooms 5 Dev",
                // log-only switches an admin uses to diagnose lag
                "dungeontrain debug ticktimers status", "dt debug ticktimers on",
                "dungeontrain debug gen-timing on", "dungeontrain debug loot-rolls on",
                "dungeontrain debug unsaved-scan", "dungeontrain debug trains-trace off"}) {
            assertFalse(CommandAllowlist.taintsFromServer(cmd), cmd);
        }
    }

    @Test
    @DisplayName("every read-only debug pattern is itself clean from the server (no typo can hide one)")
    void serverDtDebugPatternsWellFormed() {
        for (String pattern : CommandAllowlist.SERVER_DT_DEBUG_READONLY) {
            String cmd = ("dungeontrain debug " + pattern.replace("#", "1")).strip();
            assertFalse(CommandAllowlist.taintsFromServer(cmd), cmd);
            assertFalse(pattern.startsWith(" ") || pattern.endsWith(" ") || pattern.contains("  "), pattern);
            assertEquals(pattern, pattern.toLowerCase(java.util.Locale.ROOT), pattern);
        }
    }

    @Test
    @DisplayName("player path is unchanged: an operator's /dungeontrain debug never asks (their world is Free Play already)")
    void playerDtDebugUnchanged() {
        assertFalse(CommandAllowlist.taints("dungeontrain debug reroll dungeontrain:chest"));
        assertFalse(CommandAllowlist.taints("dt debug spawnmode manual"));
    }

    @Test
    @DisplayName("server /gamerule <name> reads the rule back and stays clean; setting it taints")
    void serverGameruleQuery() {
        assertFalse(CommandAllowlist.taintsFromServer("gamerule keepInventory"));
        assertTrue(CommandAllowlist.taintsFromServer("gamerule keepInventory true"));
        assertTrue(CommandAllowlist.taintsFromServer("gamerule"));
    }
}
