"""Which advancements count towards the Everything Burrito, and which "It's Not That Simple" resets.

Python mirror of the mod's default rule, so the editor can show it and know when an edit is an
override. The Java is the authority:

* required — ``CompletionistAdvancement.isRequiredId``: by default only advancements in the Dungeon Train
  tab count (the other tabs count through their tab-complete advancements there); the apple chain
  (``PERKS_LAUNCH_PATHS``) only once ``PerksLaunch.LAUNCHED``
* reset    — ``StartAgainAdvancement.isWiped`` (by default: exactly the required set)

Overrides live in ``advancement_tabs.json`` (``burrito`` / ``startAgainReset``: id → bool) and are
read by both. ``test_apply.py`` checks the ``BOOK_PATHS`` parse; keep the rest in step with the Java by hand.
"""

from __future__ import annotations

import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
ENCHIRIDION_JAVA = REPO / "src/main/java/games/brennan/dungeontrain/advancement/EnchiridionAdvancements.java"
COMPLETIONIST_JAVA = REPO / "src/main/java/games/brennan/dungeontrain/advancement/CompletionistAdvancement.java"
PERKS_LAUNCH_JAVA = REPO / "src/main/java/games/brennan/dungeontrain/trainperks/PerksLaunch.java"

COMPLETIONIST = "dungeontrain:dungeon_train/completionist"
#: The Dungeon Train tab's root: by default only advancements under it count towards the burrito.
DT_ROOT = "dungeontrain:dungeon_train/root"
START_AGAIN = "dungeontrain:dungeon_train/start_again"
#: Never editable: the capstone, its reward, and the creative-only editor tree.
FIXED = {COMPLETIONIST, START_AGAIN}


def book_paths(java: Path = ENCHIRIDION_JAVA) -> set[str]:
    """``EnchiridionAdvancements.BOOK_PATHS``, read from the source so the two can't drift."""
    src = java.read_text()
    block = re.search(r"BOOK_PATHS\s*=\s*Set\.of\((.*?)\);", src, re.S)
    if not block:
        raise SystemExit(f"BOOK_PATHS not found in {java}")
    paths = set(re.findall(r'"([a-z0-9_/]+)"', block.group(1)))
    if "ROOT" in block.group(1):
        root = re.search(r'String ROOT\s*=\s*"([^"]+)"', src)
        if root:
            paths.add(root.group(1))
    return paths


def perks_launch_paths(java: Path = COMPLETIONIST_JAVA) -> set[str]:
    """``CompletionistAdvancement.PERKS_LAUNCH_PATHS`` (the apple chain), read from the source."""
    block = re.search(r"PERKS_LAUNCH_PATHS\s*=\s*Set\.of\((.*?)\);", java.read_text(), re.S)
    if not block:
        raise SystemExit(f"PERKS_LAUNCH_PATHS not found in {java}")
    return set(re.findall(r'"([a-z0-9_/]+)"', block.group(1)))


def perks_launched(java: Path = PERKS_LAUNCH_JAVA) -> bool:
    """``PerksLaunch.LAUNCHED``, read from the source: the apple chain counts only once it is true."""
    m = re.search(r"boolean\s+LAUNCHED\s*=\s*(true|false)\s*;", java.read_text())
    if not m:
        raise SystemExit(f"LAUNCHED not found in {java}")
    return m.group(1) == "true"


VISIBILITY_MODES = ("parent", "always", "earned", "totem")


def visibility_default(adv: dict) -> str:
    """The mode an advancement has with none set (AdvancementVisibilityRule): a tab head shows from the
    start unless its JSON says hidden; everything else is hidden until its parent is earned."""
    if not adv.get("parent"):
        return "earned" if (adv.get("display") or {}).get("hidden") else "always"
    return "parent"


def linked(tabs: dict) -> dict[str, str]:
    """Every advancement that follows another — tab copies and ``unlockedBy`` heads — to its source."""
    return {**tabs.get("copies", {}), **tabs.get("unlockedBy", {})}


def is_editable(adv_id: str, copies: dict[str, str]) -> bool:
    """Can the editor change this one's flags? Not vanilla, the editor tree, the capstone pair or a tab copy."""
    return (adv_id.startswith("dungeontrain:") and not adv_id.startswith("dungeontrain:editor/")
            and adv_id not in FIXED and adv_id not in copies)


def default_required(adv_id: str, copies: dict[str, str], books: set[str],
                     launched: bool | None = None) -> bool:
    if not adv_id.startswith("dungeontrain:"):
        return False
    path = adv_id.split(":", 1)[1]
    if path.startswith("editor/") or adv_id in FIXED or adv_id in copies:
        return False
    if path.startswith("secrete_menu/") or path == "dungeon_train/secrete_menu":
        return False  # BandAdvancements.isBackwards
    if path.startswith("enchiridion/") or path in books:
        return False  # EnchiridionAdvancements.isEnchiridion
    if launched is None:
        launched = perks_launched()
    if not launched and path in perks_launch_paths():
        return False  # the apple chain counts once perks launch (PerksLaunch.LAUNCHED)
    return True


def tab_root(adv_id: str, parent_of) -> str:
    """The tab ``adv_id`` is drawn in: the root at the end of its parent chain (``parent_of(id)`` → parent or None)."""
    at = adv_id
    for _ in range(500):
        parent = parent_of(at)
        if not parent:
            return at
        at = parent
    raise ValueError(f"parent cycle at {adv_id}")


def effective(adv_id: str, copies: dict[str, str], books: set[str], tabs: dict,
              in_dt_tab: bool = True, launched: bool | None = None) -> tuple[bool, bool]:
    """(counts towards the burrito, reset by start-again) with the tabs file's overrides applied.

    ``copies`` here means every linked advancement — see :func:`linked`. ``in_dt_tab``: is it drawn in
    the Dungeon Train tab (:func:`tab_root` is :data:`DT_ROOT`)?
    """
    required = default_required(adv_id, copies, books, launched) and in_dt_tab
    if is_editable(adv_id, copies):
        required = tabs.get("burrito", {}).get(adv_id, required)
    reset = required or adv_id in FIXED
    if is_editable(adv_id, copies):
        reset = tabs.get("startAgainReset", {}).get(adv_id, reset)
    return required, reset


def golden_burrito(adv_dir: Path, tabs: dict, launched: bool | None = None) -> str:
    """The Everything Burrito's required set, one id per line: the golden list both test suites check."""
    import json
    books = book_paths()
    files = {"dungeontrain:" + f.relative_to(adv_dir).with_suffix("").as_posix(): f for f in adv_dir.rglob("*.json")}
    parent_of = lambda a: json.loads(files[a].read_text()).get("parent") if a in files else None  # noqa: E731
    in_dt = lambda a: tab_root(a, parent_of) == DT_ROOT  # noqa: E731
    files = {a: f for a, f in files.items() if not switched_off(json.loads(f.read_text()))}
    return "\n".join(i for i in sorted(files) if effective(i, linked(tabs), books, tabs, in_dt(i), launched)[0]) + "\n"


def switched_off(adv: dict) -> bool:
    """A neoforge:false load condition keeps an advancement out of the game, so nothing can require it."""
    return any(c.get("type") == "neoforge:false" for c in adv.get("neoforge:conditions", []) if isinstance(c, dict))
