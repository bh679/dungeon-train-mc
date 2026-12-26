# Bug investigations from a Discord react

Brennan reacts 🔍 to an answer in the survey channel. Claude looks into it and the findings appear in a
thread on that answer.

```
🔍 by Brennan  →  relay queues a job, adds 👀
              →  this Mac takes it within a minute (poll.sh, headless and read-only)
                 or, after 3 minutes with no Mac, a cloud routine takes it
              →  findings posted in a thread on the answer, then ✅ (❌ if it failed)
```

Only Brennan's react counts: the relay compares the reactor with one Discord user id
(`BUG_INVESTIGATE_OWNER_ID`), and only on posts the survey webhook made. The rules and the queue are in
dp-relay `bug-investigate.js`. Ten jobs a day; the next gets ⏳. Reacting again on a ❌ queues it again.

The session only investigates. It cannot edit files, commit, push or post: `poll.sh` gives it a read-only
tool list, and the relay writes the Discord thread with mentions off. What it is told is `brief.md`.

## Set up the Mac

1. A checkout that stays on main, used for nothing else:
   ```bash
   git -C ~/Projects/DungeonTrainCraft worktree add --detach ~/Projects/DungeonTrainCraft-worktrees/bug-investigate origin/main
   ```
2. The settings file, readable by you only:
   ```bash
   mkdir -p ~/.config/dungeontrain && touch ~/.config/dungeontrain/bug-investigate.env && chmod 600 ~/.config/dungeontrain/bug-investigate.env
   ```
   | Key | What |
   |---|---|
   | `BUG_INVESTIGATE_CAP` | The relay's queue secret (its `.env`). Required. |
   | `LOGS_ADMIN_CAP` | Optional. Without it `scripts/relay/bug-report.sh` reads it over SSH each run. |
   | `CLAUDE_BIN`, `CLAUDE_MODEL`, `BUG_INVESTIGATE_TIMEOUT_S` | Optional. Defaults: `claude`, its own default model, 1800. |
3. The schedule:
   ```bash
   sed -e "s|__CHECKOUT__|$HOME/Projects/DungeonTrainCraft-worktrees/bug-investigate|" -e "s|__HOME__|$HOME|g" \
     scripts/bug-investigate/games.dungeontrain.bug-investigate.plist > ~/Library/LaunchAgents/games.dungeontrain.bug-investigate.plist
   launchctl load ~/Library/LaunchAgents/games.dungeontrain.bug-investigate.plist
   ```

The command-line `claude` must be signed in (`claude` once in a terminal) and needs Node 22 or newer, which
`poll.sh` puts first on its `PATH`.

## Run it

| Want to | Do |
|---|---|
| Pause | `touch ~/.config/dungeontrain/bug-investigate.paused` (remove it to resume) |
| Stop for good | `launchctl unload ~/Library/LaunchAgents/games.dungeontrain.bug-investigate.plist` |
| See what it did | `~/Library/Logs/dungeontrain-bug-investigate.log`, and `run/bug-investigate/` in the checkout |
| Pick a session up | The thread's last line: `claude --resume <id>`, run in the checkout |
| Try it without the relay | `scripts/bug-investigate/poll.sh --dry-run` |
| Update the brief | Merge to main, then `git -C <checkout> fetch && git -C <checkout> checkout --detach origin/main` |

## The cloud routine

Made once at claude.ai/code/routines, on this repo, with an API trigger. Its prompt: "Read
`scripts/bug-investigate/brief.md` and follow it for the job in the trigger text. Fetch the logs with
`scripts/relay/bug-report.sh <reportId>`. When done, POST `{ok, summary}` to
`$DT_RELAY_BASE/$BUG_INVESTIGATE_CAP/bug-jobs/<id>/result`." Its environment holds `BUG_INVESTIGATE_CAP` and
`LOGS_ADMIN_CAP` and may reach `brennan.games`. The routine's fire URL and token go in the relay's `.env`
(`BUG_INVESTIGATE_ROUTINE_URL`, `BUG_INVESTIGATE_ROUTINE_TOKEN`) and nowhere else.
