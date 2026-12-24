#!/usr/bin/env python3
"""Work out DungeonTrainNet.PROTOCOL_VERSION from the packet code, so no branch ever edits it.

PROTOCOL_VERSION is the string NeoForge's payload handshake compares (for equality only) between
client and server. It is the ONLY guard that keeps an older client off a newer server: NeoForge
negotiates payload *types*, not their layouts, so a packet that gains a field still handshakes fine
and then kicks the client mid-session when the server reads past the end of its buffer (PR #1449).

It used to be a hand-bumped number on one line, which every packet PR edited — so any two open packet
PRs conflicted, and a conflicting PR gets no CI run. Now the build computes it: a SHA-256 over every
main Java file that mentions `StreamCodec` (the packets and the records they embed, wherever they
live) plus the registrar itself, with comments and whitespace removed. Same packet code, same
version; a code change in one of those files, a new one. Comment and formatting edits change
nothing, and neither do the HTTP relay clients in net/relay/ (no stream codec in them).

Two things in those files are left out, because they cannot change what is sent: `import` lines, and
the body of a handler (any method that takes an `IPayloadContext`). So changing what a packet DOES on
arrival keeps the version, and old and new builds still join each other. Everything else counts:
records, codecs, read/write methods, enums, constants and helper methods. Measured on 40 packet
merges (Dec 2026): 3 were handler-only. Hashing codec code alone was tried and rejected: it missed a
JSON string payload gaining a key in a helper (#3205), which the developer had bumped by hand.

Not covered: a packet that writes a type whose layout lives in a file with no `StreamCodec` mention,
or in another mod; and a handler that starts reading a JSON or NBT payload differently. Touch the
packet's codec or a helper in its file when such a layout changes.

Who compares it: since the version handshake (net/handshake/), Dungeon Train does, not NeoForge.
NeoForge's own channel version is the fixed WIRE_VERSION, so its negotiation always passes between
two builds that have the handshake, and the handshake then refuses a different PROTOCOL_VERSION
with a screen that names both mod versions. `--check` keeps that honest: the registrar must be on
WIRE_VERSION (a registrar back on the hash would bring the nameless NeoForge refusal back; one on
no version at all with no handshake would let mismatched layouts in), and the handshake's packets
and login task must be there. The build also gets one fingerprint per file, so a refusal can say
which packets differed.

Usage:
    python3 scripts/net/protocol-version.py                    # print the version
    python3 scripts/net/protocol-version.py --list             # the files it is made from
    python3 scripts/net/protocol-version.py --write <File.java> # the generated constant (Gradle)
    python3 scripts/net/protocol-version.py --check            # CI: registrar covered, no literal
Stdlib only. Exit 0 = ok, 1 = check failed, 2 = bad input.
"""
from __future__ import annotations

import argparse
import hashlib
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SRC_ROOT = "src/main/java"
PACKAGE = "games.brennan.dungeontrain.net"
REGISTRAR = f"{SRC_ROOT}/{PACKAGE.replace('.', '/')}/DungeonTrainNet.java"
MARKER = "StreamCodec"
HANDLER_CONTEXT = "IPayloadContext"
VERSION_LENGTH = 12
FINGERPRINT_LENGTH = 8
JAVA_ROOT = f"{SRC_ROOT}/games/brennan/dungeontrain/"

# NeoForge's channel version. Fixed: two builds with the handshake must always get as far as it.
# Changing it locks every older build out with NeoForge's nameless screen, so it is pinned here
# and in DungeonTrainNet, and `--check` fails unless both say the same.
WIRE_VERSION = "dt-handshake-1"
HANDSHAKE = f"{JAVA_ROOT}net/handshake/VersionHandshake.java"
HANDSHAKE_PACKETS = ("HelloPacket", "HelloReplyPacket")
WIRE_VERSION_LINE = re.compile(r'WIRE_VERSION\s*=\s*"([^"]*)"')
VERSIONED_CALL = re.compile(r"\.versioned\(\s*([^)]*?)\s*\)")

# A registration names the payload class three times; the codec argument is the reliable one.
REGISTERED_CLASS = re.compile(r"([A-Za-z_][\w.]*)\.STREAM_CODEC\b")
HAND_WRITTEN_VERSION = re.compile(r'PROTOCOL_VERSION\s*=\s*"')
PACKAGE_LINE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.MULTILINE)
IMPORT_LINE = re.compile(r"^[ \t]*import\s+(?:static\s+)?[\w.]+(?:\.\*)?\s*;", re.MULTILINE)
# A method head whose parameter list names the handler context, up to its opening brace.
HANDLER_HEAD = re.compile(
    r"\([^()]*\b" + HANDLER_CONTEXT + r"\b[^()]*\)\s*(?:throws\s+[\w.,\s]+?)?\s*\{"
)
BRACKETS = {")": "(", "]": "[", "}": "{"}


def strip_comments(source: str) -> str:
    """Java source without // and /* */ comments. String, char and text-block literals are kept whole."""
    out: list[str] = []
    i, n = 0, len(source)
    while i < n:
        two = source[i:i + 2]
        if source.startswith('"""', i):
            end = source.find('"""', i + 3)
            end = n if end < 0 else end + 3
            out.append(source[i:end])
            i = end
        elif source[i] in "\"'":
            quote, j = source[i], i + 1
            while j < n and source[j] != quote and source[j] != "\n":
                j += 2 if source[j] == "\\" else 1
            out.append(source[i:j + 1])
            i = j + 1
        elif two == "//":
            end = source.find("\n", i)
            i = n if end < 0 else end
        elif two == "/*":
            end = source.find("*/", i + 2)
            out.append(" ")
            i = n if end < 0 else end + 2
        else:
            out.append(source[i])
            i += 1
    return "".join(out)


def normalise(source: str) -> str:
    """Source with no comments, one space between tokens, no blank lines, LF endings."""
    return squeeze(strip_comments(source))


def squeeze(stripped: str) -> str:
    lines = (" ".join(line.split()) for line in stripped.replace("\r", "").split("\n"))
    return "\n".join(line for line in lines if line)


def mask_literals(stripped: str) -> str:
    """Comment-free source, same length, with string/char/text-block contents blanked: brackets and
    keywords inside a literal must not be read as code."""
    out = list(stripped)
    i, n = 0, len(stripped)

    def blank(start: int, end: int) -> None:
        for k in range(start, min(end, n)):
            if out[k] != "\n":
                out[k] = " "

    while i < n:
        if stripped.startswith('"""', i):
            end = stripped.find('"""', i + 3)
            end = n if end < 0 else end
            blank(i + 3, end)
            i = end + 3
        elif stripped[i] in "\"'":
            quote, j = stripped[i], i + 1
            while j < n and stripped[j] != quote and stripped[j] != "\n":
                j += 2 if stripped[j] == "\\" else 1
            blank(i + 1, j)
            i = j + 1
        else:
            i += 1
    return "".join(out)


def brackets_balance(masked: str) -> bool:
    stack: list[str] = []
    for c in masked:
        if c in "([{":
            stack.append(c)
        elif c in BRACKETS:
            if not stack or stack.pop() != BRACKETS[c]:
                return False
    return not stack


def closing_brace(masked: str, opening: int) -> int:
    """Index of the `}` matching the `{` at `opening`. Only called on text whose brackets balance."""
    depth = 0
    for j in range(opening, len(masked)):
        if masked[j] == "{":
            depth += 1
        elif masked[j] == "}":
            depth -= 1
            if depth == 0:
                return j
    return len(masked) - 1


def without_spans(text: str, spans: list[tuple[int, int]]) -> str:
    out, pos = [], 0
    for start, end in spans:
        out.append(text[pos:start])
        pos = end
    out.append(text[pos:])
    return "".join(out)


def handler_bodies(masked: str) -> list[tuple[int, int]]:
    """(start, end) of the inside of every handler body: methods whose parameters name the context."""
    spans, pos = [], 0
    while True:
        head = HANDLER_HEAD.search(masked, pos)
        if head is None:
            return spans
        opening = head.end() - 1
        close = closing_brace(masked, opening)
        spans.append((opening + 1, close))
        pos = close + 1


def wire_text(source: str, keep_handlers: bool = False) -> tuple[str, int]:
    """(what the hash sees of one file, how many handler bodies were left out).

    Comments, `import` lines and handler bodies are dropped: none of them can change the bytes sent.
    A file whose brackets do not balance is hashed whole, so a parsing slip can only cause a new
    version, never hide a change.
    """
    stripped = strip_comments(source)
    masked = mask_literals(stripped)
    if not brackets_balance(masked):
        return squeeze(stripped), 0
    imports = [m.span() for m in IMPORT_LINE.finditer(masked)]
    stripped, masked = without_spans(stripped, imports), without_spans(masked, imports)
    bodies = [] if keep_handlers else handler_bodies(masked)
    return squeeze(without_spans(stripped, bodies)), len(bodies)


def wire_texts(files: dict[str, str]) -> dict[str, tuple[str, int]]:
    """wire_text of every file. The registrar keeps its handler lambdas: it is the list of packets."""
    return {rel: wire_text(text, keep_handlers=rel == REGISTRAR) for rel, text in files.items()}


def handlers_left_out(files: dict[str, str]) -> int:
    return sum(count for _, count in wire_texts(files).values())


def tracked_files(repo: Path) -> dict[str, str]:
    """Repo-relative path -> source, for the registrar and every main Java file mentioning a stream codec."""
    files: dict[str, str] = {}
    root = repo / SRC_ROOT
    for path in sorted(root.rglob("*.java")):
        rel = path.relative_to(repo).as_posix()
        text = path.read_text(encoding="utf-8")
        if rel == REGISTRAR or MARKER in text:
            files[rel] = text
    return files


def version_of(files: dict[str, str]) -> str:
    digest = hashlib.sha256()
    texts = wire_texts(files)
    for rel in sorted(texts):
        digest.update(rel.encode("utf-8"))
        digest.update(b"\0")
        digest.update(texts[rel][0].encode("utf-8"))
        digest.update(b"\0")
    return digest.hexdigest()[:VERSION_LENGTH]


def fingerprints(files: dict[str, str]) -> dict[str, str]:
    """Short name -> hash of that one file, for every file the version is made from.

    The name is the path under the mod's package without `.java` (`net/CometPacket`). Two builds
    whose versions differ can compare these and name the packets that changed. Hashes the same text
    the version does, so an edit the version ignores (a handler body, an import) names no file.
    """
    out: dict[str, str] = {}
    texts = wire_texts(files)
    for rel in sorted(texts):
        name = rel[len(JAVA_ROOT):] if rel.startswith(JAVA_ROOT) else rel
        name = name[:-len(".java")] if name.endswith(".java") else name
        out[name] = hashlib.sha256(texts[rel][0].encode("utf-8")).hexdigest()[:FINGERPRINT_LENGTH]
    return out


def handshake_problems(files: dict[str, str]) -> list[str]:
    """Ways the version handshake could stop guarding joins. Empty = fine."""
    registrar = strip_comments(files[REGISTRAR])
    problems: list[str] = []
    wire = WIRE_VERSION_LINE.search(registrar)
    if wire is None:
        problems.append("DungeonTrainNet has no WIRE_VERSION constant: NeoForge's channel version must be the fixed one")
    elif wire.group(1) != WIRE_VERSION:
        problems.append(
            f'DungeonTrainNet.WIRE_VERSION is "{wire.group(1)}" but this script pins "{WIRE_VERSION}". '
            "Changing it shuts every older build out with NeoForge's own screen; if that is meant, change both."
        )
    calls = VERSIONED_CALL.findall(registrar)
    if not calls:
        problems.append("DungeonTrainNet registers payloads with no .versioned(...) call")
    for arg in calls:
        if arg != "WIRE_VERSION":
            problems.append(
                f"DungeonTrainNet registers payloads with .versioned({arg}): it must be WIRE_VERSION. "
                "The packet hash is compared by the handshake, which can name both versions; NeoForge cannot."
            )
    registered = registered_classes(files[REGISTRAR])
    for packet in HANDSHAKE_PACKETS:
        if not any(name.split(".")[-1] == packet for name in registered):
            problems.append(f"{packet} is not registered in DungeonTrainNet: without it nothing compares PROTOCOL_VERSION")
    handshake = files.get(HANDSHAKE)
    if handshake is None:
        problems.append(f"{HANDSHAKE} is missing (or mentions no {MARKER}): nothing compares PROTOCOL_VERSION at login")
    else:
        code = strip_comments(handshake)
        for needed in ("RegisterConfigurationTasksEvent", "PROTOCOL_VERSION", "disconnect("):
            if needed not in code:
                problems.append(f"{HANDSHAKE} no longer mentions {needed}: the login check may have stopped refusing")
    return problems


def registered_classes(registrar_source: str) -> list[str]:
    """Class names (simple or fully qualified) whose STREAM_CODEC the registrar registers."""
    return sorted(set(REGISTERED_CLASS.findall(strip_comments(registrar_source))))


def path_of(class_name: str) -> str:
    qualified = class_name if "." in class_name else f"{PACKAGE}.{class_name}"
    return f"{SRC_ROOT}/{qualified.replace('.', '/')}.java"


def check(files: dict[str, str]) -> list[str]:
    """Problems that would let a layout change slip past the version. Empty = fine."""
    registrar = files.get(REGISTRAR)
    if registrar is None:
        return [f"registrar not found: {REGISTRAR}"]
    problems = [
        f"{name}: registered in DungeonTrainNet but {path_of(name)} is not part of the version "
        f"(file missing, or it never mentions {MARKER})"
        for name in registered_classes(registrar)
        if path_of(name) not in files
    ]
    if not registered_classes(registrar):
        problems.append("no registrations found in DungeonTrainNet: the registrar's shape changed, fix this check")
    if handlers_left_out(files) == 0:
        problems.append(
            f"no handler method (one taking {HANDLER_CONTEXT}) found in any packet file: the handler "
            "shape changed, so handler edits now change the version. Fix HANDLER_HEAD."
        )
    for rel, text in files.items():
        if HAND_WRITTEN_VERSION.search(strip_comments(text)):
            problems.append(
                f"{rel}: PROTOCOL_VERSION is written by hand. The build computes it "
                "(GeneratedProtocolVersion.VALUE); a hand-edited line is what made packet PRs conflict."
            )
    return problems + handshake_problems(files)


def generated_source(version: str, prints: dict[str, str]) -> str:
    pairs = "".join(f'        "{name}", "{value}",\n' for name, value in sorted(prints.items()))
    return (
        f"package {PACKAGE};\n\n"
        "/** Generated by scripts/net/protocol-version.py from the packet code. Never edit, never commit. */\n"
        "public final class GeneratedProtocolVersion {\n\n"
        f'    public static final String VALUE = "{version}";\n\n'
        "    /** Name, fingerprint, name, fingerprint… one pair per file {@link #VALUE} is made from. */\n"
        "    public static final String[] FINGERPRINTS = {\n"
        f"{pairs}"
        "    };\n\n"
        "    private GeneratedProtocolVersion() {}\n"
        "}\n"
    )


def write_if_changed(target: Path, content: str) -> None:
    if target.exists() and target.read_text(encoding="utf-8") == content:
        return
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--repo", type=Path, default=REPO, help="repository root (default: this checkout)")
    mode = ap.add_mutually_exclusive_group()
    mode.add_argument("--list", action="store_true", help="print the files the version is made from")
    mode.add_argument("--write", type=Path, metavar="FILE", help="write GeneratedProtocolVersion.java there")
    mode.add_argument("--check", action="store_true", help="fail if a registered packet is not covered")
    args = ap.parse_args()

    try:
        files = tracked_files(args.repo)
    except (OSError, UnicodeDecodeError) as e:
        sys.stderr.write(f"error: could not read the packet sources under {args.repo / SRC_ROOT}: {e}\n")
        return 2
    if REGISTRAR not in files:
        sys.stderr.write(f"error: {REGISTRAR} not found under {args.repo}\n")
        return 2
    version = version_of(files)

    if args.list:
        print("\n".join(sorted(files)))
    elif args.write:
        try:
            write_if_changed(args.write, generated_source(version, fingerprints(files)))
        except OSError as e:
            sys.stderr.write(f"error: could not write {args.write}: {e}\n")
            return 2
        print(f"protocol version {version} ({len(files)} files) -> {args.write}")
    elif args.check:
        problems = check(files)
        if problems:
            print("FAIL: the protocol version would miss a packet change\n")
            for p in problems:
                print(f"  {p}")
            return 1
        count = len(registered_classes(files[REGISTRAR]))
        print(
            f"ok: all {count} registered payloads are part of protocol version {version} "
            f"({len(files)} files, {handlers_left_out(files)} handler bodies left out)"
        )
    else:
        print(version)
    return 0


if __name__ == "__main__":
    sys.exit(main())
