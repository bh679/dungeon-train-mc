#!/usr/bin/env python3
"""Unit tests for protocol-version.py: what changes the computed PROTOCOL_VERSION and what does not.

The version must move with any code change in a packet file (a new field, a reordered enum), in a
file that only reads or writes a byte buffer, and in an enum a packet file decodes from another
file. It must stay put for comment, formatting and line-ending edits, for files that hold no stream
codec or byte buffer (the HTTP relay clients), and for enums a packet file merely mentions. The last
tests run the real tree: every payload the registrar registers has to be part of the hash, which is
the check CI's `net-checks` job runs.

Run: python3 scripts/net/test_protocol_version.py   (or via pytest)
"""
import importlib.util
import os
import tempfile
import unittest
from pathlib import Path

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "protocol-version.py")

_spec = importlib.util.spec_from_file_location("protocol_version", SCRIPT)
pv = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(pv)

NET = pv.SRC_ROOT + "/games/brennan/dungeontrain/net/"
PACKET_PATH = NET + "EchoPhotoPacket.java"

REGISTRAR_SOURCE = """package games.brennan.dungeontrain.net;
public final class DungeonTrainNet {
    public static final String PROTOCOL_VERSION = GeneratedProtocolVersion.VALUE;
    public static void register(Object registrar) {
        registrar.playToClient(EchoPhotoPacket.TYPE, EchoPhotoPacket.STREAM_CODEC, EchoPhotoPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket.TYPE,
            games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket.STREAM_CODEC,
            games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket::handle);
    }
}
"""
PACKET_SOURCE = """package games.brennan.dungeontrain.net;
public record EchoPhotoPacket(int id, Mode mode) {
    public enum Mode { FRONT, BACK }
    public static final StreamCodec<FriendlyByteBuf, EchoPhotoPacket> STREAM_CODEC =
        StreamCodec.of(EchoPhotoPacket::encode, EchoPhotoPacket::decode);
    private static void encode(FriendlyByteBuf buf, EchoPhotoPacket p) {
        buf.writeVarInt(p.id); // the photo
        buf.writeEnum(p.mode);
    }
}
"""
FOLLOW_PATH = pv.SRC_ROOT + "/games/brennan/dungeontrain/trainperks/follow/FollowRequestPacket.java"
FOLLOW_SOURCE = "package x;\nrecord FollowRequestPacket() { static final StreamCodec<A, B> STREAM_CODEC = null; }\n"


def base_files() -> dict:
    return {pv.REGISTRAR: REGISTRAR_SOURCE, PACKET_PATH: PACKET_SOURCE, FOLLOW_PATH: FOLLOW_SOURCE}


def with_packet(source: str) -> dict:
    return {**base_files(), PACKET_PATH: source}


class VersionStaysTest(unittest.TestCase):
    def setUp(self):
        self.base = pv.version_of(base_files())

    def test_shape(self):
        self.assertRegex(self.base, r"^[0-9a-f]{12}$")

    def test_same_input_same_version(self):
        self.assertEqual(self.base, pv.version_of(base_files()))

    def test_line_comment_edit(self):
        edited = PACKET_SOURCE.replace("// the photo", "// which photo this is")
        self.assertEqual(self.base, pv.version_of(with_packet(edited)))

    def test_added_javadoc(self):
        edited = PACKET_SOURCE.replace("public record", "/**\n * Sends a photo.\n */\npublic record")
        self.assertEqual(self.base, pv.version_of(with_packet(edited)))

    def test_reformatting(self):
        edited = PACKET_SOURCE.replace("    ", "\t").replace("\n    public enum", "\n\n\n    public enum")
        self.assertEqual(self.base, pv.version_of(with_packet(edited)))

    def test_crlf_line_endings(self):
        self.assertEqual(self.base, pv.version_of(with_packet(PACKET_SOURCE.replace("\n", "\r\n"))))


class VersionMovesTest(unittest.TestCase):
    def setUp(self):
        self.base = pv.version_of(base_files())

    def test_added_field(self):
        edited = PACKET_SOURCE.replace("buf.writeEnum(p.mode);", "buf.writeEnum(p.mode);\n        buf.writeBoolean(true);")
        self.assertNotEqual(self.base, pv.version_of(with_packet(edited)))

    def test_reordered_enum(self):
        """The old diff check could not see this: same read/write lines, new meaning on the wire."""
        edited = PACKET_SOURCE.replace("{ FRONT, BACK }", "{ BACK, FRONT }")
        self.assertNotEqual(self.base, pv.version_of(with_packet(edited)))

    def test_new_registration(self):
        edited = REGISTRAR_SOURCE.replace("    }\n}", "        registrar.playToClient(NewPacket.TYPE, NewPacket.STREAM_CODEC, NewPacket::handle);\n    }\n}")
        self.assertNotEqual(self.base, pv.version_of({**base_files(), pv.REGISTRAR: edited}))

    def test_packet_outside_net(self):
        edited = FOLLOW_SOURCE.replace("null;", "null; int extra;")
        self.assertNotEqual(self.base, pv.version_of({**base_files(), FOLLOW_PATH: edited}))

    def test_renamed_file(self):
        files = base_files()
        moved = {k: v for k, v in files.items() if k != PACKET_PATH}
        moved[NET + "EchoPicturePacket.java"] = PACKET_SOURCE
        self.assertNotEqual(self.base, pv.version_of(moved))

    def test_string_literal_change(self):
        a = with_packet(PACKET_SOURCE + 'class A { String s = "echo//photo"; }\n')
        b = with_packet(PACKET_SOURCE + 'class A { String s = "echo//picture"; }\n')
        self.assertNotEqual(pv.version_of(a), pv.version_of(b))


class StripCommentsTest(unittest.TestCase):
    def test_slashes_inside_a_string_are_kept(self):
        self.assertIn('"http://relay"', pv.strip_comments('String u = "http://relay"; // gone'))
        self.assertNotIn("gone", pv.strip_comments('String u = "http://relay"; // gone'))

    def test_escaped_quote_does_not_end_the_string(self):
        self.assertEqual('s = "a\\"//b";', pv.strip_comments('s = "a\\"//b";'))

    def test_char_literals(self):
        self.assertEqual("c = '\"'; d = '\\''; ", pv.strip_comments("c = '\"'; d = '\\''; // x"))

    def test_block_comment_separates_tokens(self):
        self.assertEqual("int a = 1;", pv.normalise("int/* why */a = 1;"))

    def test_text_block(self):
        source = 'String t = """\n  // not a comment\n  """; // gone'
        stripped = pv.strip_comments(source)
        self.assertIn("// not a comment", stripped)
        self.assertNotIn("gone", stripped)

    def test_unterminated_block_comment(self):
        self.assertEqual("int a;", pv.normalise("int a; /* never closed"))


class TrackedFilesTest(unittest.TestCase):
    def test_picks_codec_files_and_the_registrar_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            sources = {
                **base_files(),
                NET + "relay/LiveFeedClient.java": "package x; class LiveFeedClient { /* plain HTTP */ }\n",
                pv.SRC_ROOT + "/games/brennan/dungeontrain/Other.java": "package x; class Other {}\n",
            }
            for rel, text in sources.items():
                (repo / rel).parent.mkdir(parents=True, exist_ok=True)
                (repo / rel).write_text(text, encoding="utf-8")
            self.assertEqual(sorted(base_files()), sorted(pv.tracked_files(repo)))


DT = pv.SRC_ROOT + "/games/brennan/dungeontrain/"
STATE_PATH = DT + "archive/ArchiveState.java"
STATE_SOURCE = """package games.brennan.dungeontrain.archive;
import net.minecraft.network.FriendlyByteBuf;
public record ArchiveState(int level) {
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(level); // how far
    }
}
"""
KIND_PATH = DT + "train/PartKind.java"
KIND_SOURCE = """package games.brennan.dungeontrain.train;
/** Sent by ordinal. */
public enum PartKind {
    FLOOR("floor"), WALLS("walls"), ROOF("roof");
    private final String id;
    PartKind(String id) { this.id = id; }
    public static PartKind fromId(String id) { return FLOOR; }
}
"""
HOLDER_PATH = DT + "stash/StashSources.java"
HOLDER_SOURCE = """package games.brennan.dungeontrain.stash;
public final class StashSources {
    public enum Source { CHEST, ROOM }
    public enum Unsent { A, B }
    static int count() { return 2; }
}
"""
PLAIN_PATH = DT + "config/Theme.java"
PLAIN_SOURCE = "package games.brennan.dungeontrain.config;\npublic enum Theme { DARK, LIGHT }\n"


def packet_reading(imports: str, decode: str) -> str:
    """A packet file in net/ whose decoder holds `decode`."""
    return (
        "package games.brennan.dungeontrain.net;\n" + imports +
        "public record KindPacket(Object kind) {\n"
        "    static final StreamCodec<A, KindPacket> STREAM_CODEC = null;\n"
        "    static KindPacket decode(FriendlyByteBuf buf) { return new KindPacket(" + decode + "); }\n"
        "}\n"
    )


KIND_PACKET_PATH = NET + "KindPacket.java"
IMPORT_KIND = "import games.brennan.dungeontrain.train.PartKind;\n"
KIND_KEY = KIND_PATH + "#PartKind"
SOURCE_KEY = HOLDER_PATH + "#Source"


def tree(packet: str, **changed: str) -> dict:
    """All main sources of a small mod: the base packets, one more packet, and four files with no codec."""
    sources = {
        **base_files(), KIND_PACKET_PATH: packet,
        STATE_PATH: STATE_SOURCE, KIND_PATH: KIND_SOURCE, HOLDER_PATH: HOLDER_SOURCE, PLAIN_PATH: PLAIN_SOURCE,
    }
    return {**sources, **changed}


def version(sources: dict) -> str:
    return pv.version_of(pv.tracked(sources))


class ByteBufferFileTest(unittest.TestCase):
    """A file that never says StreamCodec but reads or writes a byte buffer is hashed whole."""

    def setUp(self):
        self.packet = packet_reading("", "null")
        self.base = version(tree(self.packet))

    def test_it_is_tracked(self):
        self.assertIn(STATE_PATH, pv.tracked(tree(self.packet)))

    def test_added_field(self):
        edited = STATE_SOURCE.replace("buf.writeVarInt(level);", "buf.writeVarInt(level);\n        buf.writeBoolean(true);")
        self.assertNotEqual(self.base, version(tree(self.packet, **{STATE_PATH: edited})))

    def test_comment_edit(self):
        edited = STATE_SOURCE.replace("// how far", "// how far along")
        self.assertEqual(self.base, version(tree(self.packet, **{STATE_PATH: edited})))

    def test_markers(self):
        for text in ("RegistryFriendlyByteBuf b;", "ByteBuf b;", "x(ByteBufCodecs.BOOL);", "NeoForgeStreamCodecs.x();"):
            self.assertTrue(pv.is_wire_file("A.java", text), text)

    def test_java_nio_buffers_are_not_wire(self):
        self.assertFalse(pv.is_wire_file("A.java", "import java.nio.ByteBuffer; ByteBuffer b;"))


class WireEnumTest(unittest.TestCase):
    """An enum in its own, codec-free file is hashed once a hashed file reaches it through the type."""

    def moves(self, imports: str, decode: str, key: str = KIND_KEY, path: str = KIND_PATH,
              old: str = "FLOOR(\"floor\"), WALLS(\"walls\")", new: str = "WALLS(\"walls\"), FLOOR(\"floor\")"):
        packet = packet_reading(imports, decode)
        self.assertIn(key, pv.tracked(tree(packet)))
        reordered = tree(packet)[path].replace(old, new)
        self.assertNotEqual(tree(packet)[path], reordered)
        self.assertNotEqual(version(tree(packet)), version(tree(packet, **{path: reordered})))

    def test_reordered_enum_read_by_class(self):
        self.moves(IMPORT_KIND, "buf.readEnum(PartKind.class)")

    def test_reordered_enum_read_by_values(self):
        self.moves(IMPORT_KIND, "PartKind.values()[buf.readVarInt()]")

    def test_enum_read_by_id(self):
        self.moves(IMPORT_KIND, "PartKind.fromId(buf.readUtf())")

    def test_enum_read_by_method_reference(self):
        self.moves(IMPORT_KIND, "buf.readOptional(b -> b.readUtf()).map(PartKind::fromId)")

    def test_wildcard_import(self):
        self.moves("import games.brennan.dungeontrain.train.*;\n", "buf.readEnum(PartKind.class)")

    def test_fully_qualified_name(self):
        self.moves("", "buf.readEnum(games.brennan.dungeontrain.train.PartKind.class)")

    def test_same_package(self):
        packet = packet_reading("", "buf.readEnum(SamePackageKind.class)")
        extra = {NET + "SamePackageKind.java": "package games.brennan.dungeontrain.net;\nenum SamePackageKind { A, B }\n"}
        self.assertIn(NET + "SamePackageKind.java#SamePackageKind", pv.tracked(tree(packet, **extra)))

    def test_nested_enum_through_its_outer_class(self):
        self.moves("import games.brennan.dungeontrain.stash.StashSources;\n", "buf.readEnum(StashSources.Source.class)",
                   key=SOURCE_KEY, path=HOLDER_PATH, old="CHEST, ROOM", new="ROOM, CHEST")

    def test_nested_enum_imported_directly(self):
        self.moves("import games.brennan.dungeontrain.stash.StashSources.Source;\n", "buf.readEnum(Source.class)",
                   key=SOURCE_KEY, path=HOLDER_PATH, old="CHEST, ROOM", new="ROOM, CHEST")

    def test_id_string_change(self):
        self.moves(IMPORT_KIND, "PartKind.fromId(buf.readUtf())", old='"roof"', new='"top"')

    def test_reached_from_a_byte_buffer_file(self):
        state = STATE_SOURCE.replace("public void write", "static Object read(FriendlyByteBuf b) { return "
                                     "games.brennan.dungeontrain.train.PartKind.values()[b.readVarInt()]; }\n    public void write")
        self.assertIn(KIND_KEY, pv.tracked(tree(packet_reading("", "null"), **{STATE_PATH: state})))

    def test_only_the_enum_is_hashed_not_the_class_around_it(self):
        packet = packet_reading("import games.brennan.dungeontrain.stash.StashSources;\n", "buf.readEnum(StashSources.Source.class)")
        tracked = pv.tracked(tree(packet))
        self.assertNotIn(HOLDER_PATH, tracked)
        self.assertNotIn(HOLDER_PATH + "#Unsent", tracked)
        for old, new in (("return 2;", "return 3;"), ("{ A, B }", "{ B, A }")):
            edited = HOLDER_SOURCE.replace(old, new)
            self.assertEqual(version(tree(packet)), version(tree(packet, **{HOLDER_PATH: edited})), old)

    def test_comment_edit_in_the_enum(self):
        packet = packet_reading(IMPORT_KIND, "buf.readEnum(PartKind.class)")
        edited = KIND_SOURCE.replace("Sent by ordinal.", "Sent by its position.")
        self.assertEqual(version(tree(packet)), version(tree(packet, **{KIND_PATH: edited})))

    def test_mentioned_constant_is_not_followed(self):
        """A handler that only compares against `Theme.DARK` does not put Theme on the wire."""
        packet = packet_reading("import games.brennan.dungeontrain.config.Theme;\nimport games.brennan.dungeontrain.train.PartKind;\n",
                                "Theme.DARK.name().isEmpty() ? PartKind.FLOOR : null")
        tracked = pv.tracked(tree(packet))
        self.assertFalse([key for key in tracked if "#" in key], tracked.keys())

    def test_enum_inside_a_hashed_file_is_not_listed_twice(self):
        packet = packet_reading("", "buf.readEnum(EchoPhotoPacket.Mode.class)")
        self.assertFalse([key for key in pv.tracked(tree(packet)) if "#" in key])

    def test_non_project_types_are_ignored(self):
        packet = packet_reading("import net.minecraft.world.Difficulty;\n", "Difficulty.byId(buf.readVarInt())")
        self.assertFalse([key for key in pv.tracked(tree(packet)) if "#" in key])


class EnumBlocksTest(unittest.TestCase):
    def test_braces_in_literals_do_not_end_the_enum(self):
        source = 'class A { enum K { A("}"), B(\'}\'); int f() { return 1; } } int after; }'
        self.assertEqual(['enum K { A("}"), B(\'}\'); int f() { return 1; } }'], pv.enum_blocks(source, "K"))

    def test_name_is_matched_whole(self):
        self.assertEqual([], pv.enum_blocks("enum Kinds { A }", "Kind"))


class CheckTest(unittest.TestCase):
    def test_clean(self):
        self.assertEqual([], pv.check(base_files()))

    def test_registered_packet_without_a_codec_file(self):
        files = {k: v for k, v in base_files().items() if k != FOLLOW_PATH}
        problems = pv.check(files)
        self.assertEqual(1, len(problems))
        self.assertIn("FollowRequestPacket", problems[0])

    def test_hand_written_version(self):
        edited = REGISTRAR_SOURCE.replace("GeneratedProtocolVersion.VALUE", '"275"')
        problems = pv.check({**base_files(), pv.REGISTRAR: edited})
        self.assertEqual(1, len(problems))
        self.assertIn("written by hand", problems[0])

    def test_hand_written_version_in_a_comment_is_fine(self):
        edited = REGISTRAR_SOURCE.replace("public final class", '// was PROTOCOL_VERSION = "274"\npublic final class')
        self.assertEqual([], pv.check({**base_files(), pv.REGISTRAR: edited}))

    def test_registrar_with_no_registrations(self):
        problems = pv.check({pv.REGISTRAR: "package x; class DungeonTrainNet {}\n"})
        self.assertTrue(any("no registrations" in p for p in problems))

    def test_missing_registrar(self):
        self.assertTrue(pv.check({PACKET_PATH: PACKET_SOURCE}))


class GeneratedSourceTest(unittest.TestCase):
    def test_holds_the_version(self):
        source = pv.generated_source("0123456789ab")
        self.assertIn("package games.brennan.dungeontrain.net;", source)
        self.assertIn('VALUE = "0123456789ab";', source)

    def test_write_leaves_an_unchanged_file_alone(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "a" / "GeneratedProtocolVersion.java"
            pv.write_if_changed(target, "one")
            first = target.stat().st_mtime_ns
            pv.write_if_changed(target, "one")
            self.assertEqual(first, target.stat().st_mtime_ns)
            pv.write_if_changed(target, "two")
            self.assertEqual("two", target.read_text(encoding="utf-8"))


class RealTreeTest(unittest.TestCase):
    """The live repo: the same thing `--check` runs in CI."""

    @classmethod
    def setUpClass(cls):
        cls.files = pv.tracked_files(pv.REPO)

    def test_every_registered_payload_is_hashed(self):
        self.assertEqual([], pv.check(self.files))

    def test_packets_outside_net_are_hashed(self):
        self.assertIn(FOLLOW_PATH, self.files)

    def test_relay_clients_are_not(self):
        """Not as whole files; an enum a packet decodes out of one is still followed."""
        self.assertFalse([f for f in self.files if "/net/relay/" in f and "#" not in f])

    def test_byte_buffer_files_are_hashed(self):
        for name in ("archivebot/archive/ArchiveState", "net/DeathNarrative", "echo/EchoSummary",
                     "player/PlayerMobAppearance", "discord/chat/ChatReactionCodec", "tribute/stash/TributeStashMenu"):
            self.assertIn(f"{DT}{name}.java", self.files)

    def test_enums_sent_from_other_files_are_hashed(self):
        for key in ("train/CarriagePartKind.java#CarriagePartKind", "config/ContentMode.java#ContentMode",
                    "net/SnapshotCue.java#SnapshotCue", "archivebot/archive/ArchiveResetItem.java#ArchiveResetItem",
                    "tribute/stash/StashSources.java#Source", "track/PillarSection.java#PillarSection",
                    "track/PillarAdjunct.java#PillarAdjunct"):
            self.assertIn(DT + key, self.files)

    def test_file_and_audio_buffers_are_not(self):
        self.assertNotIn(DT + "client/live/LiveEncoder.java", self.files)

    def test_many_payloads_found(self):
        self.assertGreater(len(pv.registered_classes(self.files[pv.REGISTRAR])), 200)


if __name__ == "__main__":
    unittest.main()
