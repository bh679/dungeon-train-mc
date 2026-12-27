#!/usr/bin/env sh
# Dungeon Train server pack: install or update. Needs Java 21 or newer.
cd "$(dirname "$0")" || exit 1
exec java Install.java "$@"
