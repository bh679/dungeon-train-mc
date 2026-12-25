Dungeon Train dedicated-server pack
===================================

Full guide: https://github.com/bh679/dungeon-train-mc/blob/main/docs/guides/server.md

You need Java 21 or newer and an internet connection for the install.

Install
  1. Unzip this pack into an empty folder.
  2. Run install.sh (macOS, Linux) or install.bat (Windows).
     It installs the NeoForge server and downloads the mods into mods/.
  3. Run run.sh or run.bat once. It stops and asks you to accept the Minecraft EULA.
  4. Read the EULA, set eula=true in eula.txt, and run it again.

Update
  1. Stop the server and back up your world folder.
  2. Unzip the newer pack over this folder.
  3. Run the installer again. It replaces the pack's mods and leaves your world, your configs
     and any jars you added yourself alone.

Players must run the same Dungeon Train version as the server.

This pack holds no mod jars. The installer downloads each one from where its author published it
and checks it against the hash in server-mods.tsv.
