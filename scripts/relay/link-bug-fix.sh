#!/usr/bin/env bash
# Tell the relay which player bug reports a fix is for: each reporter then gets a "your bug is fixed" note
# when the changelog entry ships, and the fix counts for them on the dashboard's Bug reporters page.
#
#   scripts/relay/link-bug-fix.sh <changelog entry id> <pr number> <report>…
#   scripts/relay/link-bug-fix.sh horses-keep-up 3900 7K3QX9MD
#
# A report is the 8-character id on its Discord post, or the Discord message id of the survey answer.
# --silent (first) counts the fix without a note. Linking the same report twice is safe.
#
# The admin secret is read from the relay box's .env over SSH (alias Brennan.Games2) and never printed.
# Overrides for a local relay: DT_RELAY_BASE=http://127.0.0.1:3000 LOGS_ADMIN_CAP=<cap>.
set -euo pipefail
set +x # the cap must never reach a trace

silent=false
if [ "${1:-}" = "--silent" ]; then silent=true; shift; fi
if [ "$#" -lt 3 ] || ! printf '%s' "$2" | grep -Eq '^[0-9]+$'; then
  echo "usage: $0 [--silent] <changelog entry id> <pr number> <report id>…" >&2
  exit 2
fi
entry="$1"; pr="$2"; shift 2

root="$(cd "$(dirname "$0")/../.." && pwd)"
if [ ! -f "$root/.github/release-notes/unreleased/$entry.json" ] \
  && ! grep -qF "\"id\": \"$entry\"" "$root/.github/release-notes/changelog.json"; then
  echo "error: no changelog entry called '$entry' in this checkout" >&2
  exit 1
fi

base="${DT_RELAY_BASE:-https://brennan.games/api/dp-relay}"
cap="${LOGS_ADMIN_CAP:-}"
if [ -z "$cap" ]; then
  cap="$(ssh -o BatchMode=yes -o ConnectTimeout=15 Brennan.Games2 \
    "grep -E '^LOGS_ADMIN_CAP=' /home/bitnami/server/dp-relay/.env | head -1 | cut -d= -f2-" 2>/dev/null \
    | tr -d '\r"'"'" || true)"
fi
if [ -z "$cap" ]; then
  echo "error: could not read LOGS_ADMIN_CAP (ssh Brennan.Games2 failed?)" >&2
  exit 1
fi

body="$(python3 - "$entry" "$pr" "$silent" "$@" <<'PY'
import json, sys
entry, pr, silent, *reports = sys.argv[1:]
print(json.dumps({"entryId": entry, "pr": int(pr), "silent": silent == "true", "reports": reports}))
PY
)"
# The URL holds the cap, so curl reads it from stdin rather than its command line (visible in `ps`).
answer="$(printf 'url = "%s/%s/bug-fixes/link"\n' "$base" "$cap" \
  | curl -sS -w '\n%{http_code}' -H 'Content-Type: application/json' --data "$body" -K -)" || {
  echo "error: relay unreachable" >&2; exit 1; }
status="${answer##*$'\n'}"
echo "${answer%$'\n'*}"
[ "$status" = 200 ] || { echo "error: relay answered HTTP $status, nothing was linked" >&2; exit 1; }
