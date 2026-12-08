"""
JitForge Python Client SDK
Zero-dependency client implementation using Python standard library.
"""
import base64
import json
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Dict, List, Optional


class CompilationError(Exception):
    """Raised when compilation fails on the remote JitForge daemon."""
    pass


class ExecutionError(Exception):
    """Raised when method execution fails or times out."""
    pass


class JitForgeClient:
    """
    Client for interacting with the JitForge REST microservice.
    """

    def __init__(self, endpoint: str = "http://localhost:8080", api_key: Optional[str] = None, timeout: float = 10.0):
        self.endpoint = endpoint.rstrip("/")
        self.api_key = api_key
        self.timeout = timeout

    def _headers(self, content_type: str = "application/json") -> Dict[str, str]:
        headers = {
            "Accept": "application/json",
            "Content-Type": content_type,
            "User-Agent": "JitForge-Python-Client/1.0.0"
        }
        if self.api_key:
            headers["X-API-Key"] = self.api_key
        return headers

    def is_alive(self) -> bool:
        """Checks Kubernetes liveness probe."""
        try:
            req = urllib.request.Request(f"{self.endpoint}/api/live", headers=self._headers(), method="GET")
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return resp.status == 200
        except Exception:
            return False

    def is_ready(self) -> bool:
        """Checks Kubernetes readiness probe."""
        try:
            req = urllib.request.Request(f"{self.endpoint}/api/ready", headers=self._headers(), method="GET")
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return resp.status == 200
        except Exception:
            return False

    def get_metrics(self) -> str:
        """Scrapes real-time Prometheus metrics in OpenMetrics text format."""
        req = urllib.request.Request(f"{self.endpoint}/api/metrics", headers=self._headers("text/plain"), method="GET")
        with urllib.request.urlopen(req, timeout=self.timeout) as resp:
            return resp.read().decode("utf-8")

    def compile(self, source_code: str, compiler: str = "JAVAC") -> Dict[str, Any]:
        """
        Compiles dynamic source code in-memory.
        Returns dictionary containing className, bytecode (base64 and bytes), cached status.
        """
        payload = json.dumps({"sourceCode": source_code, "compiler": compiler}).encode("utf-8")
        req = urllib.request.Request(f"{self.endpoint}/api/compile", data=payload, headers=self._headers(), method="POST")

        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                if "bytecode" in data and data["bytecode"]:
                    data["bytecode_bytes"] = base64.b64decode(data["bytecode"])
                return data
        except urllib.error.HTTPError as e:
            error_body = e.read().decode("utf-8")
            raise CompilationError(f"HTTP {e.code}: {error_body}") from e

    def execute(
        self,
        class_name: str,
        method_name: str,
        args: Optional[List[Any]] = None,
        param_types: Optional[List[str]] = None,
    ) -> Any:
        """
        Executes a method dynamically on the compiled class.
        """
        str_args = [str(a) for a in (args or [])]
        body: Dict[str, Any] = {"className": class_name, "methodName": method_name, "args": str_args}
        if param_types:
            body["paramTypes"] = list(param_types)
        payload = json.dumps(body).encode("utf-8")
        req = urllib.request.Request(f"{self.endpoint}/api/execute", data=payload, headers=self._headers(), method="POST")

        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                return data.get("result")
        except urllib.error.HTTPError as e:
            error_body = e.read().decode("utf-8")
            raise ExecutionError(f"HTTP {e.code}: {error_body}") from e

    def get_bytecode(self, class_name: str) -> bytes:
        """
        Retrieves raw binary bytecode for a class.
        """
        url = f"{self.endpoint}/api/bytecode?class={urllib.parse.quote(class_name)}"
        headers = self._headers("application/octet-stream")
        headers["Accept"] = "application/octet-stream"
        req = urllib.request.Request(url, headers=headers, method="GET")

        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return resp.read()
        except urllib.error.HTTPError as e:
            raise KeyError(f"Class '{class_name}' bytecode not found (HTTP {e.code})") from e
