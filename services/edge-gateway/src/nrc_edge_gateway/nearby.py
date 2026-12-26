"""Shares robots with NRC apps on the same network, without an NRC server.

It answers the apps' search over UDP and serves the read-only part of the Platform API that they need to watch
a robot. Every request needs the pairing code. Apps from version 1.3.0 encrypt the connection. Older apps and simple
senders such as microcontrollers can still use plain http, which others on the same network could read.
"""

from __future__ import annotations

import base64
import hashlib
import json
import logging
import os
import re
import secrets
import select
import socket
import struct
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import unquote

from .black_box import BlackBox
from .identity import Identity, proof
from .ros2_live import envelope_for

LOG = logging.getLogger("nrc-edge")

PORT = 8791
PROBE = b"NRC?1"
MAX_BODY_BYTES = 1_000_000
MAX_ROBOTS = 32
ROBOT_ID = re.compile(r"[A-Za-z0-9._-]{1,128}")
# Without characters that are easy to confuse, such as 0 and O. Eight of them cannot be guessed over a network.
CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
CODE_FILE = Path("~/.nrc-edge-code")
WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


def plain_code(code: str) -> str:
    return code.replace("-", "").upper()


def pairing_code(path: Path = CODE_FILE) -> str:
    """The code stays the same after a restart, so paired apps reconnect by themselves."""
    path = path.expanduser()
    if path.exists():
        code = path.read_text(encoding="ascii").strip()
        if len(plain_code(code)) == 8 and set(plain_code(code)) <= set(CODE_ALPHABET):
            return code
        raise ValueError(f"{path} does not hold a pairing code; delete it to get a new one")
    letters = "".join(secrets.choice(CODE_ALPHABET) for _ in range(8))
    code = f"{letters[:4]}-{letters[4:]}"
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w", encoding="ascii") as file:
        file.write(code)
    return code


class NearbyServer:
    """Holds the newest snapshot of each robot. Also stands in for TelemetryPublisher when `robot_id` is set."""

    def __init__(self, code: str, robot_id: str | None = None, host: str = "", port: int = PORT, black_box: BlackBox | None = None,
                 identity: Identity | None = None) -> None:
        if robot_id is not None and not ROBOT_ID.fullmatch(robot_id):
            raise ValueError("a robot ID uses letters, numbers, dots, dashes and underscores")
        self.code = plain_code(code)
        self._robot_id = robot_id
        self.black_box = black_box
        self.identity = identity
        self._claim = {"cert": identity.fingerprint, "proof": proof(self.code, identity.fingerprint)} if identity else {}
        self._changed = threading.Condition()
        self._robots: dict[str, tuple[int, dict[str, Any]]] = {}
        self._http = _HttpServer((host, port), _Handler)
        self._http.nearby = self
        self.port = self._http.server_address[1]
        self._search = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            self._search.bind((host, self.port))
        except OSError:
            self._search.close()
            self._http.server_close()
            raise
        for work in (self._http.serve_forever, self._answer_searches):
            threading.Thread(target=work, daemon=True).start()

    def publish(self, payload: dict[str, Any]) -> None:
        assert self._robot_id is not None
        self.accept(envelope_for(self._robot_id, payload))

    def accept(self, envelope: dict[str, Any]) -> None:
        with self._changed:
            if envelope["robotId"] not in self._robots and len(self._robots) >= MAX_ROBOTS:
                raise ValueError(f"at most {MAX_ROBOTS} robots can share one connection")
            self._robots[envelope["robotId"]] = (time.time_ns() // 1_000_000, envelope)
            self._changed.notify_all()

    def robots(self) -> list[dict[str, Any]]:
        with self._changed:
            known = list(self._robots.values())
        return [
            {
                "robotId": envelope["robotId"],
                "lastSequence": envelope["sequence"],
                "lastReceivedAtUnixMs": received,
                "batteryPercent": envelope["payload"].get("batteryPercent"),
                "emergencyStop": envelope["payload"].get("emergencyStop"),
            }
            for received, envelope in known
        ]

    def next_after(self, robot_id: str, last: dict[str, Any] | None, timeout: float) -> dict[str, Any] | None:
        """Waits for a snapshot other than `last`. Returns None when none arrives in time."""
        def newest() -> dict[str, Any] | None:
            envelope = self._robots.get(robot_id, (0, None))[1]
            return None if envelope is last else envelope

        with self._changed:
            return self._changed.wait_for(newest, timeout) or None

    def close(self) -> None:
        self._http.shutdown()
        self._http.server_close()
        self._search.close()

    def _answer_searches(self) -> None:
        while True:
            try:
                question, sender = self._search.recvfrom(64)
                if question != PROBE:
                    continue
                names = {robot["robotId"] for robot in self.robots()} | ({self._robot_id} if self._robot_id else set())
                answer = {"nrc": 1, "name": socket.gethostname(), "port": self.port, "robots": sorted(names)} | self._claim
                self._search.sendto(json.dumps(answer).encode(), sender)
            except ConnectionResetError:
                continue  # Windows reports an app that stopped listening this way.
            except OSError as failure:
                if self._search.fileno() == -1:
                    return
                LOG.warning("could not answer an app's search: %s", failure)
                time.sleep(1)


class _HttpServer(ThreadingHTTPServer):
    daemon_threads = True
    nearby: NearbyServer

    def finish_request(self, request: Any, client_address: Any) -> None:
        # Runs in the connection's own thread, so a silent visitor holds up nobody else.
        request.settimeout(_Handler.timeout)
        identity = self.nearby.identity
        # 0x16 starts every TLS connection and no http request, so one port can serve both.
        if identity is None or request.recv(1, socket.MSG_PEEK) != b"\x16":
            return super().finish_request(request, client_address)
        with identity.context.wrap_socket(request, server_side=True) as encrypted:
            super().finish_request(encrypted, client_address)

    def handle_error(self, request: Any, client_address: Any) -> None:
        LOG.debug("connection from %s ended", client_address, exc_info=True)


class _Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 20
    server: _HttpServer

    def log_message(self, *_: Any) -> None:
        pass

    def do_GET(self) -> None:
        if not self._allowed():
            return
        stream = re.fullmatch(r"/api/v1/robots/([^/]+)/stream", self.path)
        if self.path == "/api/v1/robots":
            self._answer(200, self.server.nearby.robots())
        elif stream and self.headers.get("Sec-WebSocket-Key"):
            self._stream(unquote(stream[1]))
        elif self.path == "/api/v1/black-box":
            box = self.server.nearby.black_box
            self._answer(200, box.recordings() if box else [])
        elif self.path.startswith("/api/v1/black-box/"):
            box = self.server.nearby.black_box
            recording = box.read(self.path.rsplit("/", 1)[1]) if box else None
            if recording is None:
                self._refuse(404, "not_found", "The robot no longer has this recording.")
            else:
                self._send(200, "application/x-ndjson", recording)
        else:
            self._refuse(404, "not_found", "A robot on this network offers live data only. Connect a server for the rest.")

    def do_POST(self) -> None:
        if not self._allowed():
            return
        target = re.fullmatch(r"/api/v1/robots/([^/]+)/telemetry", self.path)
        length = self.headers.get("Content-Length", "")
        if target is None or not length.isdigit() or int(length) > MAX_BODY_BYTES:
            return self._refuse(404 if target is None else 413, "not_accepted", "Send one telemetry snapshot of up to 1 MB.")
        try:
            envelope = json.loads(self.rfile.read(int(length)))
            robot_id = unquote(target[1])
            valid = (
                ROBOT_ID.fullmatch(robot_id)
                and envelope["robotId"] == robot_id
                and isinstance(envelope["sequence"], int)
                and isinstance(envelope["payload"], dict)
            )
            if not valid:
                raise ValueError("the robot ID, sequence or payload is not usable")
            self.server.nearby.accept(envelope)
            if self.server.nearby.black_box:
                self.server.nearby.black_box.add(robot_id, envelope["payload"])
        except (ValueError, KeyError, TypeError) as failure:
            return self._refuse(400, "invalid_telemetry", f"Telemetry rejected: {failure}", keep=True)
        self._answer(202, {"accepted": True})

    def _allowed(self) -> bool:
        offered = self.headers.get("Authorization", "").removeprefix("Bearer ")
        if not offered:
            offered = self.headers.get("Sec-WebSocket-Protocol", "").removeprefix("nrc.token.")
        # NRC apps send no Origin. A web page does, and none may reach a robot through its visitor's browser.
        if self.headers.get("Origin") is not None:
            self._refuse(403, "forbidden_origin", "Web pages cannot use this connection.")
        elif not secrets.compare_digest(plain_code(offered).encode(), self.server.nearby.code.encode()):
            self._refuse(401, "unauthorized", "The pairing code is not right.")
        else:
            return True
        return False

    def _refuse(self, status: int, code: str, message: str, keep: bool = False) -> None:
        # The body of a refused request was not read, so this connection cannot be used again.
        self.close_connection = not keep
        self._answer(status, {"code": code, "message": message})

    def _answer(self, status: int, content: Any) -> None:
        self._send(status, "application/json", json.dumps(content).encode())

    def _send(self, status: int, kind: str, body: bytes) -> None:
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        if self.close_connection:
            self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def _stream(self, robot_id: str) -> None:
        self.close_connection = True
        key = self.headers["Sec-WebSocket-Key"] + WEBSOCKET_GUID
        self.send_response(101)
        self.send_header("Upgrade", "websocket")
        self.send_header("Connection", "Upgrade")
        self.send_header("Sec-WebSocket-Accept", base64.b64encode(hashlib.sha1(key.encode()).digest()).decode())
        if offered := self.headers.get("Sec-WebSocket-Protocol"):
            self.send_header("Sec-WebSocket-Protocol", offered)
        self.end_headers()
        last = None
        quiet_since = time.monotonic()
        while True:
            # The app has nothing to say except goodbye.
            if select.select([self.connection], [], [], 0)[0]:
                heard = self.connection.recv(4096)
                if not heard or heard[0] & 0x0F == 0x8:
                    self._frame(0x8, b"\x03\xe8")
                    return
            envelope = self.server.nearby.next_after(robot_id, last, timeout=1.0)
            if envelope is not None:
                last = envelope
                self._frame(0x1, json.dumps(envelope, separators=(",", ":")).encode())
                quiet_since = time.monotonic()
            elif time.monotonic() - quiet_since > 10:
                self._frame(0x9, b"")  # Finds out whether the app is still there.
                quiet_since = time.monotonic()

    def _frame(self, kind: int, data: bytes) -> None:
        size = len(data)
        if size < 126:
            header = struct.pack("!BB", 0x80 | kind, size)
        elif size < 65_536:
            header = struct.pack("!BBH", 0x80 | kind, 126, size)
        else:
            header = struct.pack("!BBQ", 0x80 | kind, 127, size)
        self.wfile.write(header + data)
