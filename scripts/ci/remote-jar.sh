#!/usr/bin/env bash
# Fetch the mod jar GitHub built for this branch's pull request, instead of building it on this machine.
#
#   scripts/ci/remote-jar.sh                   the jars for the pushed commit, into build/remote-jar/
#   scripts/ci/remote-jar.sh --branch dev/x    another pushed branch
#
# build.yml builds the jar on every pull request commit and keeps it 14 days, so the branch needs an
# open pull request and its latest commit pushed. Waits while the build job is still running. The jars
# are GitHub's build of the branch merged with main, which is what a merge would ship.
set -euo pipefail

WORKFLOW="build.yml"
OUT="build/remote-jar"
POLL_SECONDS=10

usage() { sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
die() { echo "remote-jar.sh: $*" >&2; exit 2; }

branch=""
while [ $# -gt 0 ]; do
  case "$1" in
    --branch) shift; branch="${1:-}"; [ -n "$branch" ] || usage ;;
    *) usage ;;
  esac
  shift
done

cd "$(git rev-parse --show-toplevel)"
command -v gh >/dev/null || die "the GitHub command line tool (gh) is not installed"

if [ -z "$branch" ]; then
  branch="$(git symbolic-ref --quiet --short HEAD)" || die "no branch is checked out: pass --branch"
  [ -z "$(git status --porcelain)" ] || die "there are changes that are not committed; GitHub's jar would not have them"
fi
commit="$(git ls-remote origin "refs/heads/$branch" | cut -f1)"
[ -n "$commit" ] || die "$branch is not pushed"
if [ "$branch" = "$(git symbolic-ref --quiet --short HEAD || true)" ]; then
  [ "$commit" = "$(git rev-parse HEAD)" ] || die "the latest commit is not pushed: git push -u origin $branch"
fi

run="$(gh run list --workflow "$WORKFLOW" --commit "$commit" --limit 5 --json databaseId --jq '.[0].databaseId // empty')"
[ -n "$run" ] || die "GitHub has no build for $branch at ${commit:0:10}. It builds pull requests: open one first."

state=""
while :; do
  # A failed request says nothing about the job: ask again.
  state="$(gh run view "$run" --json jobs --jq '.jobs[] | select(.name == "build") | "\(.status) \(.conclusion)"' || true)"
  [ "${state%% *}" = "completed" ] && break
  echo "Waiting for GitHub to build $branch (${state:-not started})..."
  sleep "$POLL_SECONDS"
done
[ "$state" = "completed success" ] || die "the build failed on GitHub: gh run view $run --log-failed"

mkdir -p "$OUT"
find "$OUT" -name '*.jar' -delete
gh run download "$run" --pattern 'dungeontrain-jar-*' --dir "$OUT" >/dev/null
find "$OUT" -name '*.jar' -exec mv {} "$OUT/" \;
find "$OUT" -mindepth 1 -type d -empty -delete
ls -l "$OUT"/*.jar
