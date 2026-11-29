#!/usr/bin/env python3
"""Local authenticated MCP server for OpenPhoneUse Advanced on Termux.

Implements the Streamable HTTP POST subset used by the Android client: initialize,
notifications/initialized, tools/list, tools/call and ping. It binds to loopback by
default and requires a bearer token stored with mode 0600.
"""
import argparse
import json
import os
import re
import secrets
import shlex
import subprocess
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

PROTOCOL = "2025-06-18"
SERVER_NAME = "openphoneuse-termux"
SERVER_VERSION = "1.0.0"
MAX_OUTPUT = 24000
MAX_READ = 200000


def clipped(text, limit=MAX_OUTPUT):
    if len(text) <= limit:
        return text
    return text[:limit] + f"\n… truncated {len(text) - limit} characters"


def root_path(root, value):
    p = Path(value or ".").expanduser()
    if not p.is_absolute():
        p = root / p
    p = p.resolve()
    root = root.resolve()
    if p != root and root not in p.parents:
        raise ValueError(f"path is outside the allowed root: {value}")
    return p


def run_command(args):
    cmd = args.get("command", "")
    if not cmd.strip():
        raise ValueError("command is empty")
    timeout = max(1, min(int(args.get("timeout_seconds", 120)), 21600))
    cwd = args.get("cwd") or str(Path.home())
    stdin = args.get("stdin")
    shell = "/data/data/com.termux/files/usr/bin/sh"
    if not Path(shell).exists():
        shell = "/bin/sh"
    started = time.time()
    try:
        proc = subprocess.run(
            [shell, "-lc", cmd], input=stdin, text=True, capture_output=True,
            cwd=cwd, timeout=timeout,
        )
        out = {
            "exit_code": proc.returncode,
            "stdout": clipped(proc.stdout),
            "stderr": clipped(proc.stderr),
            "elapsed_seconds": round(time.time() - started, 3),
        }
    except subprocess.TimeoutExpired as e:
        out = {
            "exit_code": None,
            "stdout": clipped((e.stdout or "") if isinstance(e.stdout, str) else ""),
            "stderr": clipped((e.stderr or "") if isinstance(e.stderr, str) else ""),
            "timed_out": True,
            "elapsed_seconds": round(time.time() - started, 3),
        }
    return json.dumps(out, ensure_ascii=False, indent=2)


def read_file(root, args):
    p = root_path(root, args.get("path", ""))
    offset = max(0, int(args.get("offset", 0)))
    max_lines = max(1, min(int(args.get("max_lines", 300)), 1000))
    data = p.read_bytes()[:MAX_READ * 4]
    text = data.decode("utf-8", errors="replace")
    lines = text.splitlines()
    page = lines[offset:offset + max_lines]
    body = "\n".join(f"{offset + i + 1}: {line}" for i, line in enumerate(page))
    if offset + len(page) < len(lines):
        body += f"\n… {len(lines) - offset - len(page)} more lines, next offset={offset + len(page)}"
    return body or "(empty)"


def write_file(root, args):
    p = root_path(root, args.get("path", ""))
    content = args.get("content")
    if content is None:
        raise ValueError("content required")
    p.parent.mkdir(parents=True, exist_ok=True)
    if p.exists() and args.get("backup", True):
        backup = p.with_name(p.name + ".bak")
        flags = os.O_WRONLY | os.O_CREAT | os.O_TRUNC
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        fd = os.open(backup, flags, 0o600)
        with os.fdopen(fd, "wb") as out:
            out.write(p.read_bytes())
    if args.get("append", False):
        with p.open("a", encoding="utf-8") as f:
            f.write(content)
    else:
        p.write_text(content, encoding="utf-8")
    return f"wrote {p} ({len(content)} chars)"


def list_dir(root, args):
    p = root_path(root, args.get("path", ""))
    limit = max(1, min(int(args.get("limit", 200)), 1000))
    rows = []
    for child in sorted(p.iterdir(), key=lambda x: (not x.is_dir(), x.name.lower()))[:limit]:
        kind = "d" if child.is_dir() else "f"
        size = "" if child.is_dir() else f" {child.stat().st_size}"
        rows.append(f"{kind} {child.name}{size}")
    return "\n".join(rows) or "(empty)"


def search_content(root, args):
    query = args.get("query", "")
    if not query:
        raise ValueError("query is empty")
    base = root_path(root, args.get("under", ""))
    regex = bool(args.get("regex", False))
    include = args.get("include", "*")
    max_results = max(1, min(int(args.get("max_results", 60)), 300))
    pattern = re.compile(query) if regex else None
    import fnmatch
    hits = []
    skipped = {".git", "build", "node_modules", "__pycache__", ".gradle"}
    for p in base.rglob("*"):
        if len(hits) >= max_results:
            break
        if any(part in skipped for part in p.parts) or p.is_symlink() or not p.is_file() or p.stat().st_size > 2_000_000:
            continue
        try:
            resolved = p.resolve()
        except Exception:
            continue
        if resolved != root and root not in resolved.parents:
            continue
        if not fnmatch.fnmatch(p.name, include):
            continue
        try:
            lines = p.read_text(encoding="utf-8", errors="replace").splitlines()
        except Exception:
            continue
        for n, line in enumerate(lines, 1):
            matched = bool(pattern.search(line)) if regex else query.lower() in line.lower()
            if matched:
                hits.append(f"{p.relative_to(root)}:{n}: {line}")
                if len(hits) >= max_results:
                    break
    return "\n".join(hits) or "no matches"


def git_tool(root, args):
    action = args.get("action", "status")
    repo = root_path(root, args.get("path", ""))
    if action == "status":
        cmd = "git status --short --branch"
    elif action == "diff":
        cmd = "git diff --stat && git diff -- ."
    elif action == "log":
        cmd = "git log --oneline -20"
    elif action == "commit":
        message = args.get("message", "").strip()
        if not message:
            raise ValueError("message required for commit")
        cmd = "git add -A && git commit -m " + shlex.quote(message)
    else:
        raise ValueError("action must be status, diff, log or commit")
    return run_command({"command": cmd, "cwd": str(repo), "timeout_seconds": args.get("timeout_seconds", 120)})


def project_info(root, args):
    p = root_path(root, args.get("path", ""))
    files = [x for x in p.rglob("*") if x.is_file() and not any(part in {".git", "build", "node_modules", "__pycache__"} for part in x.parts)]
    exts = {}
    for f in files[:20000]:
        exts[f.suffix.lower() or "(none)"] = exts.get(f.suffix.lower() or "(none)", 0) + 1
    top = sorted(exts.items(), key=lambda kv: kv[1], reverse=True)[:15]
    manifests = [str(x.relative_to(root)) for x in files if x.name in {"package.json", "requirements.txt", "pyproject.toml", "build.gradle", "build.gradle.kts", "Cargo.toml", "pom.xml", "manifest.json"}]
    return json.dumps({
        "path": str(p), "files": len(files), "extensions": top, "dependency_files": manifests,
    }, ensure_ascii=False, indent=2)


TOOLS = [
    {
        "name": "termux_exec",
        "description": "Execute a shell command in Termux and return real stdout, stderr, exit code and elapsed time.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "command": {"type": "string", "description": "Shell command."},
                "cwd": {"type": "string", "description": "Working directory."},
                "stdin": {"type": "string", "description": "Optional stdin."},
                "timeout_seconds": {"type": "integer", "description": "Timeout, 1-21600; default 120."},
            },
            "required": ["command"],
        },
        "annotations": {"destructiveHint": True},
    },
    {
        "name": "read_file",
        "description": "Read a UTF-8 text file with line numbers under the configured root.",
        "inputSchema": {"type": "object", "properties": {"path": {"type": "string"}, "offset": {"type": "integer"}, "max_lines": {"type": "integer"}}, "required": ["path"]},
        "annotations": {"readOnlyHint": True},
    },
    {
        "name": "write_file",
        "description": "Create, overwrite or append a UTF-8 text file under the configured root, with optional .bak backup.",
        "inputSchema": {"type": "object", "properties": {"path": {"type": "string"}, "content": {"type": "string"}, "append": {"type": "boolean"}, "backup": {"type": "boolean"}}, "required": ["path", "content"]},
        "annotations": {"destructiveHint": True},
    },
    {
        "name": "list_dir",
        "description": "List a directory under the configured root.",
        "inputSchema": {"type": "object", "properties": {"path": {"type": "string"}, "limit": {"type": "integer"}}, "required": ["path"]},
        "annotations": {"readOnlyHint": True},
    },
    {
        "name": "search_content",
        "description": "Recursively search file contents by plain text or regex under the configured root.",
        "inputSchema": {"type": "object", "properties": {"query": {"type": "string"}, "under": {"type": "string"}, "regex": {"type": "boolean"}, "include": {"type": "string"}, "max_results": {"type": "integer"}}, "required": ["query"]},
        "annotations": {"readOnlyHint": True},
    },
    {
        "name": "git",
        "description": "Run safe common git operations in a repository: status, diff, log, or commit all changes with a message.",
        "inputSchema": {"type": "object", "properties": {"path": {"type": "string"}, "action": {"type": "string", "enum": ["status", "diff", "log", "commit"]}, "message": {"type": "string"}}, "required": ["path", "action"]},
        "annotations": {"destructiveHint": True},
    },
    {
        "name": "project_info",
        "description": "Analyze a project directory: file count, extensions and dependency manifests.",
        "inputSchema": {"type": "object", "properties": {"path": {"type": "string"}}, "required": ["path"]},
        "annotations": {"readOnlyHint": True},
    },
]


class Server(ThreadingHTTPServer):
    def __init__(self, address, handler, token, root):
        super().__init__(address, handler)
        self.token = token
        self.root = root.resolve()


class Handler(BaseHTTPRequestHandler):
    server_version = "OpenPhoneUseTermuxMCP/1.0"

    def log_message(self, fmt, *args):
        print(f"[{time.strftime('%H:%M:%S')}] " + fmt % args, file=sys.stderr)

    def authorized(self):
        return self.headers.get("Authorization", "") == "Bearer " + self.server.token

    def send_json(self, obj, status=200):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path in {"/", "/health"}:
            self.send_json({"ok": True, "server": SERVER_NAME, "version": SERVER_VERSION})
        else:
            self.send_error(404)

    def do_POST(self):
        if self.path not in {"/", "/mcp"}:
            self.send_error(404)
            return
        if not self.authorized():
            self.send_json({"jsonrpc": "2.0", "error": {"code": -32001, "message": "unauthorized"}}, 401)
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            msg = json.loads(self.rfile.read(length).decode("utf-8"))
        except Exception as e:
            self.send_json({"jsonrpc": "2.0", "error": {"code": -32700, "message": str(e)}}, 400)
            return
        method = msg.get("method")
        rpc_id = msg.get("id")
        if method == "notifications/initialized":
            self.send_response(202)
            self.end_headers()
            return
        if method == "initialize":
            result = {
                "protocolVersion": PROTOCOL,
                "capabilities": {"tools": {}},
                "serverInfo": {"name": SERVER_NAME, "version": SERVER_VERSION},
            }
        elif method == "ping":
            result = {}
        elif method == "tools/list":
            result = {"tools": TOOLS}
        elif method == "tools/call":
            result = self.call_tool(msg.get("params") or {})
        else:
            self.send_json({"jsonrpc": "2.0", "id": rpc_id, "error": {"code": -32601, "message": "method not found"}})
            return
        self.send_json({"jsonrpc": "2.0", "id": rpc_id, "result": result})

    def call_tool(self, params):
        name = params.get("name")
        args = params.get("arguments") or {}
        try:
            if name == "termux_exec":
                text = run_command(args)
            elif name == "read_file":
                text = read_file(self.server.root, args)
            elif name == "write_file":
                text = write_file(self.server.root, args)
            elif name == "list_dir":
                text = list_dir(self.server.root, args)
            elif name == "search_content":
                text = search_content(self.server.root, args)
            elif name == "git":
                text = git_tool(self.server.root, args)
            elif name == "project_info":
                text = project_info(self.server.root, args)
            else:
                raise ValueError("unknown tool " + str(name))
            return {"content": [{"type": "text", "text": text}], "isError": False}
        except Exception as e:
            return {"content": [{"type": "text", "text": "ERROR: " + str(e)}], "isError": True}


def token_file():
    return Path.home() / ".openphoneuse-mcp-token"


def load_or_create_token():
    path = token_file()
    if path.exists():
        token = path.read_text().strip()
        if token:
            return token
    token = secrets.token_urlsafe(32)
    path.write_text(token + "\n")
    os.chmod(path, 0o600)
    return token


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--root", default="/storage/emulated/0" if Path("/storage/emulated/0").exists() else str(Path.home()))
    parser.add_argument("--print-token", action="store_true")
    args = parser.parse_args()
    token = load_or_create_token()
    root = Path(args.root).expanduser().resolve()
    server = Server((args.host, args.port), Handler, token, root)
    print(f"OpenPhoneUse Termux MCP listening on http://{args.host}:{args.port}/mcp")
    print(f"root: {root}")
    print("token is stored in ~/.openphoneuse-mcp-token (mode 0600)")
    if args.print_token:
        print(token)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
