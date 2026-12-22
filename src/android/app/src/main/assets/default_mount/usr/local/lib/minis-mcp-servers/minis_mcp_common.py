#!/usr/bin/env python3
"""Zero-dependency shared helpers for Minis built-in MCP stdio servers.

Keeps JSON-RPC framing, MCP protocol-version negotiation and tool annotation
hints consistent across the five bundled stdio servers. Python 3 stdlib only.
"""

import json

SUPPORTED_PROTOCOL_VERSIONS = ("2025-06-18", "2025-03-26", "2024-11-05")
DEFAULT_PROTOCOL_VERSION = SUPPORTED_PROTOCOL_VERSIONS[0]

# JSON-RPC 2.0 / MCP error codes
PARSE_ERROR = -32700
INVALID_REQUEST = -32600
METHOD_NOT_FOUND = -32601
INVALID_PARAMS = -32602
INTERNAL_ERROR = -32603


def negotiate_protocol(client_version):
    """Pick a supported protocol version for the client's initialize request.

    Returns the client's version when we support it, otherwise the newest
    version this server understands (MCP 2025-06-18).
    """
    if isinstance(client_version, str) and client_version in SUPPORTED_PROTOCOL_VERSIONS:
        return client_version
    return DEFAULT_PROTOCOL_VERSION


def result(id, result):
    """Build a JSON-RPC 2.0 success response for request ``id``."""
    return {"jsonrpc": "2.0", "id": id, "result": result}


def error(id, code, message, data=None):
    """Build a JSON-RPC 2.0 error response for request ``id``."""
    body = {"code": code, "message": message}
    if data is not None:
        body["data"] = data
    return {"jsonrpc": "2.0", "id": id, "error": body}


def annotations(read_only=False, destructive=False, idempotent=False, open_world=False):
    """Return MCP 2025-06-18 tool annotations hints for a tool definition."""
    return {
        "readOnlyHint": bool(read_only),
        "destructiveHint": bool(destructive),
        "idempotentHint": bool(idempotent),
        "openWorldHint": bool(open_world),
    }


def parse_line(line):
    """Parse one stdio NDJSON line into a request dict.

    Returns ``(request, None)`` on success, ``(None, response)`` when the line
    must be answered with a JSON-RPC error (parse error / invalid request), and
    ``(None, None)`` for blank lines that should be ignored.
    """
    text = (line or "").strip()
    if not text:
        return None, None
    try:
        req = json.loads(text)
    except ValueError:
        return None, error(None, PARSE_ERROR, "Parse error")
    if not isinstance(req, dict):
        return None, error(None, INVALID_REQUEST, "Invalid Request")
    return req, None


def has_id(req):
    """True when ``req`` is a JSON-RPC request (has an ``id`` field).

    Requests without an ``id`` field are notifications (e.g.
    ``notifications/initialized``) and must never receive a response.
    """
    return isinstance(req, dict) and "id" in req


def encode(response):
    """Serialize a response as one NDJSON line (with trailing newline)."""
    return json.dumps(response, ensure_ascii=False) + "\n"
