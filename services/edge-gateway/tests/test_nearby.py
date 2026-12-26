from __future__ import annotations

import base64
import http.client
import json
import os
import socket
import ssl
import tempfile
import unittest
from pathlib import Path

from nrc_edge_gateway.black_box import BlackBox
from nrc_edge_gateway.identity import load_identity, pairing_link, proof
from nrc_edge_gateway.nearby import PROBE, NearbyServer, pairing_code
from nrc_edge_gateway.ros2_live import TelemetryPublisher

CODE = "ABCD-2345"
PROOF = "a7d3360480944f34a8c711d89dbc0b0ebd2755493bf0a1380ecf58a283337775"


def snapshot(sequence: int) -> dict:
    return {"sequence": sequence, "timestampMs": 1_000 + sequence, "batteryPercent": 80}


class NearbyTests(unittest.TestCase):
    def setUp(self) -> None:
        self.server = NearbyServer(CODE, "rover-01", "127.0.0.1", 0)
        self.addCleanup(self.server.close)

    def request(self, method: str, path: str, body: bytes | None = None, **headers: str) -> tuple[int, object]:
        connection = http.client.HTTPConnection("127.0.0.1", self.server.port, timeout=5)
        self.addCleanup(connection.close)
        connection.request(method, "/api/v1" + path, body, {"Authorization": f"Bearer {CODE}"} | headers)
        response = connection.getresponse()
        return response.status, json.loads(response.read())

    def test_the_app_can_list_and_copy_black_box_recordings(self) -> None:
        self.assertEqual((200, []), self.request("GET", "/black-box"), "a robot without a black box has none")
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.server.black_box = BlackBox(Path(folder.name))
        body = {"robotId": "arm-01", "sequence": 1, "payload": snapshot(1) | {"emergencyStop": True}}
        self.assertEqual(202, self.request("POST", "/robots/arm-01/telemetry", json.dumps(body).encode())[0])
        status, (header,) = self.request("GET", "/black-box")
        self.assertEqual((200, "arm-01"), (status, header["robotId"]))
        connection = http.client.HTTPConnection("127.0.0.1", self.server.port, timeout=5)
        self.addCleanup(connection.close)
        connection.request("GET", f"/api/v1/black-box/{header['id']}", headers={"Authorization": f"Bearer {CODE}"})
        self.assertEqual(header, json.loads(connection.getresponse().read().splitlines()[0]))
        self.assertEqual(404, self.request("GET", "/black-box/..%2F..%2Fsecret")[0])
        self.assertEqual(401, self.request("GET", "/black-box", Authorization="Bearer AAAA-AAAA")[0])

    def open_stream(self) -> socket.socket:
        client = socket.create_connection(("127.0.0.1", self.server.port), timeout=5)
        self.addCleanup(client.close)
        key = base64.b64encode(os.urandom(16)).decode()
        client.sendall(
            f"GET /api/v1/robots/rover-01/stream HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            f"Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: {key}\r\nSec-WebSocket-Protocol: nrc.token.{CODE}\r\n\r\n".encode()
        )
        header = b""
        while not header.endswith(b"\r\n\r\n"):
            header += client.recv(1)
        self.assertIn(b" 101 ", header)
        return client

    def frame(self, client: socket.socket) -> tuple[int, bytes]:
        file = client.makefile("rb", buffering=0)

        def exactly(count: int) -> bytes:
            data = b""
            while len(data) < count:
                data += file.read(count - len(data))
            return data

        kind, size = exactly(2)
        if size >= 126:
            size = int.from_bytes(exactly(2 if size == 126 else 8), "big")
        return kind & 0x0F, exactly(size)

    def test_an_app_can_search_for_it(self) -> None:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as app:
            app.settimeout(5)
            app.sendto(b"hello", ("127.0.0.1", self.server.port))
            app.sendto(PROBE, ("127.0.0.1", self.server.port))
            answer = json.loads(app.recv(2000))
        self.assertEqual((1, self.server.port, ["rover-01"]), (answer["nrc"], answer["port"], answer["robots"]))
        self.assertNotIn(CODE, json.dumps(answer))

    def test_only_the_pairing_code_opens_it(self) -> None:
        self.assertEqual(200, self.request("GET", "/robots")[0])
        self.assertEqual(200, self.request("GET", "/robots", Authorization="Bearer abcd2345")[0])
        for wrong in ("Bearer ABCD-2346", "Bearer ", ""):
            self.assertEqual(401, self.request("GET", "/robots", Authorization=wrong)[0], wrong)
        self.assertEqual(401, self.request("GET", "/robots/rover-01/stream", Authorization="")[0])
        self.assertEqual(403, self.request("GET", "/robots", Origin="https://evil.example")[0])

    def test_snapshots_arrive_in_order_and_goodbye_is_answered(self) -> None:
        client = self.open_stream()
        for sequence in range(1, 4):
            self.server.publish(snapshot(sequence) | {"note": "x" * 70_000 * (sequence - 1)})
            kind, data = self.frame(client)
            self.assertEqual((1, sequence), (kind, json.loads(data)["payload"]["sequence"]))
        client.sendall(b"\x88\x80\x00\x00\x00\x00")
        self.assertEqual(8, self.frame(client)[0])
        self.assertEqual(80, self.request("GET", "/robots")[1][0]["batteryPercent"])

    def test_a_program_without_ros_can_post(self) -> None:
        publisher = TelemetryPublisher(f"http://127.0.0.1:{self.server.port}", "arm-02", CODE)
        self.addCleanup(publisher.close)
        publisher.publish(snapshot(1))
        publisher.publish(snapshot(2))
        self.assertEqual([("arm-02", 2)], [(r["robotId"], r["lastSequence"]) for r in self.server.robots()])
        for body in (b"no", b"[]", b'{"robotId":"other","sequence":1,"payload":{}}'):
            self.assertEqual(400, self.request("POST", "/robots/arm-02/telemetry", body)[0], body)
        self.assertEqual(413, self.request("POST", "/robots/arm-02/telemetry", None, **{"Content-Length": "2000000"})[0])

    def test_one_port_serves_encrypted_and_plain_connections(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        path = Path(folder.name) / "identity.pem"
        identity = load_identity(path)
        if identity is None:
            self.skipTest("openssl is not installed")
        self.assertEqual(identity.fingerprint, load_identity(path).fingerprint, "apps stay paired after a restart")
        self.server.identity = identity
        self.assertEqual(200, self.request("GET", "/robots")[0])

        trust = ssl.create_default_context(cafile=str(path))
        trust.check_hostname = False
        silent = socket.create_connection(("127.0.0.1", self.server.port))
        self.addCleanup(silent.close)
        secure = http.client.HTTPSConnection("127.0.0.1", self.server.port, timeout=5, context=trust)
        self.addCleanup(secure.close)
        for _ in range(2):
            secure.request("GET", "/api/v1/robots", headers={"Authorization": f"Bearer {CODE}"})
            response = secure.getresponse()
            self.assertEqual((200, []), (response.status, json.loads(response.read())))

    def test_the_proof_and_the_link_are_what_the_app_expects(self) -> None:
        # The app checks the same value in PairingTest.kt.
        self.assertEqual(PROOF, proof("ABCD2345", "00ff" * 16))
        self.assertNotEqual(PROOF, proof("ABCD2346", "00ff" * 16))
        link = pairing_link(CODE, 8791, "ab" * 32, "rover-01")
        if link is not None:
            self.assertRegex(link, r"^https://nrc\.sionaglobal\.com/pair/#h=[0-9.]+&p=8791&c=ABCD-2345&f=(ab){32}&r=rover-01$")

    def test_the_code_survives_a_restart(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "code"
            code = pairing_code(path)
            self.assertRegex(code, r"^[2-9A-Z]{4}-[2-9A-Z]{4}$")
            self.assertEqual(code, pairing_code(path))
            path.write_text("short")
            with self.assertRaises(ValueError):
                pairing_code(path)


if __name__ == "__main__":
    unittest.main()
