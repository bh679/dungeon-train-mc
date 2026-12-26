#!/usr/bin/env bash
# Run this branch's Java tests on GitHub instead of on this machine.
#
#   scripts/ci/remote-test.sh                          the whole suite, split over 4 machines
#   scripts/ci/remote-test.sh '*PerkTreeTest'          only these classes (gradle --tests patterns)
#   scripts/ci/remote-test.sh --branch dev/other       another pushed branch
#
# It tests the commit that is pushed, so commit and push first: it stops if this checkout has anything
# GitHub does not. Prints each failed test, and exits 0 only if everything passed. Safe to run in the
# background; Ctrl-C stops the waiting, not the run.
set -euo pipefail

WORKFLOW="tests.yml"
FIND_TRIES=30
POLL_SECONDS=10

usage() { sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
die() { echo "remote-test.sh: $*" >&2; exit 2; }

branch=""
filters=()
while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage ;;
    --branch) shift; branch="${1:-}"; [ -n "$branch" ] || usage ;;
    -*) echo "remote-test.sh: unknown flag '$1'" >&2; usage ;;
    *)
      [[ "$1" =~ ^[A-Za-z0-9_.*$]+$ ]] || die "'$1' is not a test name or pattern"
      filters+=("$1") ;;
  esac
  shift
done

cd "$(git rev-parse --show-toplevel)"
command -v gh >/dev/null || die "the GitHub command line tool (gh) is not installed"

if [ -z "$branch" ]; then
  branch="$(git symbolic-ref --quiet --short HEAD)" || die "no branch is checked out: pass --branch"
  [ -z "$(git status --porcelain)" ] || die "there are changes that are not committed; GitHub would test without them"
  pushed="$(git ls-remote origin "refs/heads/$branch" | cut -f1)"
  [ "$pushed" = "$(git rev-parse HEAD)" ] || die "the latest commit is not pushed: git push -u origin $branch"
fi

request="$(date +%s)-$$-$RANDOM"
filter="${filters[*]:-}"
gh workflow run "$WORKFLOW" --ref "$branch" -f "request=$request" -f "filter=$filter" >/dev/null ||
  die "GitHub refused to start the run. A branch older than this workflow must merge main first."

run=""
for ((i = 0; i < FIND_TRIES && ${#run} == 0; i++)); do
  sleep 3
  run="$(gh run list --workflow "$WORKFLOW" --branch "$branch" --limit 20 --json databaseId,displayTitle \
    --jq ".[] | select(.displayTitle == \"Tests $request\") | .databaseId" || true)"
done
[ -n "$run" ] || die "the run was started but could not be found; look at: gh run list --workflow $WORKFLOW"
url="$(gh run view "$run" --json url --jq .url)"
echo "Testing $branch${filter:+ ($filter)} on GitHub: $url"

started=$SECONDS
state=""
while [ "${state%% *}" != "completed" ]; do
  sleep "$POLL_SECONDS"
  # A failed request says nothing about the run: ask again.
  state="$(gh run view "$run" --json status,conclusion --jq '"\(.status) \(.conclusion)"' || true)"
done

took=$((SECONDS - started))
if [ "$state" = "completed success" ]; then
  echo "PASSED in ${took}s"
  exit 0
fi
echo "FAILED (${state#completed }) after ${took}s"
gh run view "$run" --log-failed 2>/dev/null |
  grep -E 'FAILED TESTS|  - .+ > |error: |never ran|ran on [0-9]+ shards|What went wrong|^.*\* What|BUILD FAILED|No tests found' |
  cut -f3- | cut -c30- | head -80 || true
echo "Full log: gh run view $run --log-failed"
exit 1
