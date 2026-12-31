#!/usr/bin/env python3
"""Work out DungeonTrainNet.PROTOCOL_VERSION from the packet code, so no branch ever edits it.

PROTOCOL_VERSION is the string NeoForge's payload handshake compares (for equality only) between
client and server. It is the ONLY guard that keeps an older client off a newer server: NeoForge
negotiates payload *types*, not their layouts, so a packet that gains a field still handshakes fine
and then kicks the client mid-session when the server reads past the end of its buffer (PR #1449).

It used to be a hand-bumped number on one line, which every packet PR edited — so any two open packet
PRs conflicted, and a conflicting PR gets no CI run. Now the build computes it: a SHA-256, with
comments and whitespace removed, over

  1. the registrar itself;
  2. every main Java file that mentions `StreamCodec` or a network byte buffer (`FriendlyByteBuf`,
     `RegistryFriendlyByteBuf`, `ByteBuf`, `ByteBufCodecs`; not `java.nio.ByteBuffer`): the packets,
     the records they embed, and the classes that read or write themselves, wherever they live.
     Menu-open data and entity spawn data are in here too, though they never pass the registrar;
     and every file in liveroom/wire/, the messages two worlds trade through the live room relay.
     Those use java.nio buffers, so the marker never finds them: the folder is named (WIRE_DIRS);
  3. every enum one of those files reaches through the type itself (`X.class`, `X.values()`,
     `X.fromId(..)`, `X::fromId`), handler bodies included, and that is declared in a file outside
     2. That is how a decoder, or a handler handed a raw id, names the enum it reads. Only the enum's own declaration is hashed, not the
     class around a nested one. `--list` shows these as `path#Enum`.

Same packet code, same version; a code change in one of those, a new one. Comment and formatting
edits change nothing, and neither do the HTTP relay clients in net/relay/ (no byte buffer in them).

Two things in those files are left out, because they cannot change what is sent: `import` lines, and
the body of a handler (any method that takes an `IPayloadContext`). So changing what a packet DOES on
arrival keeps the version, and old and new builds still join each other. Everything else counts:
records, codecs, read/write methods, enums, constants and helper methods. Measured on 40 packet
merges (Dec 2026): 3 were handler-only. Hashing codec code alone was tried and rejected: it missed a
JSON string payload gaining a key in a helper (#3205), which the developer had bumped by hand.

Not covered, so touch the packet's codec or a helper in its file when one of these changes:
  - a layout held in another mod's class;
  - an enum sent on the wire that no hashed file names as a type (only ever
    `value.ordinal()` on one side and a lookup hidden in an unhashed helper on the other);
  - the keys inside an NBT or JSON blob, and a handler that starts reading one differently.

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
    python3 scripts/net/protocol-version.py --list             # the files and enums it is made from
    python3 scripts/net/protocol-version.py --write <File.java> # the generated constant (Gradle)
    python3 scripts/net/protocol-version.py --check            # CI: registrar covered, no literal
Stdlib only. Exit 0 = ok, 1 = check failed, 2 = bad input.
"""
from __future__ import annotations

import argparse
import functools
import hashlib
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SRC_ROOT = "src/main/java"
PACKAGE = "games.brennan.dungeontrain.net"
REGISTRAR = f"{SRC_ROOT}/{PACKAGE.replace('.', '/')}/DungeonTrainNet.java"
MARKER = "StreamCodec"
# Minecraft's network buffers and their codecs. Not java.nio.ByteBuffer: file and audio code uses that.
WIRE_MARKER = re.compile(MARKER + r"|\b(?:(?:Registry)?FriendlyByteBuf|ByteBuf(?:Codecs)?)\b")
ENUM_SEPARATOR = "#"
HANDLER_CONTEXT = "IPayloadContext"
VERSION_LENGTH = 12
FINGERPRINT_LENGTH = 8
JAVA_ROOT = f"{SRC_ROOT}/games/brennan/dungeontrain/"
# Folders whose every file is a message layout, whatever buffer it uses. The live room messages go
# world to world over UDP on java.nio buffers; two worlds are paired only on the same version.
WIRE_DIRS = (f"{JAVA_ROOT}liveroom/wire/",)

# NeoForge's channel version. Fixed: two builds with the handshake must always get as far as it.
# Changing it locks every older build out with NeoForge's nameless screen, so it is pinned here
# and in DungeonTrainNet, and `--check` fails unless both say the same.
WIRE_VERSION = "dt-handshake-1"
HANDSHAKE = f"{JAVA_ROOT}net/handshake/VersionHandshake.java"
HANDSHAKE_PACKETS = ("HelloPacket", "HelloReplyPacket")
WIRE_VERSION_LINE = re.compile(r'WIRE_VERSION\s*=\s*"([^"]*)"')
VERSIONED_CALL = re.compile(r"\.versioned\(\s*([^)]*?)\s*\)")

# A registration names the payload class three times; the codec argument is the reliable one.
REGISTERED_CODEC = re.compile(r"\.STREAM_CODEC\b")
OPTIONAL_REGISTRAR = re.compile(r"\b(\w+)\s*=\s*[^;=]*\.optional\(\s*\)\s*;")
REGISTRATION = re.compile(r"\b(\w+)\s*\.\s*(?:play|configuration|common)(?:ToClient|ToServer|Bidirectional)\(\s*([\w.]+)\.TYPE\b")
REGISTERED_CLASS = re.compile(r"([A-Za-z_][\w.]*)\.STREAM_CODEC\b")
HAND_WRITTEN_VERSION = re.compile(r'PROTOCOL_VERSION\s*=\s*"')
PACKAGE_LINE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.MULTILINE)
IMPORT_LINE = re.compile(r"^[ \t]*import\s+(?:static\s+)?[\w.]+(?:\.\*)?\s*;", re.MULTILINE)
IMPORT_PARTS = re.compile(r"^\s*import\s+(static\s+)?([\w.]+?)(\.\*)?\s*;", re.MULTILINE)
# A type used as a type, not through one of its values: `X.class`, `X.values()`, `X.fromId(`, `X::`.
# `X.CONSTANT.method(` captures `X.CONSTANT`, which is no enum, so a mere constant mention is not followed.
STATIC_ACCESS = re.compile(
    r"\b((?:[a-z]\w*\.)*(?:[A-Z]\w*\.)*[A-Z]\w*)\s*(?:\.\s*(?:class\b|[a-z]\w*\s*\()|::)"
)
# A method head whose parameter list names the handler context, up to its opening brace.
HANDLER_HEAD = re.compile(
    r"\([^()]*\b" + HANDLER_CONTEXT + r"\b[^()]*\)\s*(?:throws\s+[\w.,\s]+?)?\s*\{"
)
# One pass over the source instead of a loop over its characters: this runs before every compile, on
# millions of characters. A literal that never closes ends at its line (a text block at the file's end).
TEXT_BLOCK = '"""'
_LITERAL = (
    r'"""(?s:.*?)(?:(?P<text>""")|\Z)'
    r'|"(?:\\(?s:.)?|[^"\\\n])*(?P<string>")?'
    r"|'(?:\\(?s:.)?|[^'\\\n])*(?P<char>')?"
)
LITERAL = re.compile(_LITERAL)
LITERAL_OR_COMMENT = re.compile(_LITERAL + r"|//[^\n]*|/\*(?s:.*?)(?:\*/|\Z)")
NOT_NEWLINE = re.compile(r"[^\n]")
BRACKETS = {")": "(", "]": "[", "}": "{"}


@functools.cache
def strip_comments(source: str) -> str:
    """Java source without // and /* */ comments. String, char and text-block literals are kept whole."""
    return LITERAL_OR_COMMENT.sub(_without_comment, source)


def _without_comment(match: re.Match[str]) -> str:
    token = match.group()
    if token.startswith("//"):
        return ""
    return " " if token.startswith("/*") else token


def normalise(source: str) -> str:
    """Source with no comments, one space between tokens, no blank lines, LF endings."""
    return squeeze(strip_comments(source))


def squeeze(stripped: str) -> str:
    lines = (" ".join(line.split()) for line in stripped.replace("\r", "").split("\n"))
    return "\n".join(line for line in lines if line)


@functools.cache
def mask_literals(stripped: str) -> str:
    """Comment-free source, same length, with string/char/text-block contents blanked: brackets and
    keywords inside a literal must not be read as code."""
    return LITERAL.sub(_blanked, stripped)


def _blanked(match: re.Match[str]) -> str:
    token = match.group()
    quotes = 3 if token.startswith(TEXT_BLOCK) else 1
    closed = match.lastgroup is not None
    end = len(token) - quotes if closed else len(token)
    return token[:quotes] + NOT_NEWLINE.sub(" ", token[quotes:end]) + token[end:]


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


@functools.cache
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


def is_wire_file(rel: str, source: str) -> bool:
    return rel == REGISTRAR or rel.startswith(WIRE_DIRS) or WIRE_MARKER.search(source) is not None


def source_path(qualified: str, sources: dict[str, str]) -> str | None:
    """The file declaring a dotted name: `a.b.Outer.Inner` is found in a/b/Outer.java."""
    parts = qualified.split(".")
    while parts:
        rel = f"{SRC_ROOT}/{'/'.join(parts)}.java"
        if rel in sources:
            return rel
        parts = parts[:-1]
    return None


def enum_blocks(source: str, name: str) -> list[str]:
    """Each `enum <name> { .. }` declaration in a source, without comments."""
    stripped = strip_comments(source)
    masked = mask_literals(stripped)
    blocks: list[str] = []
    for match in re.finditer(rf"\benum\s+{re.escape(name)}\b", masked):
        opening = masked.find("{", match.end())
        if opening >= 0:
            blocks.append(stripped[match.start():closing_brace(masked, opening) + 1])
    return blocks


def enums_reached(rel: str, text: str, sources: dict[str, str]) -> set[tuple[str, str]]:
    """(file, enum name) for each project enum that `text`, a piece of the file `rel`, uses as a type.

    Handler bodies are looked at too, though they are not hashed: a packet may carry a plain int or
    string that its handler turns back into the enum (`Axis.fromId(packet.axis())`).
    """
    imports = IMPORT_PARTS.findall(strip_comments(sources[rel]))
    explicit = {q.rsplit(".", 1)[-1]: q for static, q, star in imports if not static and not star}
    packages = [rel.rsplit("/", 1)[0]] + [
        f"{SRC_ROOT}/{q.replace('.', '/')}" for static, q, star in imports if star and not static
    ]
    reached: set[tuple[str, str]] = set()
    for name in set(STATIC_ACCESS.findall(wire_text(text, keep_handlers=True)[0])):
        parts = name.split(".")
        if parts[0][0].islower():
            target = source_path(name, sources)
        elif parts[0] in explicit:
            target = source_path(explicit[parts[0]], sources)
        else:
            target = next((f"{p}/{parts[0]}.java" for p in packages if f"{p}/{parts[0]}.java" in sources), None)
        # The plain search first: parsing every file a packet names would take minutes.
        if target is not None and re.search(rf"\benum\s+{re.escape(parts[-1])}\b", sources[target]) \
                and enum_blocks(sources[target], parts[-1]):
            reached.add((target, parts[-1]))
    return reached


def tracked(sources: dict[str, str]) -> dict[str, str]:
    """What the version is made from, out of all main Java sources (repo-relative path -> source).

    Whole files keep their path as the key; an enum reached from one of them but declared in a file
    that is not itself hashed is keyed `path#Enum` and holds only that enum's declaration.
    """
    files = {rel: text for rel, text in sources.items() if is_wire_file(rel, text)}
    enums: dict[str, str] = {}
    todo = list(files.items())
    while todo:
        rel, text = todo.pop()
        for target, name in enums_reached(rel.split(ENUM_SEPARATOR)[0], text, sources):
            key = f"{target}{ENUM_SEPARATOR}{name}"
            if target in files or key in enums:
                continue
            enums[key] = "\n".join(enum_blocks(sources[target], name))
            todo.append((key, enums[key]))
    return {**files, **enums}


def tracked_files(repo: Path) -> dict[str, str]:
    """`tracked` over the checkout's main Java sources."""
    root = repo / SRC_ROOT
    return tracked({
        path.relative_to(repo).as_posix(): path.read_text(encoding="utf-8")
        for path in sorted(root.rglob("*.java"))
    })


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
        name = name.replace(".java", "", 1)  # `train/PartKind#PartKind` for an enum from another file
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
    problems += required_problems(registrar)
    handshake = files.get(HANDSHAKE)
    if handshake is None:
        problems.append(f"{HANDSHAKE} is missing (or mentions no {MARKER}): nothing compares PROTOCOL_VERSION at login")
    else:
        code = strip_comments(handshake)
        for needed in ("RegisterConfigurationTasksEvent", "PROTOCOL_VERSION", "disconnect("):
            if needed not in code:
                problems.append(f"{HANDSHAKE} no longer mentions {needed}: the login check may have stopped refusing")
    return problems


def required_problems(registrar: str) -> list[str]:
    """Payloads NeoForge would refuse a join over by itself, before the handshake can name a version.

    A required payload type that only one side has ends the join with NeoForge's table of channel ids.
    So the two hello packets are required (a client without them is turned away) and the rest optional.
    """
    optional = set(OPTIONAL_REGISTRAR.findall(registrar))
    rows = [(variable, name.split(".")[-1]) for variable, name in REGISTRATION.findall(registrar)]
    problems = [
        f"{name} is registered as required: register it on the .optional() registrar, or a build without it "
        "is refused by NeoForge with no version named"
        for variable, name in rows if variable not in optional and name not in HANDSHAKE_PACKETS
    ]
    problems += [
        f"{name} is registered as optional: it must be required, or a client without the handshake gets past NeoForge"
        for variable, name in rows if variable in optional and name in HANDSHAKE_PACKETS
    ]
    if len(rows) != len(REGISTERED_CODEC.findall(registrar)):
        problems.append("some registrations in DungeonTrainNet were not read: fix REGISTRATION")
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
        f"(file missing, or it never mentions {MARKER} or a byte buffer)"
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
    mode.add_argument("--list", action="store_true", help="print the files and enums the version is made from")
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
        print(f"protocol version {version} ({len(files)} files and enums) -> {args.write}")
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
            f"({len(files)} files and enums, {handlers_left_out(files)} handler bodies left out)"
        )
    else:
        print(version)
    return 0


if __name__ == "__main__":
    sys.exit(main())
