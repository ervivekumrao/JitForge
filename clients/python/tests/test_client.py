"""
Tests for JitForge Python SDK Client.
"""
import base64
import json
import unittest
from unittest.mock import MagicMock, patch
import urllib.error

from jitforge.client import JitForgeClient, CompilationError, ExecutionError


class TestJitForgeClient(unittest.TestCase):

    def setUp(self):
        self.client = JitForgeClient(endpoint="http://localhost:8080", api_key="secret-token-123", timeout=5.0)

    def test_headers_include_api_key(self):
        headers = self.client._headers("application/json")
        self.assertEqual(headers["Accept"], "application/json")
        self.assertEqual(headers["Content-Type"], "application/json")
        self.assertEqual(headers["X-API-Key"], "secret-token-123")

    @patch("urllib.request.urlopen")
    def test_is_alive_and_ready(self, mock_urlopen):
        mock_resp = MagicMock()
        mock_resp.status = 200
        mock_resp.__enter__.return_value = mock_resp
        mock_urlopen.return_value = mock_resp

        self.assertTrue(self.client.is_alive())
        self.assertTrue(self.client.is_ready())

    @patch("urllib.request.urlopen")
    def test_is_alive_failure(self, mock_urlopen):
        mock_urlopen.side_effect = Exception("Connection refused")
        self.assertFalse(self.client.is_alive())

    @patch("urllib.request.urlopen")
    def test_get_metrics(self, mock_urlopen):
        mock_resp = MagicMock()
        mock_resp.read.return_value = b"# HELP jvm_memory_used\njvm_memory_used 1024\n"
        mock_resp.__enter__.return_value = mock_resp
        mock_urlopen.return_value = mock_resp

        metrics = self.client.get_metrics()
        self.assertIn("jvm_memory_used 1024", metrics)

    @patch("urllib.request.urlopen")
    def test_compile_success(self, mock_urlopen):
        fake_bytecode = b"\xca\xfe\xba\xbe\x00\x00\x00\x34"
        b64 = base64.b64encode(fake_bytecode).decode("ascii")

        mock_resp = MagicMock()
        mock_resp.read.return_value = json.dumps({
            "success": True,
            "className": "com.demo.Foo",
            "bytecode": b64,
            "cached": False
        }).encode("utf-8")
        mock_resp.__enter__.return_value = mock_resp
        mock_urlopen.return_value = mock_resp

        result = self.client.compile("public class Foo {}", compiler="JANINO")
        self.assertTrue(result["success"])
        self.assertEqual(result["className"], "com.demo.Foo")
        self.assertEqual(result["bytecode_bytes"], fake_bytecode)

    @patch("urllib.request.urlopen")
    def test_compile_error_raises_compilation_error(self, mock_urlopen):
        err = urllib.error.HTTPError(
            url="http://localhost:8080/api/compile",
            code=400,
            msg="Bad Request",
            hdrs={},
            fp=MagicMock(read=lambda: b"Syntax error on line 1")
        )
        mock_urlopen.side_effect = err

        with self.assertRaises(CompilationError) as ctx:
            self.client.compile("invalid java code")
        self.assertIn("Syntax error", str(ctx.exception))

    @patch("urllib.request.urlopen")
    def test_execute_success(self, mock_urlopen):
        mock_resp = MagicMock()
        mock_resp.read.return_value = json.dumps({
            "success": True,
            "result": 42
        }).encode("utf-8")
        mock_resp.__enter__.return_value = mock_resp
        mock_urlopen.return_value = mock_resp

        res = self.client.execute("com.demo.Foo", "calculate", [10, 32], param_types=["int", "int"])
        self.assertEqual(res, 42)
        sent_req = mock_urlopen.call_args.args[0]
        sent_payload = json.loads(sent_req.data.decode("utf-8"))
        self.assertEqual(sent_payload["paramTypes"], ["int", "int"])

    @patch("urllib.request.urlopen")
    def test_execute_error_raises_execution_error(self, mock_urlopen):
        err = urllib.error.HTTPError(
            url="http://localhost:8080/api/execute",
            code=403,
            msg="Forbidden",
            hdrs={},
            fp=MagicMock(read=lambda: b"Class access restricted")
        )
        mock_urlopen.side_effect = err

        with self.assertRaises(ExecutionError) as ctx:
            self.client.execute("java.lang.System", "exit")
        self.assertIn("Class access restricted", str(ctx.exception))

    @patch("urllib.request.urlopen")
    def test_get_bytecode_success(self, mock_urlopen):
        fake_bytecode = b"\xca\xfe\xba\xbe\x01\x02\x03\x04"
        mock_resp = MagicMock()
        mock_resp.read.return_value = fake_bytecode
        mock_resp.__enter__.return_value = mock_resp
        mock_urlopen.return_value = mock_resp

        bytes_out = self.client.get_bytecode("com.demo.Foo")
        self.assertEqual(bytes_out, fake_bytecode)

    @patch("urllib.request.urlopen")
    def test_get_bytecode_not_found_raises_key_error(self, mock_urlopen):
        err = urllib.error.HTTPError(
            url="http://localhost:8080/api/bytecode",
            code=404,
            msg="Not Found",
            hdrs={},
            fp=MagicMock(read=lambda: b"Not Found")
        )
        mock_urlopen.side_effect = err

        with self.assertRaises(KeyError):
            self.client.get_bytecode("com.demo.Unknown")


if __name__ == "__main__":
    unittest.main()
