#!/usr/bin/env python3
"""Tests for lib/relay-cap.sh and the two scripts that use it, with a made-up `ssh` and a made-up relay.

Runnable directly or by pytest. Needs bash, curl and python3. Nothing leaves this machine.
"""
import http.server
import json
import os
import subprocess
import tempfile
import threading
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SECRET = "s3cret-cap"
REPORT = "7K3QX9MD"
# Notes how it was called, then answers as FAKE_OUT / FAKE_ERR / FAKE_CODE say.
FAKE_SSH = """#!/bin/sh
printf '%s\\n' "$*" >> "$FAKE_LOG"
[ -z "$FAKE_ERR" ] || echo "$FAKE_ERR" >&2
printf '%s\\n' "$FAKE_OUT"
exit "${FAKE_CODE:-0}"
"""


class Relay(http.server.BaseHTTPRequestHandler):
    def answer(self, body):
        self.server.seen.append((self.command, self.path))
        self.send_response(200)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.answer(json.dumps({"reportId": REPORT, "files": []}).encode())

    def do_POST(self):
        self.rfile.read(int(self.headers["Content-Length"]))
        self.answer(b'{"ok":true}')

    def log_message(self, *args):
        pass


class RelayCapTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.log = os.path.join(tmp.name, "ssh.log")
        ssh = os.path.join(tmp.name, "ssh")
        with open(ssh, "w", encoding="utf-8") as f:
            f.write(FAKE_SSH)
        os.chmod(ssh, 0o755)
        drop = ("LOGS_ADMIN_CAP", "DT_RELAY_SSH", "DT_RELAY_BASE")
        self.env = {**{k: v for k, v in os.environ.items() if k not in drop},
                    "PATH": tmp.name + os.pathsep + os.environ["PATH"], "FAKE_LOG": self.log,
                    "FAKE_OUT": "", "FAKE_ERR": "", "FAKE_CODE": "0"}

    def run_cap(self, **env):
        lib = os.path.join(HERE, "lib", "relay-cap.sh")
        return subprocess.run(["bash", "-euo", "pipefail", "-c", f'. "{lib}"; relay_admin_cap'],
                              env={**self.env, **env}, capture_output=True, text=True)

    def ssh_calls(self):
        if not os.path.exists(self.log):
            return []
        with open(self.log, encoding="utf-8") as f:
            return f.read().splitlines()

    def test_reads_the_key_by_domain_name(self):
        r = self.run_cap(FAKE_OUT=f'"{SECRET}"\r')
        self.assertEqual((r.returncode, r.stdout, r.stderr), (0, SECRET, ""))
        self.assertIn(" bitnami@brennan.games ", self.ssh_calls()[0])

    def test_another_server_can_be_named(self):
        self.run_cap(FAKE_OUT=SECRET, DT_RELAY_SSH="me@elsewhere")
        self.assertIn(" me@elsewhere ", self.ssh_calls()[0])

    def test_a_given_key_needs_no_ssh(self):
        r = self.run_cap(LOGS_ADMIN_CAP=SECRET)
        self.assertEqual((r.returncode, r.stdout, self.ssh_calls()), (0, SECRET, []))

    def test_ssh_failure_says_why_without_the_key(self):
        r = self.run_cap(FAKE_OUT=SECRET, FAKE_ERR="Permission denied (publickey).", FAKE_CODE="255")
        self.assertEqual((r.returncode, r.stdout), (1, ""))
        self.assertIn("Permission denied (publickey).", r.stderr)
        self.assertNotIn(SECRET, r.stderr)

    def test_a_server_without_the_key_is_its_own_error(self):
        r = self.run_cap(FAKE_ERR="grep: .env: No such file or directory")
        self.assertEqual((r.returncode, r.stdout), (1, ""))
        self.assertIn("found no LOGS_ADMIN_CAP", r.stderr)
        self.assertIn("No such file", r.stderr)

    def relay(self):
        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Relay)
        server.seen = []
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        return server

    def run_script(self, root, name, *args, **env):
        """A copy of the script in its own root, so its output and changelog are not this checkout's."""
        relay_dir = os.path.join(root, "scripts", "relay")
        os.makedirs(os.path.join(relay_dir, "lib"))
        for rel in (name, os.path.join("lib", "relay-cap.sh")):
            with open(os.path.join(HERE, rel), encoding="utf-8") as src, \
                    open(os.path.join(relay_dir, rel), "w", encoding="utf-8") as dst:
                dst.write(src.read())
        notes = os.path.join(root, ".github", "release-notes", "unreleased")
        os.makedirs(notes)
        with open(os.path.join(notes, "a-fix.json"), "w", encoding="utf-8") as f:
            f.write("{}")
        return subprocess.run(["bash", os.path.join(relay_dir, name), *args],
                              env={**self.env, **env}, cwd="/", capture_output=True, text=True)

    def test_both_scripts_call_the_relay_with_the_key(self):
        cases = {"bug-report.sh": ([REPORT], ("GET", f"/{SECRET}/logs/id/{REPORT}")),
                 "link-bug-fix.sh": (["a-fix", "1", REPORT], ("POST", f"/{SECRET}/bug-fixes/link"))}
        for name, (args, request) in cases.items():
            with self.subTest(name), tempfile.TemporaryDirectory() as root:
                server = self.relay()
                base = f"http://127.0.0.1:{server.server_port}"
                r = self.run_script(root, name, *args, FAKE_OUT=SECRET, DT_RELAY_BASE=base)
                self.assertEqual(r.returncode, 0, r.stderr)
                self.assertEqual(server.seen, [request])
                self.assertNotIn(SECRET, r.stdout + r.stderr)

    def test_neither_script_calls_the_relay_without_a_key(self):
        for name, args in {"bug-report.sh": [REPORT], "link-bug-fix.sh": ["a-fix", "1", REPORT]}.items():
            with self.subTest(name), tempfile.TemporaryDirectory() as root:
                server = self.relay()
                r = self.run_script(root, name, *args, FAKE_ERR="Connection refused", FAKE_CODE="255",
                                    DT_RELAY_BASE=f"http://127.0.0.1:{server.server_port}")
                self.assertEqual((r.returncode, server.seen), (1, []))
                self.assertIn("Connection refused", r.stderr)


if __name__ == "__main__":
    unittest.main()
