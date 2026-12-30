# Bug investigations from a Discord react

Brennan reacts 🔍 to an answer in the survey channel. A Claude session about it opens in the Claude app, and
the findings are there.

```
🔍 by Brennan  →  relay queues a job, adds 👀
              →  this Mac takes it within a minute (poll.sh → runner.py) and opens a session
              →  the session investigates and answers; the relay adds 📝 (❌ if it failed)
              →  Brennan replies in that session to go on, such as planning the fix
```

Each react is its own session, named `<player>: <report id>`, in its own worktree
(`.claude/worktrees/bug-<report id>`, branch `dev/bug-<report id>`, cut from the latest main). Up to five run at
once; the rest wait. Nothing a session writes is posted to Discord.

Only Brennan's react counts: the relay compares the reactor with one Discord user id
(`BUG_INVESTIGATE_OWNER_ID`), and only on posts the survey webhook made. The rules and the queue are in
dp-relay `bug-investigate.js`. Ten jobs a day; the next gets ⏳. Reacting again on a ❌ queues it again.

**How it gets into the app.** The app's sidebar lists terminal sessions, so `runner.py` starts an ordinary one in
`tmux` (socket `dt-bugs`). When it has answered, a Stop hook closes the terminal side and the app can carry it on.
This is not in Claude's documentation: if an app update stops listing them, `claude --desktop --resume <id>` in the
worktree still opens one.

**Opus 5.6, medium effort, auto mode.** Every session starts that way (`--model claude-opus-5-6 --effort medium
--permission-mode auto`; the `opus` alias can lag behind, so the name is exact: raise `DEFAULT_MODEL` in `runner.py`
when a newer Opus is out). A player's words and logs are untrusted, and nobody is there to answer questions, so auto
mode's check decides each action, and `brief.md` has the session only investigate until Brennan replies.
`--setting-sources user` matters: the repo's `.claude/settings.json` allows every shell command and would skip that
check. The relay's keys are kept out of the session.

Sessions never update Claude themselves (`DISABLE_AUTOUPDATER`): closing one mid-update removes the `claude` command.
Update it now and then with `claude update`.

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
   | `CLAUDE_BIN`, `CLAUDE_MODEL`, `CLAUDE_EFFORT`, `BUG_INVESTIGATE_TIMEOUT_S` | Optional. Defaults: `claude`, `claude-opus-5-6`, `medium`, 1800 (seconds a session may take). |
3. The schedule:
   ```bash
   sed -e "s|__CHECKOUT__|$HOME/Projects/DungeonTrainCraft-worktrees/bug-investigate|" -e "s|__HOME__|$HOME|g" \
     scripts/bug-investigate/games.dungeontrain.bug-investigate.plist > ~/Library/LaunchAgents/games.dungeontrain.bug-investigate.plist
   launchctl load ~/Library/LaunchAgents/games.dungeontrain.bug-investigate.plist
   ```

The command-line `claude` must be signed in (`claude` once in a terminal) and needs Node 22 or newer, which
`poll.sh` puts first on its `PATH`. `tmux` comes from Homebrew (`brew install tmux`).

## Run it

| Want to | Do |
|---|---|
| Pause (new reacts wait) | `touch ~/.config/dungeontrain/bug-investigate.paused` (remove it to resume) |
| Stop for good | `launchctl unload ~/Library/LaunchAgents/games.dungeontrain.bug-investigate.plist` |
| See what it did | `~/Library/Logs/dungeontrain-bug-investigate.log` |
| Watch one run | `tmux -L dt-bugs attach -t job-<number>` (leave with Ctrl-B, then D) |
| Try it without the relay | `scripts/bug-investigate/poll.sh --dry-run` |
| Test it | `python3 scripts/bug-investigate/test_runner.py` |
| Update the brief | Merge to main: sessions start from the latest main |
| Update the runner | Merge to main, then `git -C <checkout> fetch && git -C <checkout> checkout --detach origin/main` |

## Worktrees

A session's worktree is removed two weeks after it was last used, and only if nothing in it changed and no commit was
added. Any other is left alone for good.

## The cloud routine

Not set up. The relay only uses it when `BUG_INVESTIGATE_ROUTINE_URL` is set and no Mac has taken a job in 3 minutes.

Made once at claude.ai/code/routines, on this repo, with an API trigger. Its prompt: "Read
`scripts/bug-investigate/brief.md` and follow it for the job in the trigger text. Fetch the logs with
`scripts/relay/bug-report.sh <reportId>`. When done, POST `{ok, sessionId}` to
`$DT_RELAY_BASE/$BUG_INVESTIGATE_CAP/bug-jobs/<id>/result`." Its environment holds `BUG_INVESTIGATE_CAP` and
`LOGS_ADMIN_CAP` and may reach `brennan.games`. The routine's fire URL and token go in the relay's `.env`
(`BUG_INVESTIGATE_ROUTINE_URL`, `BUG_INVESTIGATE_ROUTINE_TOKEN`) and nowhere else.
