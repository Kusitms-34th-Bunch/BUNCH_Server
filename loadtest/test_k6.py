"""Exercise the actual k6 guardrails against a local stub, without the app."""
import http.server
import json
import os
from pathlib import Path
import shutil
import subprocess
import threading
import unittest

ROOT = Path(__file__).resolve().parent.parent
K6 = os.environ.get("K6_BIN") or shutil.which("k6")


@unittest.skipUnless(K6 and (ROOT / "loadtest/.runtime/fixtures.json").exists(),
                     "Requires k6 and ignored local fixtures; run local.py start/seed first")
class K6GuardsTest(unittest.TestCase):
    def run_k6(self, *args, **settings):
        env = {key: os.environ[key] for key in ("PATH", "HOME", "TMPDIR", "LANG") if key in os.environ}
        env.update(settings)
        return subprocess.run([K6, *args], cwd=ROOT, env=env,
                              capture_output=True, text=True, timeout=15)

    def test_non_loopback_and_invalid_options_fail_before_requests(self):
        for settings in ({"BASE_URL": "https://example.invalid"}, {"RATE": "0"},
                         {"RATE": "1.5"}, {"API": "unknown"}, {"DURATION": "forever"}):
            with self.subTest(settings=settings):
                env = {"DURATION": "1s", "RATE": "1", **settings}
                result = self.run_k6("run", "loadtest/k6/api-baseline.js", **env)
                self.assertNotEqual(result.returncode, 0)

    def test_redirect_is_not_followed_and_fails_threshold(self):
        calls = []

        class RedirectHandler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                calls.append(self.path)
                self.send_response(302)
                self.send_header("Location", "/redirect-target")
                self.end_headers()

            def log_message(self, *_args):
                pass

        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), RedirectHandler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            result = self.run_k6("run", "loadtest/k6/api-baseline.js",
                                 BASE_URL=f"http://127.0.0.1:{server.server_port}",
                                 API="bunches", RATE="1", DURATION="1s")
            self.assertNotEqual(result.returncode, 0)
            self.assertTrue(calls)
            self.assertTrue(all(path == "/api/v1/members/me/bunches" for path in calls))
            self.assertNotIn("/redirect-target", calls)
        finally:
            server.shutdown()
            server.server_close()
            thread.join(timeout=2)

    def test_malformed_later_item_cannot_hide_behind_valid_first_item(self):
        payloads = {
            "photos": {"totalCount": 2, "photos": [{"photoId": 1, "thumbnailUrl": "local-only"}, None]},
            "feed": {"bundleCount": 1, "items": [{"type": "BUNDLE", "bundle": {"id": 1}},
                                                 {"type": "INVALID"}]},
        }
        for api, data in payloads.items():
            with self.subTest(api=api):
                body = json.dumps({"success": True, "data": data}).encode()

                class MalformedPageHandler(http.server.BaseHTTPRequestHandler):
                    def do_GET(self):
                        self.send_response(200)
                        self.send_header("Content-Type", "application/json")
                        self.send_header("Content-Length", str(len(body)))
                        self.end_headers()
                        self.wfile.write(body)

                    def log_message(self, *_args):
                        pass

                server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), MalformedPageHandler)
                thread = threading.Thread(target=server.serve_forever, daemon=True)
                thread.start()
                try:
                    result = self.run_k6("run", "loadtest/k6/api-baseline.js",
                                         BASE_URL=f"http://127.0.0.1:{server.server_port}",
                                         API=api, RATE="1", DURATION="1s")
                    self.assertNotEqual(result.returncode, 0)
                finally:
                    server.shutdown()
                    server.server_close()
                    thread.join(timeout=2)


if __name__ == "__main__":
    unittest.main()
