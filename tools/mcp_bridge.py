#!/usr/bin/env python3
"""Drive the global `claude-media-bridge` MCP server over stdio.

Why this exists: the bridge is registered as a global MCP server in
~/.claude.json, but it is not exposed as a tool in every agent session.
The server is a plain stdio MCP server, so it can be spoken to directly.

Usage:
    python3 tools/mcp_bridge.py list
    python3 tools/mcp_bridge.py call check_media_capabilities '{}'
    python3 tools/mcp_bridge.py call generate_image '{"prompt": "...", "filename": "x"}' [--timeout 300]

Image generation routinely takes well over a minute, so `call` defaults to a
generous timeout; pass `--timeout` for a shorter probe.

Protocol: newline-delimited JSON-RPC 2.0 (MCP stdio transport).
No credential is ever read, printed or written by this script; the server
resolves its own auth from its own environment.
"""
from __future__ import annotations

import json
import subprocess
import sys
import threading
import queue

BRIDGE = "/home/mert/.local/bin/claude-media-bridge"
PROTOCOL_VERSION = "2024-11-05"


class Bridge:
    def __init__(self, command: str = BRIDGE, timeout: float = 120.0) -> None:
        self.proc = subprocess.Popen(
            [command],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            bufsize=1,
        )
        self._id = 0
        self._timeout = timeout
        self._stderr: list[str] = []
        threading.Thread(target=self._drain_stderr, daemon=True).start()
        self._send(
            {
                "jsonrpc": "2.0",
                "id": self._next_id(),
                "method": "initialize",
                "params": {
                    "protocolVersion": PROTOCOL_VERSION,
                    "capabilities": {},
                    "clientInfo": {"name": "droidroute-tools", "version": "1.0.0"},
                },
            }
        )
        self._notify("notifications/initialized")

    # -- plumbing -----------------------------------------------------
    def _drain_stderr(self) -> None:
        for line in self.proc.stderr:
            self._stderr.append(line.rstrip())

    def _next_id(self) -> int:
        self._id += 1
        return self._id

    def _send(self, payload: dict) -> None:
        self.proc.stdin.write(json.dumps(payload) + "\n")
        self.proc.stdin.flush()

    def _notify(self, method: str, params: dict | None = None) -> None:
        msg = {"jsonrpc": "2.0", "method": method}
        if params is not None:
            msg["params"] = params
        self._send(msg)

    def _read(self, want_id: int) -> dict:
        box: "queue.Queue[str]" = queue.Queue()

        def reader() -> None:
            while True:
                line = self.proc.stdout.readline()
                if not line:
                    box.put(None)
                    return
                box.put(line)

        threading.Thread(target=reader, daemon=True).start()
        while True:
            try:
                line = box.get(timeout=self._timeout)
            except queue.Empty:
                raise TimeoutError(
                    f"no response within {self._timeout}s; stderr tail: {self.stderr_tail()}"
                )
            if line is None:
                raise RuntimeError(f"bridge closed stdout; stderr: {self.stderr_tail()}")
            line = line.strip()
            if not line:
                continue
            try:
                msg = json.loads(line)
            except json.JSONDecodeError:
                continue
            if msg.get("id") == want_id:
                return msg

    def request(self, method: str, params: dict | None = None) -> dict:
        want = self._next_id()
        self._send(
            {"jsonrpc": "2.0", "id": want, "method": method, "params": params or {}}
        )
        return self._read(want)

    def stderr_tail(self, n: int = 15) -> str:
        return "\n".join(self._stderr[-n:]) or "(empty)"

    # -- public -------------------------------------------------------
    def tools(self) -> list[dict]:
        return self.request("tools/list").get("result", {}).get("tools", [])

    def call(self, name: str, args: dict) -> dict:
        return self.request("tools/call", {"name": name, "arguments": args})

    def close(self) -> None:
        try:
            self.proc.stdin.close()
        except Exception:
            pass
        self.proc.terminate()


def main() -> int:
    argv = sys.argv[1:]
    if not argv:
        print(__doc__)
        return 2
    cmd = argv[0]
    rest = argv[1:]
    timeout = 300.0
    if "--timeout" in rest:
        i = rest.index("--timeout")
        timeout = float(rest[i + 1])
        del rest[i : i + 2]
    b = Bridge(timeout=timeout)
    try:
        if cmd == "list":
            for t in b.tools():
                props = t.get("inputSchema", {}).get("properties", {})
                print(f"- {t['name']}({', '.join(sorted(props))})")
                desc = (t.get("description") or "").strip().splitlines()
                if desc:
                    print(f"    {desc[0][:150]}")
        elif cmd == "call":
            name = rest[0]
            args = json.loads(rest[1]) if len(rest) > 1 else {}
            res = b.call(name, args)
            if res.get("error"):
                print("ERROR:", json.dumps(res["error"], indent=2)[:2000])
                print("stderr:", b.stderr_tail(), file=sys.stderr)
                return 1
            for c in res.get("result", {}).get("content", []):
                print(c.get("text", json.dumps(c)[:400]))
            if res.get("result", {}).get("isError"):
                print("(tool reported isError)", file=sys.stderr)
                return 1
        else:
            print(f"unknown command: {cmd}", file=sys.stderr)
            return 2
    finally:
        b.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
