#!/usr/bin/env python3
"""Copy each vault pool's Basic entries into its Best tier (fill 1-1), when it has no Best yet.

Vault loot rolls two tiers (ContainerContentsPool.best): Basic first, Best last. This seeds Best as a
copy of Basic so the author can edit it down in the C menu. The text it writes matches what
LootPrefabStore.appendBest / ContainerContentsStore write, so a later editor save leaves no diff.

Usage:
  python3 scripts/loot/duplicate-best-tier.py <file.json>...    # loot prefabs or *.contents.json
  python3 scripts/loot/duplicate-best-tier.py --check <file>...  # exit 1 if a vault pool lacks Best

Loot prefabs count as vaults when "block" is minecraft:vault. In a *.contents.json, a pool counts as a
vault when it names a vaultKey (a trial-key vault stores none, so it is left for the C menu).
"""
import json
import re
import sys

BEST_FILL = 1


def best_block(entries_text, indent):
    """The ',"best": {...}' text appendBest writes, its entries copied from Basic's at `indent`."""
    inner = indent + "    "
    lines = re.sub(r"\n\s*\{", "\n" + inner + "{", entries_text)
    return (",\n" + indent + '"best": {\n'
            + indent + '  "fillMin": %d,\n' % BEST_FILL
            + indent + '  "fillMax": %d,\n' % BEST_FILL
            + indent + '  "entries": [' + lines + "\n" + indent + "  ]\n" + indent + "}")


def prefab(text):
    data = json.loads(text)
    if data.get("block") != "minecraft:vault" or "best" in data:
        return text, False
    head, sep, tail = text.rpartition('\n  ]\n}')
    start = head.index('"entries": [') + len('"entries": [')
    entries = head[start:]
    return head + "\n  ]" + best_block(entries, "  ") + "\n}" + tail, True


POOL = re.compile(r'(\n    "[-\d]+,[-\d]+,[-\d]+": \{)(.*?)(\n      \])(\n    \})', re.S)


def contents(text):
    changed = False

    def one(m):
        nonlocal changed
        body = m.group(2)
        if '"vaultKey"' not in body or '"best"' in body:
            return m.group(0)
        start = body.index('"entries": [') + len('"entries": [')
        changed = True
        return m.group(1) + body + m.group(3) + best_block(body[start:], "      ") + m.group(4)

    return POOL.sub(one, text), changed


def main(argv):
    check = "--check" in argv
    files = [a for a in argv if a != "--check"]
    missing = []
    for path in files:
        text = open(path, encoding="utf-8").read()
        new, changed = (contents if path.endswith(".contents.json") else prefab)(text)
        json.loads(new)
        if not changed:
            continue
        if check:
            missing.append(path)
        else:
            open(path, "w", encoding="utf-8").write(new)
            print("Best tier seeded:", path)
    if check and missing:
        print("Vault pools without a Best tier:", *missing, sep="\n  ")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
