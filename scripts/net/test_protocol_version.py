#!/usr/bin/env python3
"""Unit tests for protocol-version.py: what changes the computed PROTOCOL_VERSION and what does not.

The version must move with any code change in a packet file (a new field, a reordered enum) and must
stay put for comment, formatting and line-ending edits, and for files that hold no stream codec (the
HTTP relay clients). The last tests run the real tree: every payload the registrar registers has to
be part of the hash, which is the check CI's `net-checks` job runs.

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
        self.assertFalse([f for f in self.files if "/net/relay/" in f])

    def test_many_payloads_found(self):
        self.assertGreater(len(pv.registered_classes(self.files[pv.REGISTRAR])), 200)


if __name__ == "__main__":
    unittest.main()
