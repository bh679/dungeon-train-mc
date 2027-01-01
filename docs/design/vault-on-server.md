# The vault on the server

Design agreed with Brennan on 2026-12-25; stage 2 built 2027-01-01. Stage 1 (advancements follow the
player) is `player/ProgressFollow`.

## The design

- A **vault** is one difficulty's Ender Chest, Dungeon Chest, Tribute Chest and room, and perk spending.
  The server (the relay) keeps it per account and difficulty as whole numbered copies, one computer
  holding it at a time. Host files are a working copy; the server's copy replaces them at join.
- Free Play never goes to the vault.
- Offline play is singleplayer only. An offline session on a computer that no longer holds the vault
  has its chest changes refused outright.
- Once a second computer is seen on an account, each computer shows a one-time "Multiple computers
  detected" popup, then a reminder whenever a world starts offline.
- Quitting while online hands the vault back.

## Stages

1. Progress follows you. Live.
2. **Vault on the server, watching only. Built (this page).**
3. Vault live for singleplayer and LAN/Essential hosts.
4. Guests and dedicated servers. Undecided: whether items earned on an unknown dedicated server stay in
   that server's own pool or enter the main vault with a record of origin.
5. Clean-up.

## Stage 2 as built: watching only

Nothing the server answers is put into the game. No chest is read or written by this code.

**Game** (`vault/VaultWatch`, `vault/VaultState`, `net/relay/VaultOpenClient`)
- Each player backup of a ranked run on the player's own game carries a `vault` field: this computer's
  tag (`data/InstallTag`), the difficulty, which of the backup's chests are that difficulty's, the number
  the server last gave this computer, the world's market id and counter, and `release` on logout or
  server stop. Never Free Play, a test world or a dedicated server.
- 30 seconds into a session the game tells the server the vault is in use here (`POST /vault/open`),
  with the player's own proof. The answer is logged only.
- The numbers are kept in `dungeontrain/vault-state/<uuid>.json`, sealed.

**Server** (dp-relay `player-vault.js`)
- Builds the vault from proven uploads only, so dedicated servers and LAN guests never reach it.
- A changed part makes the next number. Every upload is accepted. What stage 3 would have done is
  recorded as an event: `new_computer`, `took_over`, `would_replace`, `would_refuse`, `world_went_back`.
- Totals: the relay's `/health` (`playerVault`) and admin `GET /<ADMIN_CAP>/vault-watch`; one player:
  `GET /<ADMIN_CAP>/vault/<uuid>`. Off switch: `PLAYER_VAULT=off`.

**Known limits**
- A tribute room is named in the vault by its backup copy, and carries no number of its own: a room
  changed on a computer that is behind raises no event.
- With difficulties not kept apart (`difficultyIsolatedStash` off), every difficulty's vault names the
  same Dungeon Chest and Ender Chest.
- Backups wait up to two minutes, so the server can be that far behind a crash.
