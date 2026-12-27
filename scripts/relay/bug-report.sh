#!/usr/bin/env bash
# Fetch one player bug report from the relay by the id on its Discord post (and survey footer),
# e.g. 7K3QX9MD: report JSON + every log file, gunzipped, into run/bug-reports/<id>/.
#
#   scripts/relay/bug-report.sh 7K3QX9MD
#
# The admin secret is read from the relay box's .env over SSH (alias Brennan.Games2) and never printed.
# Overrides for a local relay: DT_RELAY_BASE=http://127.0.0.1:3000 LOGS_ADMIN_CAP=<cap>.
set -euo pipefail
set +x # the cap must never reach a trace

id="${1:-}"
id="$(printf '%s' "$id" | tr '[:lower:]' '[:upper:]' | tr -d '[:space:]\`')"
if ! printf '%s' "$id" | grep -Eq '^[0-9A-HJKMNP-TV-Z]{8}$'; then
  echo "usage: $0 <report id, 8 letters/digits, e.g. 7K3QX9MD>" >&2
  exit 2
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

root="$(cd "$(dirname "$0")/../.." && pwd)"
out="$root/run/bug-reports/$id"
mkdir -p "$out"

status="$(curl -sS -o "$out/report.json" -w '%{http_code}' "$base/$cap/logs/id/$id")" || {
  echo "error: relay unreachable" >&2; exit 1; }
case "$status" in
  200) ;;
  404) rm -f "$out/report.json"; rmdir "$out" 2>/dev/null || true
       echo "No report with id $id on the relay (its logs never arrived, or it was pruned after 90 days)." >&2; exit 1 ;;
  *)   echo "error: relay answered HTTP $status" >&2; exit 1 ;;
esac

python3 - "$out/report.json" > "$out/.paths" <<'PY'
import json, sys
r = json.load(open(sys.argv[1]))
for f in r.get("files", []):
    print(f["path"])
PY

while IFS= read -r p; do
  [ -n "$p" ] || continue
  name="$(basename "$p")"
  curl -sS -f -o "$out/$name" "$base/$cap/$p" || { echo "warn: could not download $name" >&2; continue; }
  case "$name" in
    *.gz) gunzip -f "$out/$name" 2>/dev/null || echo "warn: $name is not gzip, kept as is" >&2 ;;
  esac
done < "$out/.paths"
rm -f "$out/.paths"

python3 - "$out/report.json" <<'PY'
import json, sys
r = json.load(open(sys.argv[1]))
print(f"Report {r.get('reportId')}: {r.get('answer') or '?'} from {r.get('player')} on DT {r.get('version')} ({r.get('report')})")
if r.get("systemInfoText"):
    print("System info:\n" + r["systemInfoText"])
help_ = r.get("performanceHelp") or []
if help_:
    print("Performance advice, what they changed, and the result:")
    for e in help_:
        print("  " + (e.get("text") or "?"))
PY
echo "Files: $out"
ls -1 "$out"
