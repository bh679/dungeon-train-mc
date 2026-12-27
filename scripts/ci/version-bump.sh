#!/usr/bin/env bash
# Bump main's MINOR version for one merge, stamp that merge's changelog entries, and push.
# Called by .github/workflows/version-bump.yml (tested by scripts/ci/test_version_bump.py).
#
# Two merges a few minutes apart used to race: the second run's push was rejected ("fetch
# first"), so that merge got NO bump and its changelog entry kept the number its branch guessed,
# one another entry already had (v0.2364.0's notes listed 0.2363.0 and 0.2362.0 twice). Now
# every attempt starts from the newest main and a rejected push re-syncs and tries again, so
# racing runs (or a release committing to main at the same moment) each land their own bump.
#
# Each attempt: bump from main's current mod_version BUMPS times (one commit per bump, so the
# death screen's update count moves by the same amount), stamp the entries $SHA added with the
# version it really got (restamp-merged.py), refresh the version-history index and the
# generated translation counts (#2541), commit, push. A failed refresh never blocks the bump.
#
# Run it only in a throwaway checkout (the CI runner's): each attempt discards local changes.
#
# Env:
#   SHA             the merge commit this run is for (required)
#   BUMPS           MINOR bumps to apply (default 1; a launched held batch owes more)
#   HELD            non-zero when the bumps are a held batch's launch (commit message only)
#   GENERATED_L10N  space-separated generated translation-count paths to commit
#   REMOTE, BRANCH  default origin, main
#   ATTEMPTS        push attempts (default 5); RETRY_SLEEP seconds base backoff (default 5)
set -euo pipefail

: "${SHA:?SHA (the merge commit) is required}"
BUMPS="${BUMPS:-1}"
HELD="${HELD:-0}"
GENERATED_L10N="${GENERATED_L10N:-}"
REMOTE="${REMOTE:-origin}"
BRANCH="${BRANCH:-main}"
ATTEMPTS="${ATTEMPTS:-5}"
RETRY_SLEEP="${RETRY_SLEEP:-5}"

set_mod_version() {
  python3 - "$1" <<'EOF'
import re, sys
path = "gradle.properties"
with open(path) as f:
    text = f.read()
new, n = re.subn(r"(?m)^mod_version=.*$", f"mod_version={sys.argv[1]}", text)
if n != 1:
    sys.exit(f"expected exactly 1 mod_version= line, found {n}")
with open(path, "w") as f:
    f.write(new)
EOF
}

one_attempt() {
  # Called as an `if` condition, so set -e is off in here: every step that must work says so.
  git fetch -q "$REMOTE" "$BRANCH" || return 1
  git checkout -q -f -B "$BRANCH" "$REMOTE/$BRANCH" || return 1
  CURRENT=$(grep '^mod_version=' gradle.properties | cut -d= -f2)
  local major minor i msg stamped f
  major=$(echo "$CURRENT" | cut -d. -f1)
  minor=$(echo "$CURRENT" | cut -d. -f2)
  for i in $(seq 1 "$BUMPS"); do
    NEW_VERSION="$major.$((minor + i)).0"
    set_mod_version "$NEW_VERSION" || return 1
    if [ "$i" -eq "$BUMPS" ]; then
      if stamped=$(python3 scripts/release-notes/restamp-merged.py --sha "$SHA" --version "$NEW_VERSION"); then
        for f in $stamped; do
          echo "Stamped $f as $NEW_VERSION"
          git add "$f"
        done
      else
        echo "::warning::could not stamp this merge's changelog entries with $NEW_VERSION"
      fi
      python3 scripts/localization/stamp-provenance.py --refresh \
        || echo "::warning::translation counts refresh failed"
      if [ -n "$GENERATED_L10N" ]; then
        # shellcheck disable=SC2086  # a space-separated path list, split on purpose
        git add $GENERATED_L10N
      fi
    fi
    python3 scripts/version-history/collect.py \
      || echo "::warning::version-history refresh failed at $NEW_VERSION"
    git add gradle.properties docs/version-history/index.json || return 1
    if [ "$HELD" -gt 0 ]; then
      msg="chore(version): bump to $NEW_VERSION (MINOR — held batch launch $i/$BUMPS) [skip ci]"
    else
      msg="chore(version): bump to $NEW_VERSION (MINOR — Gate 3 merge) [skip ci]"
    fi
    # [skip ci] keeps build.yml off a 1-line gradle.properties change; version-bump.yml's own
    # message-prefix guard means it never misses a real merge.
    git commit -q -m "$msg" || return 1
  done
  git push -q "$REMOTE" "HEAD:$BRANCH"
}

for attempt in $(seq 1 "$ATTEMPTS"); do
  if one_attempt; then
    echo "Bumped $CURRENT -> $NEW_VERSION (attempt $attempt)"
    exit 0
  fi
  echo "::warning::push rejected (attempt $attempt): $BRANCH moved, re-syncing"
  sleep $((attempt * RETRY_SLEEP + RANDOM % (RETRY_SLEEP + 1)))
done
echo "::error::could not push the bump after $ATTEMPTS attempts"
exit 1
