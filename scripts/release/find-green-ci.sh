#!/usr/bin/env bash
# Decide whether the release build may skip the unit tests: yes only when build.yml (which builds the
# mod and, in its `tests` jobs, runs the whole suite) already passed on the same code.
#
#   find-green-ci.sh <release-sha>
#
# From <release-sha>, steps back over `[skip ci]` commits that change nothing a test reads (version bumps: the
# `mod_version=` line of gradle.properties, docs/version-history/, .github/release-notes/; and the last
# release's bookkeeping: update.json, .github/auto-release/state.json), then asks
# GitHub for a successful push run of build.yml on that commit. Writes `skip_tests=true|false` to
# $GITHUB_OUTPUT (stdout when unset) and a line to $GITHUB_STEP_SUMMARY. Fails closed: anything unclear,
# including a gh error, means skip_tests=false. Always exits 0 so the release goes on (with tests).
set -uo pipefail

MAX_STEPS=10
OUT="${GITHUB_OUTPUT:-/dev/stdout}"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"

decide() { # <true|false> <message>
  echo "skip_tests=$1" >> "$OUT"
  echo "$2"
  echo "**Unit tests:** $2" >> "$SUMMARY"
  exit 0
}

# True when the commit changes only files no test reads, and in gradle.properties only mod_version.
only_version_bump_files() { # <sha>
  local sha="$1" f changed
  changed=$(git diff-tree --no-commit-id --name-only -r "$sha") || return 1
  [ -n "$changed" ] || return 1
  while IFS= read -r f; do
    case "$f" in
      docs/version-history/*|.github/release-notes/*|update.json|.github/auto-release/state.json) ;;
      gradle.properties)
        # Every added/removed line must be a mod_version= line.
        local others
        others=$(git diff "$sha^" "$sha" -U0 -- gradle.properties | grep -E '^[+-]' | grep -vE '^(\+\+\+|---) ' \
            | grep -cvE '^[+-]mod_version=')
        [ "${others:-1}" = "0" ] || return 1
        ;;
      *) return 1 ;;
    esac
  done <<< "$changed"
  return 0
}

sha="${1:-}"
[ -n "$sha" ] || decide false "no release commit given: running them."
sha=$(git rev-parse --verify "$sha^{commit}" 2>/dev/null) || decide false "release commit not found: running them."

for _ in $(seq "$MAX_STEPS"); do
  subject=$(git log -1 --format=%s "$sha")
  parents=$(git log -1 --format=%P "$sha" | wc -w | tr -d ' ')
  case "$subject" in *"[skip ci]"*) ;; *) break ;; esac
  [ "$parents" = "1" ] || decide false "$sha is a [skip ci] merge commit: running them."
  only_version_bump_files "$sha" || decide false "$sha is [skip ci] but changes more than the version: running them."
  sha=$(git rev-parse "$sha^")
done
case "$(git log -1 --format=%s "$sha")" in
  *"[skip ci]"*) decide false "more than $MAX_STEPS [skip ci] commits in a row: running them." ;;
esac

repo="${GITHUB_REPOSITORY:-$(gh repo view --json nameWithOwner -q .nameWithOwner 2>/dev/null)}"
[ -n "$repo" ] || decide false "repository unknown: running them."

url=$(gh api "repos/$repo/actions/workflows/build.yml/runs?head_sha=$sha&event=push&status=success&per_page=5" \
        --jq '[.workflow_runs[] | select(.conclusion == "success" and .head_sha == "'"$sha"'")][0].html_url // empty' \
        2>/dev/null) || decide false "could not ask GitHub about Build runs for ${sha:0:10}: running them."
[ -n "$url" ] || decide false "no green Build run on ${sha:0:10}: running them."

decide true "skipped, Build already passed on ${sha:0:10}: $url"
