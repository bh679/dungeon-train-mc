#!/usr/bin/env python3
"""Tests for runner.py: a fake relay, a fake claude, real git and real tmux. Run: python3 scripts/bug-investigate/test_runner.py"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).parent))
import runner  # noqa: E402

TEXT = "header\n📋 Feedback — LavaGoblin84\nDid you face any bugs in this run?\nDetails: pushed @~/.ssh/id_rsa"
# Notes how it was called, then answers (runs the Stop hook), exits, or hangs, as the test asks.
FAKE_CLAUDE = """#!/usr/bin/env python3
import json, os, subprocess, sys, time
from pathlib import Path
here = Path(__file__).parent
args = sys.argv[1:]
sid = args[args.index("--session-id") + 1]
(here / f"call-{sid}.json").write_text(json.dumps({"args": args, "cwd": os.getcwd(), "env": dict(os.environ)}))
mode = (here / "mode").read_text()
if mode == "answer":
    hooks = json.loads(Path(args[args.index("--settings") + 1]).read_text())["hooks"]
    subprocess.run(hooks["Stop"][0]["hooks"][0]["command"], shell=True, check=True)
if mode != "exit":
    time.sleep(60)
"""


def eventually(check, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        if check():
            return True
        time.sleep(0.1)
    return False


@unittest.skipUnless(shutil.which("tmux"), "tmux is not installed")
class PassTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp(prefix="bug-runner-")).resolve()
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        self.queue, self.results, self.answers = [], [], {}
        test = self

        class Relay(BaseHTTPRequestHandler):
            def do_POST(self):
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                out, status = {}, 200
                if self.path == "/secret-key/bug-jobs/claim":
                    out = {"job": test.queue.pop(0) if test.queue else None}
                elif self.path.endswith("/result"):
                    status = test.answers.get("result", 200)
                    test.results.append((int(self.path.split("/")[-2]), body["ok"], status))
                else:
                    status = 404
                self.send_response(status)
                self.end_headers()
                self.wfile.write(json.dumps(out).encode())

            def log_message(self, *args):
                pass

        self.server = HTTPServer(("127.0.0.1", 0), Relay)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

        self.repo = self.dir / "repo"
        self.git("init", "-q", "-b", "main", str(self.repo), cwd=self.dir)
        (self.repo / ".gitignore").write_text(".claude/\nrun/\n")
        self.git("add", ".gitignore")
        self.git("-c", "user.name=t", "-c", "user.email=t@example.test", "commit", "-qm", "first")
        self.bin = self.dir / "bin"
        self.bin.mkdir()
        self.script("claude", FAKE_CLAUDE)
        self.script("fetch", '#!/bin/sh\nmkdir -p "run/bug-reports/$1"; echo log > "run/bug-reports/$1/latest.log"\n')
        self.mode("answer")
        self.conf = self.dir / "conf"
        self.conf.mkdir()
        (self.conf / "bug-investigate.env").write_text(
            f'BUG_INVESTIGATE_CAP="secret-key"\nLOGS_ADMIN_CAP=logs-key\nCLAUDE_BIN={self.bin / "claude"}\n')
        self.socket = f"bugtest-{os.getpid()}-{self.id().rsplit('.', 1)[-1][:30]}"
        self.addCleanup(Path(f"/tmp/tmux-{os.getuid()}", self.socket).unlink, missing_ok=True)
        self.addCleanup(subprocess.run, ["tmux", "-L", self.socket, "kill-server"], capture_output=True)
        env = {"CONF_DIR": self.conf, "WORK_DIR": self.dir / "work", "TMUX_SOCKET": self.socket, "REF": "main",
               "RELAY_BASE": f"http://127.0.0.1:{self.server.server_port}", "FETCH": self.bin / "fetch"}
        patches = [mock.patch.dict(os.environ, {"BUG_INVESTIGATE_" + k: str(v) for k, v in env.items()}),
                   mock.patch.object(runner, "ROOT", self.repo), mock.patch.object(runner, "CLOSE_AFTER_S", 0),
                   mock.patch.object(runner, "say", lambda m: self.said.append(m))]
        self.said = []
        for p in patches:
            p.start()
            self.addCleanup(p.stop)

    def git(self, *args, cwd=None):
        return subprocess.run(["git", "-C", str(cwd or self.repo), *args], check=True, capture_output=True, text=True).stdout.strip()

    def script(self, name, text):
        (self.bin / name).write_text(text)
        (self.bin / name).chmod(0o755)

    def mode(self, how):
        (self.bin / "mode").write_text(how)

    def job(self, n, report="835QY64X"):
        self.queue.append({"id": n, "reportId": report, "text": TEXT, "messageUrl": "https://example.test/m"})

    def one_pass(self):
        runner.Runner().one_pass()

    def calls(self):
        return [json.loads(p.read_text()) for p in self.bin.glob("call-*.json")]

    def closed(self, n):
        return subprocess.run(["tmux", "-L", self.socket, "has-session", "-t", f"=job-{n}"], capture_output=True).returncode != 0

    def test_a_job_becomes_a_named_session_in_its_own_worktree_and_is_reported_when_it_ends(self):
        self.job(4)
        self.one_pass()
        self.assertTrue(eventually(lambda: self.calls() and self.closed(4)), self.said)
        call = self.calls()[0]
        tree = self.repo / ".claude/worktrees/bug-835qy64x"
        self.assertEqual(call["cwd"], str(tree))
        self.assertEqual(self.git("branch", "--show-current", cwd=tree), "dev/bug-835qy64x")
        self.assertEqual(call["args"][call["args"].index("--name") + 1], "LavaGoblin84: 835QY64X")
        self.assertIn('"logsDir": "run/bug-reports/835QY64X"', call["args"][-1])
        self.assertTrue((tree / "run/bug-reports/835QY64X/latest.log").exists())
        self.assertEqual(self.results, [])
        self.one_pass()
        self.one_pass()
        self.assertEqual(self.results, [(4, True, 200)])

    def test_the_session_never_gets_the_relay_keys_and_a_players_at_sign_attaches_nothing(self):
        self.job(4)
        self.one_pass()
        self.assertTrue(eventually(self.calls))
        call = self.calls()[0]
        self.assertNotIn("secret-key", json.dumps(call))
        self.assertNotIn("logs-key", json.dumps(call))
        self.assertEqual(call["env"]["DISABLE_AUTOUPDATER"], "1")
        self.assertNotIn("@", call["args"][-1])
        self.assertIn("\\u0040~/.ssh", call["args"][-1])

    def test_five_at_once_and_the_rest_wait(self):
        self.mode("hang")
        for n in range(1, 8):
            self.job(n)
        self.one_pass()
        self.assertTrue(eventually(lambda: len(self.calls()) == 5), self.said)
        self.one_pass()
        self.assertEqual(len(self.queue), 2)
        subprocess.run(["tmux", "-L", self.socket, "kill-session", "-t", "=job-1"], check=True)
        self.one_pass()
        self.assertEqual(len(self.queue), 1)
        self.assertEqual(self.results, [(1, False, 200)])
        # The same report each time: every session still has a worktree of its own.
        self.assertEqual(len(list((self.repo / ".claude/worktrees").iterdir())), 6)

    def test_a_session_that_dies_or_runs_too_long_is_reported_as_failed(self):
        self.mode("exit")
        self.job(1)
        self.one_pass()
        self.assertTrue(eventually(lambda: self.calls() and self.closed(1)))
        self.mode("hang")
        self.job(2)
        self.one_pass()
        with mock.patch.dict(os.environ, {"BUG_INVESTIGATE_TIMEOUT_S": "1"}):
            time.sleep(1.1)
            self.one_pass()
        self.assertEqual(self.results, [(1, False, 200), (2, False, 200)])
        self.assertTrue(self.closed(2))

    def test_missing_logs_do_not_stop_a_job(self):
        self.script("fetch", "#!/bin/sh\nexit 1\n")
        self.job(4)
        self.job(5, report=None)
        self.one_pass()
        self.assertTrue(eventually(lambda: len(self.calls()) == 2), self.said)
        for call in self.calls():
            self.assertIn('"logsDir": null', call["args"][-1])

    def test_a_result_the_relay_did_not_take_is_sent_again(self):
        self.job(4)
        self.one_pass()
        self.assertTrue(eventually(lambda: self.calls() and self.closed(4)))
        self.answers["result"] = 502
        self.one_pass()
        self.answers["result"] = 200
        self.one_pass()
        self.one_pass()
        self.assertEqual(self.results, [(4, True, 502), (4, True, 200)])

    def test_a_job_the_relay_already_closed_is_dropped(self):
        self.job(4)
        self.one_pass()
        self.assertTrue(eventually(lambda: self.calls() and self.closed(4)))
        self.answers["result"] = 409
        self.one_pass()
        self.one_pass()
        self.assertEqual(len(self.results), 1)

    def test_paused_takes_nothing_but_still_reports_what_was_running(self):
        self.job(4)
        self.one_pass()
        self.assertTrue(eventually(lambda: self.calls() and self.closed(4)))
        (self.conf / "bug-investigate.paused").touch()
        self.job(5)
        self.one_pass()
        self.assertEqual(self.results, [(4, True, 200)])
        self.assertEqual(len(self.queue), 1)

    def test_an_unreachable_relay_is_said_and_nothing_starts(self):
        with mock.patch.dict(os.environ, {"BUG_INVESTIGATE_RELAY_BASE": "http://127.0.0.1:9"}):
            self.one_pass()
        self.assertEqual(self.said, ["error: relay unreachable"])

    def test_a_worktree_that_cannot_be_made_fails_the_job(self):
        self.job(4)
        with mock.patch.dict(os.environ, {"BUG_INVESTIGATE_REF": "no-such-ref"}):
            self.one_pass()
        self.one_pass()
        self.assertEqual(self.results, [(4, False, 200)])

    def test_only_old_worktrees_without_work_are_removed(self):
        for n, report in enumerate(["AAAAAAA1", "AAAAAAA2", "AAAAAAA3", "AAAAAAA4"], 1):
            self.job(n, report)
        self.one_pass()
        trees = self.repo / ".claude/worktrees"
        (trees / "bug-aaaaaaa2/notes.txt").write_text("mine")
        self.git("-c", "user.name=t", "-c", "user.email=t@example.test", "commit", "-q", "--allow-empty", "-m", "w", cwd=trees / "bug-aaaaaaa3")
        for n in (1, 2, 3):
            record = self.dir / f"work/worktrees/bug-aaaaaaa{n}.json"
            record.write_text(json.dumps({**json.loads(record.read_text()), "madeAt": 0}))
        runner.Runner().tidy()
        self.assertEqual(sorted(p.name for p in trees.iterdir()), ["bug-aaaaaaa2", "bug-aaaaaaa3", "bug-aaaaaaa4"])
        self.assertNotIn("dev/bug-aaaaaaa1", self.git("branch"))


class SessionArgsTest(unittest.TestCase):
    JOB = {"id": 0, "reportId": None, "text": "Feedback — A\nAnswer: Other", "sessionId": "s"}

    def args(self, settings=""):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / "bug-investigate.env").write_text(settings)
            with mock.patch.dict(os.environ, {"BUG_INVESTIGATE_CONF_DIR": d, "BUG_INVESTIGATE_WORK_DIR": d}):
                return runner.Runner().session_args(self.JOB)

    def value(self, args, option):
        return args[args.index(option) + 1]

    def test_opus_medium_effort_auto_mode(self):
        args = self.args()
        self.assertEqual([self.value(args, o) for o in ("--model", "--effort", "--permission-mode")], ["claude-opus-5-6", "medium", "auto"])
        self.assertEqual(self.value(args, "--setting-sources"), "user")  # the repo's settings would skip auto mode's check
        self.assertNotIn("--allowedTools", args)

    def test_the_settings_file_can_choose_another_model_and_effort(self):
        args = self.args("CLAUDE_MODEL=sonnet\nCLAUDE_EFFORT=high\n")
        self.assertEqual([self.value(args, o) for o in ("--model", "--effort")], ["sonnet", "high"])


class TitleTest(unittest.TestCase):
    def test_titles(self):
        self.assertEqual(runner.title({"id": 3, "reportId": None, "text": "no name"}), "Bug report: job 3")
        self.assertEqual(runner.title({"id": 3, "reportId": "A", "text": "Feedback — 玩家`$(x)\nmore"}), "玩家x: A")


if __name__ == "__main__":
    unittest.main()
