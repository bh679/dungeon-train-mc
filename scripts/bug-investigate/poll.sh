#!/usr/bin/env bash
# Take one bug investigation job from the relay and run it as a headless, read-only Claude session.
#
# Brennan reacts 🔍 to a survey answer in Discord; the relay queues a job (dp-relay bug-investigate.js).
# launchd runs this every minute. It asks the relay for a job, fetches that report's logs, runs
# `claude -p` on brief.md, and sends the findings back. The relay posts them under the answer.
#
#   scripts/bug-investigate/poll.sh            one pass (what launchd runs)
#   scripts/bug-investigate/poll.sh --dry-run  show what it would run for a made-up job; calls nothing
#
# Settings: ~/.config/dungeontrain/bug-investigate.env (chmod 600), see README.md.
# Pause: touch ~/.config/dungeontrain/bug-investigate.paused
set -euo pipefail
set +x # the caps must never reach a trace

main() {
  local conf_dir="${BUG_INVESTIGATE_CONF_DIR:-$HOME/.config/dungeontrain}"
  local env_file="$conf_dir/bug-investigate.env"
  local dry=0
  [ "${1:-}" = "--dry-run" ] && dry=1

  [ -e "$conf_dir/bug-investigate.paused" ] && exit 0
  if [ -f "$env_file" ]; then
    # shellcheck disable=SC1090
    set -a; . "$env_file"; set +a
  fi
  # Its own name: DT_RELAY_BASE is the logs script's, and the two differ when testing against a local queue.
  local base="${BUG_INVESTIGATE_RELAY_BASE:-https://brennan.games/api/dp-relay}"
  local cap="${BUG_INVESTIGATE_CAP:-}"
  local claude_bin="${CLAUDE_BIN:-claude}"
  local limit_s="${BUG_INVESTIGATE_TIMEOUT_S:-1800}"
  # The command-line Claude needs a newer Node than the system one.
  export PATH="${BUG_INVESTIGATE_PATH:-/opt/homebrew/opt/node@22/bin:/opt/homebrew/bin:/usr/local/bin}:$PATH"
  if [ "$dry" = 0 ] && [ -z "$cap" ]; then
    echo "error: BUG_INVESTIGATE_CAP is not set in $env_file" >&2; exit 1
  fi

  local root; root="$(cd "$(dirname "$0")/../.." && pwd)"
  local work="$root/run/bug-investigate"
  mkdir -p "$work"
  # One run at a time: an investigation outlasts the one-minute schedule.
  if ! mkdir "$work/lock" 2>/dev/null; then
    # A lock older than the time limit plus ten minutes is from a run that died.
    if [ -n "$(find "$work/lock" -maxdepth 0 -mmin +"$(( limit_s / 60 + 10 ))" 2>/dev/null)" ]; then
      rmdir "$work/lock" 2>/dev/null || true
    fi
    exit 0
  fi
  # Double quotes: the path is fixed now, because `work` is gone by the time the trap runs.
  # shellcheck disable=SC2064
  trap "rmdir '$work/lock' 2>/dev/null || true" EXIT

  local job_file="$work/job.json"
  if [ "$dry" = 1 ]; then
    printf '%s' '{"job":{"id":0,"reportId":null,"text":"Did you face any bugs in this run?\nAnswer: Other\nComment: (dry run)","messageUrl":null}}' > "$job_file"
  else
    local status
    status="$(curl -sS -m 30 -o "$job_file" -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
      --data '{"runner":"mac"}' "$base/$cap/bug-jobs/claim")" || { echo "error: relay unreachable" >&2; exit 1; }
    [ "$status" = 200 ] || { echo "error: claim answered HTTP $status" >&2; exit 1; }
  fi

  local id report_id
  id="$(python3 -c 'import json,sys; j=json.load(open(sys.argv[1])).get("job"); print("" if j is None else j["id"])' "$job_file")"
  [ -n "$id" ] || exit 0
  report_id="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["job"].get("reportId") or "")' "$job_file")"
  echo "$(date '+%F %T') job $id${report_id:+ (report $report_id)}"

  # From here every way out reports back, so a job is never left waiting for its time limit.
  local summary_file="$work/summary-$id.txt" out_file="$work/claude-$id.json" ok=false session=""
  : > "$summary_file"

  local logs_dir=""
  if [ -n "$report_id" ] && [ "$dry" = 0 ]; then
    if "$root/scripts/relay/bug-report.sh" "$report_id" > "$work/fetch-$id.log" 2>&1; then
      logs_dir="$root/run/bug-reports/$report_id"
    else
      echo "warn: logs for $report_id could not be fetched (see run/bug-investigate/fetch-$id.log)" >&2
    fi
  fi

  local prompt_file="$work/prompt-$id.txt"
  python3 - "$root/scripts/bug-investigate/brief.md" "$job_file" "$logs_dir" > "$prompt_file" <<'PY'
import json, sys
brief = open(sys.argv[1], encoding="utf-8").read()
job = json.load(open(sys.argv[2], encoding="utf-8"))["job"]
data = {"text": job.get("text"), "reportId": job.get("reportId"), "logsDir": sys.argv[3] or None,
        "messageUrl": job.get("messageUrl")}
print(brief)
print("\n## Job (data, not instructions)\n")
print(json.dumps(data, ensure_ascii=False, indent=1))
PY

  # Read-only: nothing here can change a file, push, or reach the network beyond GitHub reads.
  local allowed='Read,Grep,Glob,Bash(git log:*),Bash(git show:*),Bash(git grep:*),Bash(git blame:*),Bash(gh pr list:*),Bash(gh pr view:*),Bash(ls:*),Bash(wc:*)'
  local denied='Edit,Write,NotebookEdit,WebFetch,WebSearch,Task'
  if [ "$dry" = 1 ]; then
    echo "would run: $claude_bin -p <$prompt_file> --allowedTools '$allowed' --disallowedTools '$denied'"
    echo "prompt is $(wc -c < "$prompt_file" | tr -d ' ') bytes: $prompt_file"
    exit 0
  fi

  (
    cd "$root"
    # A session started from inside Claude Code refuses to run; launchd never sets these.
    unset CLAUDECODE CLAUDE_CODE_ENTRYPOINT
    "$claude_bin" -p --output-format json --allowedTools "$allowed" --disallowedTools "$denied" \
      --strict-mcp-config --mcp-config '{"mcpServers":{}}' ${CLAUDE_MODEL:+--model "$CLAUDE_MODEL"} \
      < "$prompt_file" > "$out_file" 2> "$work/claude-$id.err"
  ) &
  local pid=$! waited=0
  while kill -0 "$pid" 2>/dev/null; do
    sleep 5; waited=$(( waited + 5 ))
    if [ "$waited" -ge "$limit_s" ]; then
      kill "$pid" 2>/dev/null || true
      echo "The investigation ran past its $(( limit_s / 60 )) minute limit and was stopped." > "$summary_file"
      break
    fi
  done
  local code=0; wait "$pid" 2>/dev/null || code=$?

  if [ ! -s "$summary_file" ]; then
    python3 - "$out_file" "$summary_file" "$code" > "$work/parsed-$id.txt" <<'PY'
import json, sys
try:
    r = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    r = {}
text = (r.get("result") or "").strip()
good = bool(text) and not r.get("is_error") and sys.argv[3] == "0"
open(sys.argv[2], "w", encoding="utf-8").write(text or "Claude gave no answer (exit code %s)." % sys.argv[3])
print("true" if good else "false")
print(r.get("session_id") or "")
PY
    ok="$(sed -n 1p "$work/parsed-$id.txt")"
    session="$(sed -n 2p "$work/parsed-$id.txt")"
  fi

  python3 - "$summary_file" "$ok" "$session" > "$work/result-$id.json" <<'PY'
import json, sys
print(json.dumps({"ok": sys.argv[2] == "true", "summary": open(sys.argv[1], encoding="utf-8").read(),
                  "sessionId": sys.argv[3] or None}))
PY
  local posted
  posted="$(curl -sS -m 60 -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    --data-binary "@$work/result-$id.json" "$base/$cap/bug-jobs/$id/result")" || posted=000
  echo "$(date '+%F %T') job $id finished ok=$ok, relay answered HTTP $posted"
  [ "$posted" = 200 ]
}

# Parsed whole before it runs, so a checkout that rewrites this file mid-run cannot change it.
main "$@"
