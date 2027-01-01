# How to run a Dungeon Train server

For anyone hosting a dedicated server for Dungeon Train players. It covers the install, the settings
that matter, operators and Ranked play, and keeping the server in step with releases.

The short version:

1. Download the [server pack](https://github.com/bh679/dungeon-train-mc/releases/latest/download/dungeontrain-server-pack.zip) and unzip it into an empty folder.
2. Run `install.sh` (macOS, Linux) or `install.bat` (Windows).
3. Run `run.sh` or `run.bat`, accept the EULA in `eula.txt`, run it again.
4. Run the server from its console. An operator's own runs are Free Play, not Ranked.
5. Choose [Live or Free Play](#live-or-free-play). A new server is Live: cheats get a player kicked.

> **Servers are in Server Test for now.** Until server play has been tested enough, every world a
> dedicated server runs is a Server Test world and nothing on it counts as Ranked. See
> [Server Test](#server-test-every-server-for-now).

## What you need

| | |
|---|---|
| Java | 21 or newer, 64-bit ([Adoptium](https://adoptium.net) works) |
| Memory | The installer sets 6 GB for the server (`-Xmx6G`). Give the machine 8 GB or more |
| Disk | About 1 GB for the server and mods, plus your world |
| Internet | Needed for the install. The server itself runs without it |
| Players | The Dungeon Train modpack ([CurseForge](https://www.curseforge.com/minecraft/modpacks/dungeon-train) or [Modrinth](https://modrinth.com/modpack/dungeon-train-pack-a-lore-rich-roguelite-adventure)), at the **same Dungeon Train version** as the server |

## Install

The server pack is a small zip with an installer and a list of mods. It holds no mod jars: several
of the mods may not be re-hosted, so the installer downloads each one from where its author
published it and checks the file against a hash.

1. Unzip the pack into an empty folder.
2. Run the installer: `install.sh` or `install.bat` (or `java Install.java` in that folder).
   - It installs the NeoForge server the pack was built for.
   - It downloads every server-side mod into `mods/` (about 330 MB).
   - On a first install it writes `server.properties` with `allow-flight=true` and sets the memory in
     `user_jvm_args.txt`.
3. Start the server: `run.sh` or `run.bat`. The first start stops and asks for the EULA.
4. Read the [Minecraft EULA](https://aka.ms/MinecraftEULA), set `eula=true` in `eula.txt`, start again.
5. Wait for `Done (…)! For help, type "help"`. A new world takes about a minute. The server list
   shows the server a few seconds after that.

The installer never accepts the EULA for you and never touches your world or your config files.

If a download fails, run the installer again. It keeps what it already has.

### Which mods the server gets

The pack is built from the same list as the client modpacks ([`modpack/modpack.config.json`](../../modpack/modpack.config.json)),
at the same pinned versions:

- **Included:** Dungeon Train, Sable, and every modpack mod that runs on a server (58 files).
- **Left out:** client-only mods (shaders, sound, HUD and menu mods). Some of them crash a server,
  so never copy a player's `mods` folder onto the server.
- **Left out, add them yourself if your players use them:** Distant Horizons, Effortless Building,
  WorldEdit and JEI. They are switched off by default in the modpack. Get the same version the
  modpack pins.

A mod Dungeon Train has not approved puts the server in Free Play while it is installed. The
approved list is at [dungeon.training/mods](https://dungeon.training/mods/).

### Hosts with a modpack installer

A host that installs a **Modrinth** modpack as a server can install
[Dungeon Train](https://modrinth.com/modpack/dungeon-train-pack-a-lore-rich-roguelite-adventure) directly: the pack marks which files are
server-side. This is the same mod list as the server pack. Check `allow-flight=true` afterwards.

The CurseForge modpack has no server version.

## Ports and network

| Direction | What | Port |
|---|---|---|
| In | Minecraft (`server-port`) | 25565 TCP by default |
| In, optional | RCON, only if you turn it on (`enable-rcon`). Keep it off the public internet | 25575 TCP by default |
| Out | HTTPS to `brennan.games`, `dungeon.training`, `photos.dungeon.training` | 443 |

Dungeon Train opens no other port.

The outbound calls carry leaderboards, shared carriages and books, bug reports, the approved-mod
check and the Discord notices. If they are blocked the server still runs: the calls fail quietly,
startup may wait a few seconds, and records queue for up to 14 days. Many uploads also need each
player's own consent on their client.

To send less, edit the `[discord]` section of `config/dungeontrain-server.toml`: the six
`…ToDiscord` switches, and `worldInfoToRelay`, which also covers run and death records. Changing
these never affects Ranked play.

## server.properties

| Setting | Use | Why |
|---|---|---|
| `allow-flight` | `true` | Without it, players riding the moving train get kicked for flying. The installer sets it on a first install |
| `level-type` | leave it alone | A new world becomes a Dungeon Train world by itself. The file may still show another value |
| `online-mode` | `true` | Normal account checks |
| `difficulty` | your choice | Each difficulty has its own leaderboard. A change takes effect at the next restart |
| `view-distance` | your choice | The train's length follows it. Lower it first if the server struggles |
| `spawn-monsters` | `true` | `false` ends Ranked play for the world, for good |
| `gamemode` | `survival` | Creative or spectator as the default ends Ranked play for the world, for good |

`pvp` can stay as it is: Dungeon Train already stops players hurting each other (next section).

An existing world never changes type. To start over, stop the server and move the `world` folder away.

## Live or Free Play

You choose what kind of server it is, under `[server]` in `config/dungeontrain-multiplayer-server.toml`:

| Setting | Default | What |
|---|---|---|
| `playMode` | `LIVE` | `LIVE` or `FREE_PLAY`. Restart the server after changing it |
| `kicksBeforeBan` | `3` | Live only. How many times a player is kicked for cheating before the next one is a ban. `0`: banned the first time. `-1`: never banned, only kicked |

A server made before this setting existed is Live too. The server's log says which one it is at start.

**Free Play:** everyone on the server is in Free Play. Cheats work and nobody is kicked. If you set it
back to Live, each player is Ranked again from their next life. An easier gamerule set in the
meantime marks that world for good, so start a new world then.

**Live:** cheats are not allowed.

| What happens | What a Live server does | Counts towards a ban |
|---|---|---|
| A player or an operator runs a cheat command, or turns on something that would put them in Free Play | Shows a warning first. If they cancel, nothing happens. If they continue, they are kicked and the cheat still does not happen | Yes |
| A player joins with a known cheat mod | Kicks them and names the mod | Yes |
| A player joins with a mod that is not approved, or their game sends no mod list | Kicks them and says why. They can come back once it is fixed, and carry on with the same run | No |
| A player's model changes their size | Kicks them and says why | No |
| The console, RCON or a command block runs a cheat command | Does not run it, and says so | No |
| Another mod puts a player in creative or spectator | The switch does not happen | No |

- Operators are warned and kicked like anyone else. Being an operator is not a kick, but an
  operator's own life is still Free Play. `/kick`, `/ban`, `/whitelist` and the other
  [commands that keep Ranked](#console-commands-that-keep-ranked) work in game with no warning.
- A change that puts the whole server in Free Play (an easier gamerule, a changed balance setting, an
  unapproved mod on the server) has nobody to kick. Everyone is in Free Play, as before, and while
  that lasts a Live server kicks nobody. `/dungeontrain server status` says why.
- Kicks are kept in `dungeontrain-live-kicks.json` in the server folder, so a restart or a new world
  does not clear them.
- A ban is an ordinary Minecraft ban. `/pardon <player>` lifts it, and their kicks start from 0 again.

Three commands for the console, or an operator of level 3. They keep Ranked:

| Command | What |
|---|---|
| `/dungeontrain server status` | The mode, the kicks before a ban, and why the server is in Free Play if it is |
| `/dungeontrain server kicks` | Who has been kicked for cheating, and how often |
| `/dungeontrain server kicks reset <player>` | Takes a player's kicks back. It does not lift a ban |

Open to LAN and singleplayer have no mode. Nothing there changes.

## Friends can't hurt friends

Everyone on a server is one party, so by default a player can't hurt, push, burn or slow another
player, nor another player's pets, summoned mobs or converted mobs. Arrows and throws fly past them,
blasts leave them out, and harmful potions don't take. Healing still works, and your own TNT still
hurts you.

To allow it, set `friendlyFire = true` under `[server]` in `config/dungeontrain-multiplayer-server.toml`.
The host of a LAN world has the same file and the same setting. With `friendlyFire = true`,
`pvp=false` in `server.properties` still stops players hurting players.

## Story language and political filter

Lectern stories are the same for everyone on a server, so the server needs one language and one
political filter for them. Both are under `[server]` in
`config/dungeontrain-multiplayer-server.toml`:

| Setting | Default | What it does |
|---|---|---|
| `storyLanguage` | empty | Empty: the language of the first player who joined the world. It is saved with the world and never changes by itself. Or write a code from the list below |
| `politicalFilter` | `AUTO` | Whether lecterns leave out players' stories tagged as political. `AUTO`: on when the story language is Chinese, off otherwise. `ON` or `OFF`: always |

Languages: `en_us`, `de_de`, `es_es`, `es_mx`, `fil_ph`, `fr_fr`, `id_id`, `it_it`, `ja_jp`, `ko_kr`,
`ms_my`, `nl_nl`, `pl_pl`, `pt_br`, `pt_pt`, `ro_ro`, `ru_ru`, `th_th`, `uk_ua`, `vi_vn`, `zh_cn`, `zh_tw`.

- **Set `storyLanguage` if strangers can join**, or the first visitor picks it for you.
- A change needs no restart. Built-in stories follow within seconds, players' stories and books within a minute.
  A lectern someone has already read keeps its page.
- A code that is not in the list is ignored, as if the setting were empty, and the server log says so.
- `storyLanguage` also decides which shared books the server downloads. Which of them a player finds in
  a chest still follows that player's own language and filter.
- Worlds from before this setting take the language of the first player to join after the update.

Neither setting affects Ranked play. A world opened to LAN ignores both and follows its host.

## Server Test (every server, for now)

Server play is new and still being tested, so for now **every world a dedicated server runs is a
Server Test world**. Players see a blue **Server Test** badge and one chat line when they join.

In a Server Test world:

- Nothing counts as Ranked: no leaderboards, no run or death records, no lifetime stats.
- Advancements, Ender Chest, Dungeon Chest, tribute rooms and perks are saved to a separate Server
  Test profile. They never mix with a player's Ranked or Free Play saves, in either direction.
- Nothing is shared out: no books, photos or notes leave the server, and nothing goes to Discord.
- Drifting carriages and rooms from other players still turn up, but only to look at and use: nothing
  done to them on the server is sent back, and ones first built on the server stay there.
- Cheat commands and restricted items stay locked, exactly as in Ranked. [Live and Free
  Play](#live-or-free-play) work already: a Live server warns, kicks and bans.
- Bug reports (`/bug`) still work. Please send them; that is what the testing is for. So does
  `/reportcarriage`, for a carriage that should not be there.

You cannot turn it off, and there is no setting for it. The mark is saved in the world and is
permanent: a world a server has run stays Server Test for good, also in later versions and when
copied into singleplayer. Worlds started before this version are marked the first time a server on
this version loads them. Open to LAN and singleplayer are not affected.

When testing is done, a release will end it. Worlds created on servers from that release on are
ordinary worlds, and the Ranked rules below apply to them. Worlds made during testing stay Server
Test, so plan to start a new world then.

## When a player leaves

Leaving is not a way out of a fight. A player who goes offline for any reason (Disconnect, a crash, a
lost connection, or being removed after 5 minutes away) leaves their body standing on the train.

- The body stands for 4 minutes. Hostile mobs can kill it. Nothing else can: not other players,
  their pets or minions, nor fire, lava or blocks.
- Back within the 4 minutes, the player carries on in the body, with the health it has left.
- If the body is killed, nothing drops there. The player dies the moment they next join, where they
  logged out, and the usual death rules run then. Leaving again first does not avoid it. A totem
  they hold saves them, once.
- The 4 minutes only count while another player is close enough to keep the carriage's mobs awake
  (about 55 blocks). On an empty server, or when the party has moved on, the clock waits and the
  body is still there later.
- Leaving again before stepping back into a body keeps that body, its health and its clock.
- After the 4 minutes the body goes and the player is safe. When they return they land beside the
  carriage they left, not at the front of the train.
- A player joining for the first time lands beside the party member who has travelled least.
- A server restart rebuilds the train: bodies still standing count as safe, and returning players
  land at the front.

No body is left by a player a Live server kicked for their mods or their player model, in Free Play, on Peaceful, by a dead or spectating player, or by someone off the
train (in a tribute room, for example). The same rules apply to guests on a world opened to LAN;
the host leaving closes that world, so the host leaves no body.

## Operators and Ranked play

*These rules apply to server worlds once Server Test has ended. Free Play works the same way today.*

Dungeon Train runs are **Ranked** (they count on leaderboards and keep their rewards) or **Free
Play** (they do not). On a dedicated server Free Play is decided **per player, per life**: it lasts
until that player dies and starts a new life, and it does not spread to the rest of the server.

- **An operator's own life is Free Play** while they are an operator. Other players stay Ranked.
- **A cheat command does not run on a Live server.** A player is warned, then kicked; the console,
  RCON and command blocks are refused. See [Live or Free Play](#live-or-free-play).
- **A player's own mods count for that player only.** Each client reports its mods when it joins. A
  cheat mod, an unapproved mod, or no report at all (after a 30 second wait) gets that player kicked
  from a Live server. Their run stays Ranked, and they carry on with it once the mod is gone.
- **Things that hold for the whole server** cover everyone while they hold: an unapproved mod on
  the server, a changed balance setting.
- **An easier gamerule or server setting marks the world for good** (below). Only a new world is
  Ranked again.

So for a Ranked server: leave it on **Live**, **run it from its console** (or RCON), and keep
operators to people who do not mind their own runs being Free Play.

`/dungeontrain debug fair-play`, from the console, lists every online player's state and why. It is
read-only and keeps Ranked.

### Console commands that keep Ranked

`stop`, `save-all`, `save-off`, `save-on`, `say`, `tellraw`, `title`, `kick`, `ban`, `ban-ip`,
`banlist`, `pardon`, `pardon-ip`, `whitelist`, `list`, `seed`, `reload`, `difficulty`,
`setidletimeout`, `perf`, `jfr`, `neoforge`, `spark`, `op`, `deop`, and Dungeon Backup's
`dtbackup` / `dtrestore`. So do `/dungeontrain server` and its three commands.

### Commands a Live server refuses

Anything else: `give`, `gamemode`, `tp`, `effect`, `gamerule`, `time`, `summon`, `kill` and so on,
and the rest of `/dungeontrain` (`/dt`). To use them, set `playMode` to `FREE_PLAY` and restart.

Gamerules already set in the world, and your config files, still count: an easier one ends Ranked as below.

### Other things that end Ranked

- These gamerules, for the whole world and for good, even if you set them back: `keepInventory` on; `doMobSpawning`,
  `doPatrolSpawning`, `doWardenSpawning`, `doInsomnia`, `fallDamage`, `fireDamage`,
  `drowningDamage`, `freezeDamage` or `mobGriefing` off; `disableRaids` on.
- Changing a balance setting in the config (next section), for everyone while it is changed.

### What players can run

Players without op can use `/bug`, `/log`, `/reporthack`, `/reportcarriage`, `/livereport`,
`/liveappeal`, `/socials`, `/perks`, `/customcontent`, `/dtrebuild`, `/fixconfig`, `/fixaisconfig`,
and the vanilla chat commands (`/msg`, `/me`, `/list`, `/help`). None of them ends Ranked.

`/dungeontrain` (`/dt`) and `/dtp` need operator level 2.

## Config files

A dedicated server reads these from `config/`:

| File | What |
|---|---|
| `dungeontrain-server.toml` | Train, difficulty, books, shared carriages, the Discord and relay switches, intro |
| `dungeontrain-multiplayer-server.toml` | How the server treats its players: [Live or Free Play](#live-or-free-play), kicks before a ban, internet, Adult or Kid, friendly fire, story language, political filter |
| `dungeontrain-common.toml` | A few shared settings |

The `dungeontrain-…-client.toml` files are for players' own games. A server ignores them.

Dungeon Train checks the balance settings against its defaults. **A changed balance setting puts
the server in Free Play until it is put back**: train speed, generation mode, group size, and most of
the `[difficulty]` section. `/fixconfig` puts them back.

Free to change, never affects Ranked:

- `train.numCarriages` (0 means automatic, from view distance)
- The `[discord]` switches and `worldInfoToRelay`
- The `[narrative]` and `[carriage]` sharing switches

Keep these files in `config/`. A copy in `world/serverconfig/` replaces the one in `config/` for that
world, and is checked the same way.

## Updating

Players must be on the same Dungeon Train version as the server. A player on another version may be
refused at login or dropped mid-game, so update the server when your players' modpack updates.

Dungeon Train releases often, sometimes several small releases in a day. You do not need every one:
pick the version your players are on.

1. Tell players, then `stop` the server.
2. Back up the `world` folder.
3. Download the server pack for the version you want and unzip it **over** the server folder:
   - newest: the [server pack link](https://github.com/bh679/dungeon-train-mc/releases/latest/download/dungeontrain-server-pack.zip)
   - a chosen version: its page under [Releases](https://github.com/bh679/dungeon-train-mc/releases), file `dungeontrain-server-pack.zip`
4. Run the installer again. It replaces the mods the pack owns, removes ones the new version
   dropped, installs a newer NeoForge if the pack needs one, and leaves alone your world, your
   configs, `server.properties` and any jar you added to `mods/` yourself.
5. Start the server.

`server-mods.tsv` in the server folder says which version is installed (the `#version` line).

## When something goes wrong

| What you see | What to do |
|---|---|
| `INSTALL FAILED: Java 21 or newer is required` | Install Java 21 and run the installer again |
| `INSTALL FAILED: could not download …` | Check the connection and run the installer again |
| `Missing or unsupported mandatory dependencies` at start, with a list of mod ids | A mod is missing or the wrong version. Run the installer again; do not hand-pick jars |
| The server crashes at start after you added a mod | It is probably client-only. Remove it |
| Players are kicked for flying on the train | Set `allow-flight=true` and restart |
| A player cannot join: `Incompatible client`, a mod or channel mismatch, or "registries with unknown keys" | They are on a different version, or missing a modpack mod. Several of the pack's mods must be on both sides (What Are They Up To, YDM's Weapon Master, Bookshelf, CreativeCore and Potion Level Fix among them), so Dungeon Train and its required mods alone are not enough. They should install the modpack at the server's version |
| Players see a Server Test badge | Every server world is in [Server Test](#server-test-every-server-for-now) for now. Nothing to fix |
| A player was kicked with "This is a Live server" | The message says why. See [Live or Free Play](#live-or-free-play) |
| A player was banned by mistake | `/pardon <player>` in the console |
| `This is a Live server, so … was not run` | The command is a cheat. To allow cheats, set `playMode` to `FREE_PLAY` and restart |
| A player is in Free Play | They are an operator, the server is or was set to Free Play during their life, or a setting above was changed. Run `/dungeontrain debug fair-play` in the console to see why. A new life is Ranked again once the cause is gone; an easier gamerule or server setting is permanent for that world |
| The server is not in the server list right after `Done` | Wait a few seconds; the first tick is long |

Bug reports: `/bug` in game, or #bugs-feedback on the Dungeon Train Discord.

## For maintainers

- The pack is built by [`scripts/modpack/build-serverpack.py`](../../scripts/modpack/build-serverpack.py) from the Modrinth pack index:
  every file whose `env.server` is `required`. The installer is [`modpack/server/Install.java`](../../modpack/server/Install.java).
- `release-modpack-modrinth.yml` attaches `dungeontrain-server-pack.zip` to the GitHub Release of
  every release, cascade ticks included. A release whose Modrinth upload failed has no pack until
  `reupload-modrinth.yml` has run.
- `build.yml`'s `server-boot` job installs the pack with that installer and boots a real server on
  every pull request. Locally: `scripts/serverpack/boot-check.sh` after `./gradlew build`
  (`SERVERPACK_KEEP=1` leaves the server folder in place so a client can join it).
- A mod that turns out to break a dedicated server needs its Modrinth listing to say so
  (`server_side=unsupported`), since that is what the pack reads.
- [`scripts/deptest/`](../../scripts/deptest/README.md) is the slower, on-demand suite for what happens when a dependency is missing.
