#!/usr/bin/env python3
"""Small stdio MCP server for SQLite, with no third-party dependencies."""
import argparse
import json
import os
import sqlite3
import sys
import urllib.parse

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


def tool_specs():
    text = {"type": "object", "properties": {"query": {"type": "string"}}, "required": ["query"]}
    ro = annotations(read_only=True, idempotent=True)
    return [
        {"name": "read_query", "description": "执行 SELECT 查询", "inputSchema": text, "annotations": ro},
        {"name": "write_query", "description": "执行 INSERT、UPDATE、DELETE 或 CREATE 语句", "inputSchema": text, "annotations": annotations(destructive=True)},
        {"name": "list_tables", "description": "列出 SQLite 数据库中的表", "inputSchema": {"type": "object", "properties": {}}, "annotations": ro},
        {"name": "describe_table", "description": "查看指定数据表结构", "inputSchema": {"type": "object", "properties": {"table_name": {"type": "string"}}, "required": ["table_name"]}, "annotations": ro},
    ]


def _open_ro(db_path):
    """Open the database in true read-only mode (mode=ro).

    The SQL-prefix gate was not enough: `WITH x AS (...) DELETE ...` starts
    with WITH and executed a real delete; `PRAGMA writable_schema=ON` flips a
    connection-level switch. mode=ro makes SQLite itself refuse any write.
    """
    uri = "file:" + urllib.parse.quote(os.path.abspath(db_path)) + "?mode=ro"
    db = sqlite3.connect(uri, uri=True)
    db.row_factory = sqlite3.Row
    return db


def call_tool(db_path, name, args):
    if name == "read_query":
        query = str(args.get("query", "")).strip()
        if not query.lower().startswith(("select", "with", "pragma", "explain")):
            raise ValueError("read_query 只允许 SELECT/WITH/PRAGMA/EXPLAIN")
        if "\x00" in query:
            raise ValueError("query 含非法空字符")
        db = _open_ro(db_path)
        try:
            rows = [dict(row) for row in db.execute(query)]
        finally:
            db.close()
        return json.dumps(rows, ensure_ascii=False)
    with sqlite3.connect(db_path) as db:
        db.row_factory = sqlite3.Row
        if name == "write_query":
            query = str(args.get("query", "")).strip()
            if not query or query.lower().startswith(("select", "pragma")):
                raise ValueError("write_query 需要写入或 DDL 语句")
            cursor = db.execute(query)
            db.commit()
            return json.dumps({"affected_rows": cursor.rowcount}, ensure_ascii=False)
        if name == "list_tables":
            rows = db.execute("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").fetchall()
            return json.dumps([row[0] for row in rows], ensure_ascii=False)
        if name == "describe_table":
            table = str(args.get("table_name", "")).strip()
            if not table or any(ch not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_" for ch in table):
                raise ValueError("table_name 无效")
            rows = db.execute("PRAGMA table_info(\"" + table + "\")").fetchall()
            return json.dumps([dict(row) for row in rows], ensure_ascii=False)
        raise ValueError("未知工具: " + name)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--db-path", required=True)
    args = parser.parse_args()
    for line in sys.stdin:
        req, failure = parse_line(line)
        if req is None and failure is None:
            continue
        if failure is not None:
            sys.stdout.write(encode(failure))
            sys.stdout.flush()
            continue
        method = req.get("method")
        req_id = req.get("id")
        if not has_id(req):
            # JSON-RPC notification (incl. notifications/initialized): never reply.
            continue
        try:
            params = req.get("params") or {}
            if method == "initialize":
                result = {
                    "protocolVersion": negotiate_protocol(params.get("protocolVersion")),
                    "capabilities": {"tools": {}},
                    "serverInfo": {"name": "minis-sqlite", "version": "1.0.0"},
                }
                out = ok_result(req_id, result)
            elif method == "ping":
                out = ok_result(req_id, {})
            elif method == "tools/list":
                out = ok_result(req_id, {"tools": tool_specs()})
            elif method == "tools/call":
                try:
                    text = call_tool(args.db_path, str(params.get("name", "")), params.get("arguments") or {})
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
