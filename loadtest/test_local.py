"""Regression checks for isolation, local credentials and process ownership."""
import base64
import hashlib
import hmac
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("loadtest_local", Path(__file__).with_name("local.py"))
local = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(local)


class IsolationTest(unittest.TestCase):
    def test_host_credentials_are_not_inherited(self):
        with patch.dict(local.os.environ, {"PATH": "/bin", "HOME": "/test", "JWT_SECRET": "host-secret",
                                          "DB_URL": "jdbc:postgresql://production/db",
                                          "R2_ACCESS_KEY_ID": "host-key", "JAVA_TOOL_OPTIONS": "host-options"},
                        clear=True):
            self.assertEqual(local.clean_env(), {"PATH": "/bin", "HOME": "/test"})

    def test_token_signature_type_session_and_expiry_match_app(self):
        secret = bytes(range(64))
        with patch.object(local.time, "time", return_value=1000):
            token = local.jwt(secret, 7, "local-session", "access")
        head, body, signature = token.split(".")
        decode = lambda part: base64.urlsafe_b64decode(part + "=" * (-len(part) % 4))
        self.assertEqual(json.loads(decode(head))["alg"], "HS512")
        claims = json.loads(decode(body))
        self.assertEqual((claims["sub"], claims["sid"], claims["role"], claims["tokenType"]),
                         ("7", "local-session", "ROLE_USER", "access"))
        self.assertEqual(claims["exp"] - claims["iat"], 86400)
        self.assertTrue(hmac.compare_digest(decode(signature),
                        hmac.new(secret, (head + "." + body).encode(), hashlib.sha512).digest()))
        refresh_claims = json.loads(decode(local.jwt(secret, 7, "local-session", "refresh").split(".")[1]))
        self.assertNotIn("role", refresh_claims)
        self.assertEqual(refresh_claims["tokenType"], "refresh")

    def test_refuses_to_signal_reused_pid(self):
        with tempfile.TemporaryDirectory() as folder:
            runtime = Path(folder)
            (runtime / "app.pid").write_text("123")
            with patch.object(local, "RUNTIME", runtime), patch.object(local.subprocess, "run") as run:
                run.return_value = subprocess.CompletedProcess([], 0, "java -jar another-app.jar", "")
                with self.assertRaisesRegex(RuntimeError, "another process"):
                    local.owned_pid()

    def test_private_files_are_owner_only(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "fixture.json"
            local.private_file(path, "redacted")
            self.assertEqual(path.stat().st_mode & 0o777, 0o600)

    def test_remote_docker_is_refused_before_mutation(self):
        with patch.dict(local.os.environ, {"DOCKER_HOST": "ssh://remote.example"}, clear=True):
            with self.assertRaisesRegex(RuntimeError, "remote Docker"):
                local.require_local_docker()


if __name__ == "__main__":
    unittest.main()
