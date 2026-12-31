# Network protocol version

`protocol-version.py` works out `DungeonTrainNet.PROTOCOL_VERSION` from the packet code (a hash of
every main Java file that mentions `StreamCodec` or a network byte buffer, and of the enums those
files decode out of other files, and of every file in `liveroom/wire/`, the messages two worlds trade
through the live room relay), plus one fingerprint per file or enum. What it cannot see is
listed at the top of the script. Nobody edits it.

Two builds may join each other only when that version is equal. NeoForge is not what checks it:
every payload is registered on the fixed `WIRE_VERSION`, and `net/handshake/VersionHandshake`
compares the real version at login, so a refused player is told both mod versions and who should
update. `protocol-version.py --check` (CI job `net-checks`) fails if the registrar goes back to the
hash, loses its version, or the handshake stops being registered or stops disconnecting.

Only the two hello packets are required ones. Every other payload goes on the `.optional()` registrar,
because NeoForge refuses a join over a required payload type that only one side has, before the
handshake can name a version. `--check` fails on a payload registered the wrong way round.

## Never change

- `HelloPacket` and `HelloReplyPacket` layouts. They are the only packets two different builds
  both read. `HelloPacketTest` pins their bytes. New data goes in the `spare` block.
- `WIRE_VERSION`. Changing it brings NeoForge's nameless refusal back for every older build.

## Two-build join test

Proves a mismatched pair is refused with the right screen. About 15 minutes.

1. Server from the branch, in its own folder and on ports no other session uses:
   `./gradlew --no-daemon runServer -PserverDir=run-server` (`server.properties`: own `server-port`
   and `rcon.port`, `online-mode=false`, `enforce-secure-profile=false`, `max-tick-time=-1`).
2. Second build: `git worktree add --detach <dir> HEAD`, then add one write to any packet codec
   there (uncommitted) so its hash differs. Mute it first (`soundCategory_master:0.0` in
   `run/options.txt`).
3. From that worktree: `./gradlew --no-daemon runClient -PquickJoin=127.0.0.1:<port>
   -Pmod_version=<higher or lower> -PclientUsername=<name>`.
4. Expect, on the server: `[DungeonTrain] Refused <name>: they have Dungeon Train X (protocol …),
   this side has Y (protocol …). Outcome JOINER_AHEAD|JOINER_BEHIND. Packet files that differ: […]`.
   On the client: `Client disconnected with reason: Different Dungeon Train versions. …` and
   `VersionMismatchScreen` on screen.
5. Control: a client from the unchanged branch joins (`<name> joined the game`).
6. Operator notice: `op` the joined control player over RCON, repeat step 3, and read the yellow
   `could not join` line in that client's `run/logs/latest.log`.

A build from before the handshake still gets NeoForge's own channel table against a newer one.
