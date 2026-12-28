#!/usr/bin/env bash
# One pass of the bug investigation runner, started every minute by launchd. The work is in runner.py.
#
#   scripts/bug-investigate/poll.sh            one pass
#   scripts/bug-investigate/poll.sh --dry-run  show the session a made-up job would get; starts nothing
#
# Settings: ~/.config/dungeontrain/bug-investigate.env (chmod 600), see README.md.
# Pause: touch ~/.config/dungeontrain/bug-investigate.paused
set -euo pipefail
set +x # the caps must never reach a trace
# The command-line Claude needs a newer Node than the system one; tmux is Homebrew's.
export PATH="${BUG_INVESTIGATE_PATH:-/opt/homebrew/opt/node@22/bin:/opt/homebrew/bin:/usr/local/bin}:$PATH"
exec python3 "$(cd "$(dirname "$0")" && pwd)/runner.py" "${1:-pass}"
