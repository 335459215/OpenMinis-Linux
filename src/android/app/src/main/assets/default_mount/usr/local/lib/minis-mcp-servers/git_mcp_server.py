#!/usr/bin/env python3
"""Dependency-free Git MCP server for the Minis Ultra sandbox."""
import argparse
import json
import os
import subprocess
import sys

from minis_mcp_common import (
    METHOD_NOT_FOUND,
    annotations,
    encode,
    error,
    has_id,
    negotiate_protocol,
    parse_line,
    result as ok_result,
)


def is_git_repo(path):
    return os.path.isdir(os.path.join(path, ".git")) or os.path.isfile(os.path.join(path, ".git"))


def resolve_repository(path):
    """Resolve a usable git work tree from --repository.

    Prefer the given path when it already is a repo; otherwise walk parents,
    then scan one level of children under /var/minis/workspace for the common
    'workspace/<project>' layout.
    """
    start = os.path.abspath(path or "/var/minis/workspace")
    if is_git_repo(start):
        return start
    current = start
    while True:
        parent = os.path.dirname(current)
        if parent == current:
            break
        if is_git_repo(parent):
            return parent
        current = parent
    if os.path.isdir(start):
        try:
            for name in sorted(os.listdir(start)):
                child = os.path.join(start, name)
                if os.path.isdir(child) and is_git_repo(child):
                    return child
        except OSError:
            pass
    return start


def run(repo, command):
    proc = subprocess.run(["git", "-C", repo] + command, capture_output=True, text=True, timeout=30)
    output = (proc.stdout or "") + (proc.stderr or "")
    if proc.returncode != 0:
        raise RuntimeError(output.strip() or "git 命令失败")
    return output.strip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repository", default="/var/minis/workspace")
    args = parser.parse_args()
    repository = resolve_repository(args.repository)
    ro = annotations(read_only=True, idempotent=True)
    tools = [
        {"name": "git_status", "description": "获取工作区状态", "inputSchema": {"type": "object", "properties": {}}, "annotations": ro},
        {"name": "git_log", "description": "获取提交历史", "inputSchema": {"type": "object", "properties": {"limit": {"type": "integer"}}}, "annotations": ro},
        {"name": "git_diff", "description": "获取工作区差异", "inputSchema": {"type": "object", "properties": {"target": {"type": "string"}}}, "annotations": ro},
    ]
    for line in sys.stdin:
        req, failure = parse_line(line)
        if req is None and failure is None:
            continue
        if failure is not None:
            sys.stdout.write(encode(failure))
            sys.stdout.flush()
            continue
        method, req_id = req.get("method"), req.get("id")
        if not has_id(req):
            # JSON-RPC notification (incl. notifications/initialized): never reply.
            continue
        try:
            params = req.get("params") or {}
            if method == "initialize":
                out = ok_result(req_id, {"protocolVersion": negotiate_protocol(params.get("protocolVersion")), "capabilities": {"tools": {}}, "serverInfo": {"name": "minis-git", "version": "1.0.0"}})
            elif method == "ping":
                out = ok_result(req_id, {})
            elif method == "tools/list":
                out = ok_result(req_id, {"tools": tools})
            elif method == "tools/call":
                try:
                    name, tool_args = params.get("name"), params.get("arguments") or {}
                    if name == "git_status": text = run(repository, ["status", "--short", "--branch"])
                    elif name == "git_log": text = run(repository, ["log", "--oneline", "-n", str(max(1, min(int(tool_args.get("limit", 20)), 200)))])
                    elif name == "git_diff":
                        target = str(tool_args.get("target") or "")
                        if target.startswith("-") or "\x00" in target:
                            raise ValueError("target 不能以 - 开头")
                        text = run(repository, ["diff", "--", target] if target else ["diff"])
                    else: raise ValueError("未知工具: " + str(name))
                    result = {"content": [{"type": "text", "text": text}], "isError": False}
                except Exception as exc:
                    result = {"content": [{"type": "text", "text": str(exc)}], "isError": True}
                out = ok_result(req_id, result)
            else:
                out = error(req_id, METHOD_NOT_FOUND, "Method not found: " + str(method))
            sys.stdout.write(encode(out))
            sys.stdout.flush()
        except Exception as exc:
            sys.stdout.write(encode(error(req_id, -32603, str(exc))))
            sys.stdout.flush()


if __name__ == "__main__":
    main()
