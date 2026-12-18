#!/usr/bin/env bash
# Open (or refresh) the dp-relay PR that carries this release's texture list for
# dungeon.training/textures/.
#
# scripts/textures/build-catalog.py lists every texture in the modpack (vanilla, DT and every pinned
# mod) and writes the pictures of our own mods only. This copies its output into the relay's
# public/dungeontrain/textures/ (catalog.json + ours/) and opens ONE pull request on dp-relay
# (branch auto/textures-catalog). The catalog carries no date or version, so an unchanged modpack
# gives no diff and nothing is opened.
#
# Called by release.yml after the GitHub Release exists, for every release except test builds.
#
# Usage:
#   RELAY_REPO_TOKEN=<pat> RELEASE_TAG=v0.2540.0 \
#     scripts/relay/sync-textures-catalog.sh build/libs/dungeontrain-0.2540.0.jar [--dry-run]
#
# Env:
#   RELAY_REPO_TOKEN  fine-grained PAT on bh679/dp-relay: Contents + Pull requests read/write (the
#                     same secret sync-approved-mods-catalog.sh uses). Not needed with --dry-run
#                     and RELAY_CHECKOUT.
#   RELEASE_TAG       the DT tag the list comes from (PR title + commit message).
#   RELAY_REPO        override the relay repo (default bh679/dp-relay).
#   RELAY_CHECKOUT    use an existing relay checkout instead of cloning (local runs, tests).
#
# --dry-run: do everything up to the commit, print the diff summary, push nothing, open nothing.
set -euo pipefail

JAR="${1:?usage: sync-textures-catalog.sh <dungeontrain.jar> [--dry-run]}"
DRY_RUN=false
[ "${2:-}" = "--dry-run" ] && DRY_RUN=true
: "${RELEASE_TAG:?must be set}"
RELAY_REPO="${RELAY_REPO:-bh679/dp-relay}"
BOT_BRANCH="auto/textures-catalog"
PAGE_REL="public/dungeontrain/textures"

DT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
JAR="$(cd "$(dirname "$JAR")" && pwd)/$(basename "$JAR")"
[ -f "$JAR" ] || { echo "::error::missing jar $JAR"; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# 1. Build the list (downloads pinned jars into check-mod-ids.py's cache on first use).
python3 "$DT_ROOT/scripts/textures/build-catalog.py" "$JAR" --out "$WORK/textures"

# 2. The relay checkout.
if [ -n "${RELAY_CHECKOUT:-}" ]; then
  RELAY="$RELAY_CHECKOUT"
else
  : "${RELAY_REPO_TOKEN:?must be set (or pass RELAY_CHECKOUT)}"
  RELAY="$WORK/relay"
  git clone --quiet --depth 1 --branch main \
    "https://x-access-token:${RELAY_REPO_TOKEN}@github.com/${RELAY_REPO}.git" "$RELAY"
fi
cd "$RELAY"
if [ ! -f "$PAGE_REL/index.html" ]; then
  echo "::warning::relay has no $PAGE_REL/index.html yet: the textures page is not merged, nothing to refresh."
  exit 0
fi

# 3. Refresh the files. ours/ is replaced whole, so a texture DT dropped disappears too.
rm -rf "$PAGE_REL/ours"
cp "$WORK/textures/catalog.json" "$PAGE_REL/catalog.json"
cp -R "$WORK/textures/ours" "$PAGE_REL/ours"
git add -A -- "$PAGE_REL/catalog.json" "$PAGE_REL/ours"
if git diff --cached --quiet -- "$PAGE_REL"; then
  echo "Relay texture list already matches $RELEASE_TAG — nothing to open."
  exit 0
fi
echo "::group::Relay texture list diff for $RELEASE_TAG"
git --no-pager diff --cached --stat -- "$PAGE_REL" | tail -5
echo "::endgroup::"

# 4. One patch bump per relay commit (relay convention; never a git tag).
NEW_VERSION="$(node -e '
  const fs = require("fs"); const p = JSON.parse(fs.readFileSync("package.json", "utf8"));
  const [a, b, c] = p.version.split(".").map(Number); p.version = `${a}.${b}.${c + 1}`;
  fs.writeFileSync("package.json", JSON.stringify(p, null, 2) + "\n"); process.stdout.write(p.version);')"

TITLE="chore: refresh the textures page list from DT $RELEASE_TAG"
BODY="Automated by dungeon-train-mc release.yml (scripts/relay/sync-textures-catalog.sh).

- \`$PAGE_REL/catalog.json\`: every texture in the $RELEASE_TAG modpack (scripts/textures/build-catalog.py).
- \`$PAGE_REL/ours/\`: the pictures of our own mods. No Mojang or third-party picture is ever copied.
- \`package.json\`: $NEW_VERSION.

Merge, then deploy the public pages (\`scripts/deploy-public-pages.sh\`)."

git checkout --quiet -B "$BOT_BRANCH"
git add -- "$PAGE_REL" package.json
git -c user.name="github-actions[bot]" -c user.email="41898282+github-actions[bot]@users.noreply.github.com" \
  commit --quiet -m "$TITLE" -m "$BODY"

if $DRY_RUN; then
  echo "[dry-run] would force-push $BOT_BRANCH to $RELAY_REPO and open/update PR: $TITLE"
  git --no-pager show --stat HEAD | tail -5
  exit 0
fi

# 5. Push the bot branch (rebuilt from main each time, so a force push is the only correct push)
#    and open the PR if none is open for it; otherwise refresh its title/body.
git push --quiet --force origin "$BOT_BRANCH"
export GH_TOKEN="$RELAY_REPO_TOKEN"
EXISTING="$(gh pr list -R "$RELAY_REPO" --head "$BOT_BRANCH" --state open --json number --jq '.[0].number // empty')"
if [ -n "$EXISTING" ]; then
  gh pr edit "$EXISTING" -R "$RELAY_REPO" --title "$TITLE" --body "$BODY" >/dev/null
  echo "Updated $RELAY_REPO#$EXISTING: $TITLE"
else
  URL="$(gh pr create -R "$RELAY_REPO" --base main --head "$BOT_BRANCH" --title "$TITLE" --body "$BODY")"
  echo "Opened $URL"
fi
