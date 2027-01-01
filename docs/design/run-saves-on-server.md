# Run saves on the server (multiplayer saving)

Design agreed with Brennan on 2026-12-26. Step 1 is built on `dev/server-saves-that-wake` (mod) and
`dev/nap-follow` (relay). The 4-minute body of step 3 is built (see "The body, as built" below). Step 2
is built for LAN worlds, with step 4's move to singleplayer (see "LAN saves, as built"). Not started:
dedicated servers, and Abandon replacing Disconnect.

## Why

A player asked for saving in multiplayer. Today a bed save copies only the host, then deletes the
world, so the bed refuses whenever a friend has played there ("Another player's things are saved in
this world. No nap here.", `nap/NapGuests`). A host with friends has no working save, and their pause
menu only offers the red "Abandon This Run".

With each player's life kept on the Dungeon Train server (the relay), a world is disposable again.

## The whole design

**The save**
- A save is one player's life: gear, run progress, how far along the train. A bed save already holds this.
- The server keeps one active save per account and difficulty. That copy is the real one.
- The local file is a working copy for offline singleplayer and uploads when next online.
- One computer or world holds a save at a time, as with the Ender Chest plan (`relay-primary-player-storage`).
- Free Play saves stay local. So do saves of players who cannot prove a real Minecraft account.

**Beds in multiplayer**
- Anyone can bed save: host, guest, or a player on a dedicated server. It saves only them and they leave.
- The world stays up for whoever is still on it.
- When the host bed saves with guests on, each guest's life is saved too and the world closes.

**Rules Brennan set**
- With an active save, joining a different server or LAN world, or starting a new one, is refused
  until that run ends (death or abandon).
- A save belongs to the world it was made in, by world ID (`util/WorldIds`: seed plus level name). The
  ID survives rehosting and changes when the host regenerates the world. Same for dedicated servers.
- Reboard on a multiplayer save joins its world straight away when that world can be joined. No popup.
- When that world cannot be reached (host offline, server down, world regenerated), a confirmation
  offers to move the run to singleplayer. This is one way: the run can never rejoin that world. It is
  the only popup in the design.
- Multiplayer pause menu: Disconnect is removed and the red Abandon takes its place. Ways out of a
  multiplayer run are a bed, dying or abandoning.
- A player who drops (timeout, crash, closed game, removed for being away) leaves their body on the
  train for 4 minutes. It can be killed. Reconnect inside that and carry on. Still alive at 4 minutes,
  the life is saved to the server. An away player is removed at 5 minutes, then the same 4 minutes run.

## Build order

1. **Server keeps saves that can wake.** Singleplayer only. A save follows the player between
   computers and a lost save file comes back.
2. **Beds work in multiplayer.** Guest and host bed saves tied to the world ID; joining elsewhere with
   an active save refused; Reboard auto-joins the save's world.
3. **Leaving rules.** Abandon replaces Disconnect; the 4-minute body.
4. **Move to singleplayer.** The one-way confirmation.

## Step 1 in detail

**Behaviour**
- At the title screen, once per launch, with internet features on, the game tells the server which
  saves are waiting here and a tag for this computer (a hash of the install key, never the key).
- The server hands its save to one computer at a time. The old copy stops working.
- Only clean saves move by themselves: proven account, ranked, none of the existing admin warnings
  (edited file, hacked gear, already woken, a death since). Others stay admin-only as today.
- A save woken offline on a computer that no longer holds it makes that run Free Play when the game
  next reaches the server (agreed with the approved plan).
- Server off switch: `NAP_FOLLOW=off`. Server change deploys before the mod release.

**What the player sees: one hover line, nothing else**

The only new text is a tooltip on the Reboard button: **"24 Dec run from another computer"**
(the save's date; no carriage number). No popups, no cards.

| Case | Button | Hover line |
|---|---|---|
| Save arrives, none here | Reboard | 24 Dec run from another computer |
| Save arrives, a different run was saved here (server's replaces it, no choice offered) | Reboard | 24 Dec run from another computer |
| Save left for another computer | New World | none |
| Run saved on this computer (unchanged) | Reboard | none |
| Offline with a local save (unchanged) | Reboard Offline | existing status line, e.g. "No internet" |

- The line stays until that run is woken.
- A replaced local run's copy stays on the server so support can put it back.
- The tooltip goes beside the button's existing online status lines (`client/NewWorldLook`,
  `gui.dungeontrain.new_world.reason.*`).

**Confirmed by Brennan 2026-12-26:** the server's save always wins over a different run saved here.

**As built (differences from the first plan)**
- The computer's tag is its own random file (`dungeontrain/.install-tag`), not a hash of the install
  key: asking for a tag at the title screen must never create the install key.
- A save that moved away leaves this computer's nap list but is not marked "woke", so the same save
  can be handed back later.
- Saves uploaded by older game versions have no known holder. They are adopted by the computer that
  still has them waiting and never move by themselves before that.
- Only a save with no admin warning moves. A death in any run since the save counts as a warning, so
  a player who died on another difficulty after saving keeps that save on its own computer.
- The hover line shows only for a save that came from another computer, not for a lost file put back.

## The body, as built (2026-12-30)

Code: `player/SafeLeave` (who leaves one), `player/leave/` (the body, its saved record, where a
returning player lands). Player-facing rules: `docs/guides/server.md`, "When a player leaves".

Differences from the bullet above, agreed with Brennan on 2026-12-30:
- The 4 minutes count only while the body is loaded and a player is within 128 blocks of it, so
  leaving a server empty is no way to wait them out.
- Other players cannot hurt the body.
- A killed body drops nothing. The player dies when they next join, so every death rule runs on the
  real player.
- A body that lasts its time just goes: there is no multiplayer save to take yet (step 2). That is
  where one belongs.
- Disconnect is still on the pause menu; replacing it with Abandon is the rest of step 3.
- Returning players land by the carriage they left, and new players beside the party member who has
  travelled least, instead of at the front of the train.

### Rules tightened (2026-12-30, same day)

Agreed with Brennan:
- A killed body's death stays owed until the player has died for it. It lands on their first tick
  back, where they logged out, and is dealt again each tick while anything refuses it. A totem in
  hand still saves them.
- Only a hostile mob acting for itself hurts or targets a body (`BodyHarm`): no player, minion,
  converted mob, pet or golem, and nothing in the world. `/kill` does nothing to one.
- The clock runs only while the body's carriage keeps its mobs (`BodyClock`, the 55 blocks of
  `ContentsDespawnController`), not the 128 blocks above.
- Leaving again before stepping back in keeps the old body and clock.
- A killed body's record is written to disk at once, with what killed it, which the death report uses.

Unchanged: a server start still counts standing bodies as lasted, since trains are rebuilt then.

## LAN saves, as built (2026-12-31)

Agreed with Brennan on 2026-12-30/31. Code: `nap/party/` (server side), `client/nap/party/` (screens,
finding the friend's world), `net/party/` (packets).

**The run ID, not `WorldIds`.** A shared world has a random run ID and a signing key
(`PartyRunData`). The host's save carries both, so the fresh world their Reboard makes is still the
same shared run. As in singleplayer, anything built in the old world is gone.

**A guest's save** (`GuestHandOver`)
- The host's game captures the guest, signs the run and sends it. The guest's game stores it, uploads its
  copy as for any save, and answers. Only then does the host forget it. No answer in 10 seconds: the host
  keeps it (`HeldRun`) and hands it over at the guest's next join.
- The guest leaves with no body. A guest alone at a bed saves only themself.
- Edited, already used or someone else's runs are refused at the next join (`RunSignature`, the used list).

**The host's bed** (`PartySave`, `PartyVote`, `PartyReadiness`; screen `PartyPromptScreen`)

| State | Main button |
|---|---|
| Someone not ready, not asked | Request Sleep |
| Asked, someone still not ready | Main Menu & Kill (red) |
| Waiting for answers, 2 minutes | Cancel |
| Everyone safe | Save All |

- Safe: at a bed, Respawn Anchor or Respawn Obelisk, or on solid ground with no hostile mob near (the bed's
  own distance). Everyone else is Not Save Ready.
- Yes, or no answer in 2 minutes: the save goes ahead. Safe players are saved, the rest die.
  Someone in the air at that moment is saved too if no mob is near and they were on the ground in the last 5 seconds.
- One no: nobody is saved, nobody dies, back to Request Sleep.
- Players who left earlier are read from the world's files (`AwayRuns`) and wake when they next join. A body
  killed while its player was away still means death.
- After a crash the same happens through `CrashNapRecovery`.

**Reboard**
- Host: the fresh world opens to LAN by itself (`HostLanOpener`), on the same port when it is free.
- Guest: the button finds the world by the run ID in its LAN announcement, else at its last address, and
  joins. Unreachable: "Move run" makes it an ordinary singleplayer save, for good.
- A player with a saved run on that difficulty, solo or shared, can't join another world until it is over
  (`RunAskTask`, during login).

## What exists already

- Mod: `nap/NapStore` (local saves, sealed per install, wake once), `backup/NapBackupUpload` (uploads a
  copy of every save), `nap/NapWakeReports` (tells the server a save woke), `nap/NapRestore` +
  `net/relay/NapRestoreClient` + `client/crash/NapRestorePromptHandler` (an admin-queued restore:
  signed document, one-time claim, re-seal, answer).
- Relay (`dp-relay`): `nap-backups.js`, `nap-restores.js`, `nap-wakes.js`, `nap-check.js`,
  `nap-warnings.js`, `nap-backups-routes.js`, `owner-proof.js`.
- Step 1 reuses the restore path, with the server queuing the restore itself.

## A dead LAN party starts again together, as built (2027-01-01)

Code: `player/restart/` (rules and server side), `net/party/Restart*` and `NextTrainPacket`, `client/party/`.

- Once nobody on a shared run world is alive, `DeadSpectatorEvents` asks `PartyRestart.holds` before it returns the
  party. The host chooses **New Train** or **Back to This Train**; no choice in 2 minutes is back to this train.
  While the host isn't back from their own death for 2 minutes, a guest may send the party back.
- New Train asks everyone in a tribute room or on the death screen (`PartyVote`'s rules: one no stops it, no answer
  in 2 minutes is a yes). Rooms are saved to disk before anyone leaves; a failed save keeps the party here.
- The host's server makes up the next run id first and tells the guests, who leave by themselves. The new world
  takes that id (`NextPartyRun`) and opens to LAN on the same port, so guests find it as they find a saved run
  (`FollowParty`, `LanRunFinder.await`). Through Essential the guest has a Join button, and the host is told to host again.
- The old world is deleted only if nobody else has an unfinished run in it (`PartyLives`).
- `CloseWorldWarning` stands in front of every way the host can close a shared world while `PartyLives` lists anyone:
  alive, left with their body still on the train, or away with a run that isn't over. It comes before the item warnings.

## Step 1 files (from the approved plan, cards removed)

Mod:
- `data/InstallTag.java` (new): public tag hashed from `InstallKey`.
- `net/relay/NapFollowClient.java` (new): the title screen request; signed offer and moved list.
- `client/crash/NapRestorePromptHandler.java`: run the follow check; feed an offer into `handle`; apply the moved list.
- `nap/NapStore.java`, `nap/NapAppliedLog.java`: void a moved save (mark used, delete file); replace a local save with the server's.
- `client/NewWorldLook.java` and the title screen row: the hover line; remember which waiting save came from the server.
- `backup/NapBackupUpload.java`, `nap/NapWakeReports.java`, `net/relay/NapRestoreClient.java`: send the computer tag.
- `cheat/`: Free Play cause for a run woken from a moved save.
- Lang: one tooltip line and one Free Play cause, all locales; `translation_examples.json`.
- Tests under `src/test/.../nap/`.

Relay:
- `nap-follow.js` (new) and tests: pick the clean save, auto-queue its restore, moved list, off switch.
- `nap-backups.js`, `nap-restores.js`, `nap-wakes.js`: `holder` column.
- `nap-backups-routes.js`: `POST /<CAP>/nap-follow/sync`, proof required.
- `nap-warnings.js`: woke on a computer that no longer held it.
- Explorer Naps panel: holder and "auto" restores.

## Testing (step 1)

Local relay with a stand-in for the Mojang check (recipe in the "progress follows you" notes), two game
folders as two computers:
1. Bed save on A, launch B: Reboard with the hover line; wakes at the same depth, same gear, ranked.
2. Launch A: button reads New World; the save cannot wake.
3. Delete A's save file before any move, relaunch A: it comes back.
4. B has its own saved run when the server's arrives: replaced, hover line shown.
5. A offline wakes its old copy, then goes online: Free Play.
6. Consent off, and an old relay (404): behaves as today.
