#!/usr/bin/env bash
# Re-anchor the auto-release cascade on a real release and push that to main.
# Called by .github/workflows/auto-release-reset.yml (tested by test_reset_anchor.py).
#
# main moves while a release finishes (merges + their version-bump commits), so a single push
# was often rejected ("fetch first") and the anchor stayed on an older release. Now every
# attempt starts from the newest main, writes state.json again there and pushes; a rejected
# push starts over. Nothing is rebased: the file is written whole, so it cannot conflict.
#
# Run it only in a throwaway checkout (the CI runner's): each attempt discards local changes
# and leaves the checkout detached.
#
# Env:
#   ANCHOR               the release run's completion time, ISO 8601 (required)
#   TAG                  the release tag, e.g. v0.2746.0 (required)
#   RESET_ATTEMPTS       push attempts (default 5)
#   RESET_BACKOFF_BASE   seconds before the second attempt (default 5; doubles per attempt)
#   REMOTE, BRANCH       default origin, main
set -euo pipefail

STATE_FILE=".github/auto-release/state.json"

write_state() {
  python3 - "$STATE_FILE" <<'PY'
import json
import os
import sys
from datetime import datetime

anchor_in = os.environ["ANCHOR"]
if anchor_in.endswith("Z"):
    dt = datetime.fromisoformat(anchor_in[:-1] + "+00:00")
else:
    dt = datetime.fromisoformat(anchor_in)

state = {
    "schedule_anchor": dt.strftime("%Y-%m-%dT%H:%M:%SZ"),
    "last_auto_release_at": None,
    "last_anchor_source": f"real_release_{os.environ['TAG']}",
    "cascade_stopped": False,
}
with open(sys.argv[1], "w") as f:
    json.dump(state, f, indent=2)
    f.write("\n")
PY
}

# Everything runs inside main(): bash reads a script lazily, and the checkouts below can
# rewrite this very file if main changed it. A function is parsed whole before it runs.
main() {
  : "${ANCHOR:?ANCHOR (the release completion time) is required}"
  : "${TAG:?TAG (the release tag) is required}"
  export ANCHOR TAG
  local attempts="${RESET_ATTEMPTS:-5}"
  local backoff="${RESET_BACKOFF_BASE:-5}"
  local remote="${REMOTE:-origin}"
  local branch="${BRANCH:-main}"
  local attempt wait_s

  for attempt in $(seq 1 "$attempts"); do
    if [ "$attempt" -gt 1 ]; then
      wait_s=$(( backoff * (1 << (attempt - 2)) ))
      echo "Retrying from a fresh $remote/$branch in ${wait_s}s (attempt $attempt/$attempts)."
      sleep "$wait_s"
    fi
    if ! git fetch --quiet "$remote" "$branch"; then
      echo "::warning::Fetch of $remote/$branch failed (attempt $attempt)."
      continue
    fi
    git checkout --quiet -f --detach FETCH_HEAD
    write_state
    git add -- "$STATE_FILE"
    if git diff --cached --quiet -- "$STATE_FILE"; then
      echo "Cascade anchor on $remote/$branch is already $TAG: nothing to commit."
      return 0
    fi
    git commit --quiet -m "chore(auto): reset cascade anchor after $TAG [skip ci]"
    if git push "$remote" "HEAD:$branch"; then
      echo "Pushed the cascade anchor for $TAG on attempt $attempt."
      return 0
    fi
    echo "::warning::Push rejected (attempt $attempt): $branch moved."
  done

  echo "::error::Could not push the cascade anchor after $attempts attempts. Set it by hand in $STATE_FILE: schedule_anchor=$ANCHOR, last_auto_release_at=null, last_anchor_source=real_release_$TAG, cascade_stopped=false."
  return 1
}

main "$@"
exit $?
