#!/usr/bin/env python3
"""Unit tests for protocol-version.py: what changes the computed PROTOCOL_VERSION and what does not.

The version must move with a change to what a packet file sends (a new field, a reordered enum, a
constant, a helper method) and must stay put for comment, formatting, line-ending and import edits,
for edits inside a handler (what a packet does on arrival), and for files that hold no stream codec
(the HTTP relay clients). The last tests run the real tree: every payload the registrar registers has to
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
    public static final String WIRE_VERSION = "dt-handshake-1";
    public static void register(Object event) {
        Object registrar = event.registrar("dungeontrain").versioned(WIRE_VERSION);
        registrar.configurationToClient(games.brennan.dungeontrain.net.handshake.HelloPacket.TYPE,
            games.brennan.dungeontrain.net.handshake.HelloPacket.STREAM_CODEC,
            games.brennan.dungeontrain.net.handshake.HelloPacket::handle);
        registrar.configurationToServer(games.brennan.dungeontrain.net.handshake.HelloReplyPacket.TYPE,
            games.brennan.dungeontrain.net.handshake.HelloReplyPacket.STREAM_CODEC,
            games.brennan.dungeontrain.net.handshake.HelloReplyPacket::handle);
        registrar.playToClient(EchoPhotoPacket.TYPE, EchoPhotoPacket.STREAM_CODEC, EchoPhotoPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket.TYPE,
            games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket.STREAM_CODEC,
            games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket::handle);
    }
}
"""
PACKET_SOURCE = """package games.brennan.dungeontrain.net;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;
public record EchoPhotoPacket(int id, Mode mode) {
    public enum Mode { FRONT, BACK }
    static final int MAX_ID = 64;
    public static final StreamCodec<FriendlyByteBuf, EchoPhotoPacket> STREAM_CODEC =
        StreamCodec.of(EchoPhotoPacket::encode, EchoPhotoPacket::decode);
    private static void encode(FriendlyByteBuf buf, EchoPhotoPacket p) {
        buf.writeVarInt(p.id); // the photo
        buf.writeEnum(p.mode);
    }
    static int clamp(int id) {
        return Math.min(id, MAX_ID);
    }
    public static void handle(EchoPhotoPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (packet.id() < 0) return;
            EchoPhotos.show(clamp(packet.id()), "photo {0}");
        });
    }
}
"""
FOLLOW_PATH = pv.SRC_ROOT + "/games/brennan/dungeontrain/trainperks/follow/FollowRequestPacket.java"
FOLLOW_SOURCE = "package x;\nrecord FollowRequestPacket() { static final StreamCodec<A, B> STREAM_CODEC = null; }\n"


HANDSHAKE_DIR = NET + "handshake/"
HELLO_PATH = HANDSHAKE_DIR + "HelloPacket.java"
REPLY_PATH = HANDSHAKE_DIR + "HelloReplyPacket.java"
HELLO_SOURCE = "package x;\nrecord HelloPacket() { static final StreamCodec<A, B> STREAM_CODEC = null; }\n"
REPLY_SOURCE = "package x;\nrecord HelloReplyPacket() { static final StreamCodec<A, B> STREAM_CODEC = null; }\n"
HANDSHAKE_SOURCE = """package x;
import net.minecraft.network.codec.StreamCodec;
final class VersionHandshake {
    static void onRegisterTasks(RegisterConfigurationTasksEvent event) { event.register(new Task()); }
    static void decide(Object listener, String theirs) {
        if (!DungeonTrainNet.PROTOCOL_VERSION.equals(theirs)) listener.disconnect(reason());
    }
}
"""


def base_files() -> dict:
    return {pv.REGISTRAR: REGISTRAR_SOURCE, PACKET_PATH: PACKET_SOURCE, FOLLOW_PATH: FOLLOW_SOURCE,
            HELLO_PATH: HELLO_SOURCE, REPLY_PATH: REPLY_SOURCE, pv.HANDSHAKE: HANDSHAKE_SOURCE}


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


class HandlerEditsStayTest(unittest.TestCase):
    """What a packet does on arrival is not what it sends: old and new builds can still talk."""

    def setUp(self):
        self.base = pv.version_of(base_files())

    def same(self, edited):
        self.assertNotEqual(PACKET_SOURCE, edited, "the edit did not apply")
        self.assertEqual(self.base, pv.version_of(with_packet(edited)))

    def test_handler_logic_edit(self):
        self.same(PACKET_SOURCE.replace("if (packet.id() < 0) return;", "if (packet.id() < 1) return;"))

    def test_handler_gains_a_call(self):
        self.same(PACKET_SOURCE.replace("ctx.enqueueWork(() -> {", "Backups.note(packet);\n        ctx.enqueueWork(() -> {"))

    def test_handler_emptied(self):
        start = PACKET_SOURCE.index("ctx.enqueueWork")
        end = PACKET_SOURCE.index("});", start) + 3
        self.same(PACKET_SOURCE[:start] + PACKET_SOURCE[end:])

    def test_import_added(self):
        self.same(PACKET_SOURCE.replace("import net.minecraft", "import games.brennan.dungeontrain.Backups;\nimport net.minecraft"))

    def test_import_removed(self):
        self.same(PACKET_SOURCE.replace("import net.minecraft.network.FriendlyByteBuf;\n", ""))

    def test_static_and_wildcard_imports(self):
        self.same(PACKET_SOURCE.replace("import net.minecraft", "import static a.B.c;\nimport a.b.*;\nimport net.minecraft"))

    def test_brackets_and_quotes_inside_handler_strings(self):
        """A brace in a string must not end the handler early, in either version of the text."""
        a = PACKET_SOURCE.replace('"photo {0}"', '"photo }"')
        b = PACKET_SOURCE.replace('"photo {0}"', '"} \\" { photo"')
        self.same(a)
        self.same(b)

    def test_handler_with_throws_and_other_parameter_order(self):
        base = PACKET_SOURCE.replace(
            "handle(EchoPhotoPacket packet, IPayloadContext ctx) {",
            "handle(final IPayloadContext ctx, EchoPhotoPacket packet) throws java.io.IOException, Oops {")
        edited = base.replace("if (packet.id() < 0) return;", "")
        self.assertEqual(pv.version_of(with_packet(base)), pv.version_of(with_packet(edited)))

    def test_every_handler_in_a_file_is_left_out(self):
        second = "    static void handleLate(EchoPhotoPacket p, IPayloadContext ctx) { late(1); }\n}\n"
        base = PACKET_SOURCE[:PACKET_SOURCE.rindex("}")] + second
        self.assertEqual(2, pv.wire_text(base)[1])
        self.assertEqual(pv.version_of(with_packet(base)), pv.version_of(with_packet(base.replace("late(1)", "late(2)"))))


class VersionMovesTest(unittest.TestCase):
    def setUp(self):
        self.base = pv.version_of(base_files())

    def moved(self, edited):
        self.assertNotEqual(PACKET_SOURCE, edited, "the edit did not apply")
        self.assertNotEqual(self.base, pv.version_of(with_packet(edited)))

    def test_record_component_added(self):
        self.moved(PACKET_SOURCE.replace("(int id, Mode mode)", "(int id, Mode mode, boolean big)"))

    def test_codec_line_change(self):
        self.moved(PACKET_SOURCE.replace("EchoPhotoPacket::decode", "EchoPhotoPacket::decodeV2"))

    def test_constant_change(self):
        self.moved(PACKET_SOURCE.replace("MAX_ID = 64", "MAX_ID = 128"))

    def test_helper_method_change(self):
        """Not a handler: a helper may shape what is sent (#3205, a JSON payload gaining a key)."""
        self.moved(PACKET_SOURCE.replace("Math.min(id, MAX_ID)", "Math.max(0, Math.min(id, MAX_ID))"))

    def test_handler_signature_change(self):
        self.moved(PACKET_SOURCE.replace("handle(EchoPhotoPacket packet,", "handle(EchoPhotoPacket photo,"))

    def test_code_after_the_handler_still_counts(self):
        grown = PACKET_SOURCE[:PACKET_SOURCE.rindex("}")] + "    static final int AFTER = 1;\n}\n"
        self.assertNotEqual(pv.version_of(with_packet(grown)), pv.version_of(with_packet(grown.replace("AFTER = 1", "AFTER = 2"))))

    def test_registrar_handler_lambda_still_counts(self):
        """The registrar is the list of packets; nothing in it is left out but imports."""
        a = REGISTRAR_SOURCE.replace("EchoPhotoPacket::handle", "(EchoPhotoPacket p, IPayloadContext ctx) -> { one(); }")
        b = a.replace("one();", "two();")
        self.assertNotEqual(pv.version_of({**base_files(), pv.REGISTRAR: a}), pv.version_of({**base_files(), pv.REGISTRAR: b}))

    def test_unbalanced_file_is_hashed_whole(self):
        """Fail towards a new version: with a bracket missing, a handler edit moves it again."""
        broken = PACKET_SOURCE[:PACKET_SOURCE.rindex("}")]
        self.assertEqual(0, pv.wire_text(broken)[1])
        edited = broken.replace("if (packet.id() < 0) return;", "")
        self.assertNotEqual(pv.version_of(with_packet(broken)), pv.version_of(with_packet(edited)))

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


class WireTextTest(unittest.TestCase):
    def test_handler_body_is_gone_and_the_rest_is_kept(self):
        text, count = pv.wire_text(PACKET_SOURCE)
        self.assertEqual(1, count)
        self.assertNotIn("enqueueWork", text)
        self.assertNotIn("import", text)
        self.assertIn("handle(EchoPhotoPacket packet, IPayloadContext ctx) {}", text)
        self.assertIn("return Math.min(id, MAX_ID);", text)
        self.assertIn("buf.writeEnum(p.mode);", text)

    def test_import_inside_a_text_block_is_kept(self):
        source = 'class A { String t = """\nimport a.B;\n"""; }\n'
        self.assertIn("import a.B;", pv.wire_text(source)[0])

    def test_mask_keeps_length_and_blanks_literals(self):
        source = 'a("}{"); c = \'{\'; t = """\n}\n""";'
        masked = pv.mask_literals(source)
        self.assertEqual(len(source), len(masked))
        self.assertNotIn("}", masked)
        self.assertTrue(pv.brackets_balance(masked))

    def test_keep_handlers(self):
        text, count = pv.wire_text(PACKET_SOURCE, keep_handlers=True)
        self.assertEqual(0, count)
        self.assertIn("enqueueWork", text)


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

    def test_no_handler_found_anywhere(self):
        """If the handler shape changes (a renamed context type), say so instead of quietly hashing them."""
        edited = PACKET_SOURCE.replace("IPayloadContext ctx", "PayloadContext ctx")
        problems = pv.check(with_packet(edited))
        self.assertEqual(1, len(problems))
        self.assertIn("no handler method", problems[0])


class HandshakeCheckTest(unittest.TestCase):
    """The packet hash is only a guard while the handshake compares it; these are the ways it could stop."""

    def problems(self, **changed) -> list:
        return pv.check({**base_files(), **changed})

    def test_registrar_back_on_the_packet_hash(self):
        edited = REGISTRAR_SOURCE.replace(".versioned(WIRE_VERSION)", ".versioned(PROTOCOL_VERSION)")
        problems = self.problems(**{pv.REGISTRAR: edited})
        self.assertEqual(1, len(problems))
        self.assertIn("must be WIRE_VERSION", problems[0])

    def test_registrar_with_no_version(self):
        edited = REGISTRAR_SOURCE.replace(".versioned(WIRE_VERSION)", "")
        self.assertTrue(any("no .versioned" in p for p in self.problems(**{pv.REGISTRAR: edited})))

    def test_wire_version_changed_in_one_place_only(self):
        edited = REGISTRAR_SOURCE.replace('"dt-handshake-1"', '"dt-handshake-2"')
        problems = self.problems(**{pv.REGISTRAR: edited})
        self.assertEqual(1, len(problems))
        self.assertIn("change both", problems[0])

    def test_hello_not_registered(self):
        edited = REGISTRAR_SOURCE.replace("HelloPacket.STREAM_CODEC", "HelloPacket.CODEC")
        self.assertTrue(any(p.startswith("HelloPacket is not registered") for p in self.problems(**{pv.REGISTRAR: edited})))

    def test_reply_not_registered(self):
        edited = REGISTRAR_SOURCE.replace("HelloReplyPacket.STREAM_CODEC", "HelloReplyPacket.CODEC")
        self.assertTrue(any(p.startswith("HelloReplyPacket is not registered") for p in self.problems(**{pv.REGISTRAR: edited})))

    def test_handshake_file_gone(self):
        files = {k: v for k, v in base_files().items() if k != pv.HANDSHAKE}
        self.assertTrue(any("nothing compares PROTOCOL_VERSION at login" in p for p in pv.check(files)))

    def test_handshake_no_longer_refuses(self):
        edited = HANDSHAKE_SOURCE.replace("listener.disconnect(reason());", "log();")
        self.assertTrue(any("disconnect(" in p for p in self.problems(**{pv.HANDSHAKE: edited})))

    def test_handshake_no_longer_runs_at_login(self):
        edited = HANDSHAKE_SOURCE.replace("RegisterConfigurationTasksEvent", "Object")
        self.assertTrue(any("RegisterConfigurationTasksEvent" in p for p in self.problems(**{pv.HANDSHAKE: edited})))

    def test_commented_out_check_does_not_count(self):
        edited = HANDSHAKE_SOURCE.replace("listener.disconnect(reason());", "// listener.disconnect(reason());")
        self.assertTrue(self.problems(**{pv.HANDSHAKE: edited}))


class FingerprintTest(unittest.TestCase):
    def test_one_per_file_named_by_path(self):
        prints = pv.fingerprints(base_files())
        self.assertEqual(len(base_files()), len(prints))
        self.assertIn("net/EchoPhotoPacket", prints)
        self.assertIn("trainperks/follow/FollowRequestPacket", prints)
        self.assertRegex(prints["net/EchoPhotoPacket"], r"^[0-9a-f]{8}$")

    def test_only_the_changed_file_moves(self):
        before = pv.fingerprints(base_files())
        after = pv.fingerprints(with_packet(PACKET_SOURCE.replace("buf.writeEnum(p.mode);", "buf.writeEnum(p.mode); buf.writeLong(1L);")))
        self.assertEqual(["net/EchoPhotoPacket"], [k for k in before if before[k] != after[k]])

    def test_comment_edit_moves_nothing(self):
        self.assertEqual(pv.fingerprints(base_files()),
                         pv.fingerprints(with_packet(PACKET_SOURCE.replace("// the photo", "// which photo"))))

    def test_handler_edit_moves_nothing(self):
        """The version ignores handler bodies, so no file may be named as differing for one."""
        edited = PACKET_SOURCE.replace("if (packet.id() < 0) return;", "if (packet.id() < 1) return;")
        self.assertNotEqual(PACKET_SOURCE, edited)
        self.assertEqual(pv.fingerprints(base_files()), pv.fingerprints(with_packet(edited)))


class GeneratedSourceTest(unittest.TestCase):
    def test_holds_the_version(self):
        source = pv.generated_source("0123456789ab", {"net/B": "22222222", "net/A": "11111111"})
        self.assertIn("package games.brennan.dungeontrain.net;", source)
        self.assertIn('VALUE = "0123456789ab";', source)
        self.assertIn('"net/A", "11111111",\n        "net/B", "22222222",', source)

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

    def test_every_file_parses_and_handlers_are_found(self):
        texts = pv.wire_texts(self.files)
        unbalanced = [rel for rel, text in self.files.items() if not pv.brackets_balance(pv.mask_literals(pv.strip_comments(text)))]
        self.assertEqual([], unbalanced)
        self.assertGreater(sum(count for _, count in texts.values()), 200)
        self.assertEqual(0, texts[pv.REGISTRAR][1])

    def test_no_typed_handler_is_missed(self):
        """Every `IPayloadContext name` parameter outside the registrar sits in a head the cut matched."""
        missed = []
        for rel, text in self.files.items():
            if rel == pv.REGISTRAR:
                continue
            masked = pv.mask_literals(pv.strip_comments(text))
            masked = pv.without_spans(masked, [m.span() for m in pv.IMPORT_LINE.finditer(masked)])
            typed = len(pv.re.findall(r"\bIPayloadContext\s+\w+\s*[,)]", masked))
            if typed != len(pv.handler_bodies(masked)):
                missed.append(rel)
        self.assertEqual([], missed)


if __name__ == "__main__":
    unittest.main()
