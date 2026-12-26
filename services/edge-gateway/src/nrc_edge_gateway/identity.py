"""The certificate a robot shows to apps on its network, and the proof that ties it to the pairing code.

There is no authority that could vouch for a robot on a private network. Instead the robot proves that it knows the
pairing code and claims this certificate with it, so another device cannot pass off its own certificate as the robot's.
"""

from __future__ import annotations

import hashlib
import logging
import os
import socket
import ssl
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import urlencode

LOG = logging.getLogger("nrc-edge")

IDENTITY_FILE = Path("~/.nrc-edge-identity.pem")
PAIR_PAGE = "https://nrc.sionaglobal.com/pair/"
# Anyone on the network can see the proof. This many rounds make trying all codes against it take years.
PROOF_ROUNDS = 200_000


@dataclass(frozen=True)
class Identity:
    context: ssl.SSLContext
    # SHA-256 of the certificate, in hexadecimal.
    fingerprint: str


def load_identity(path: Path = IDENTITY_FILE) -> Identity | None:
    """The certificate stays the same after a restart. Returns None, after a warning, when OpenSSL is not installed."""
    path = path.expanduser()
    if not path.exists():
        try:
            _create(path)
        except FileNotFoundError:
            LOG.warning("openssl is not installed, so connections from apps are not encrypted")
            return None
        except subprocess.CalledProcessError as failure:
            LOG.warning("connections are not encrypted, because openssl failed: %s", failure.stderr.decode(errors="replace").strip())
            return None
    text = path.read_text(encoding="ascii")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(path)
    certificate = text[text.index("-----BEGIN CERTIFICATE-----") :]
    return Identity(context, hashlib.sha256(ssl.PEM_cert_to_DER_cert(certificate)).hexdigest())


def _create(path: Path) -> None:
    with tempfile.TemporaryDirectory() as folder:
        key, certificate = Path(folder) / "key", Path(folder) / "certificate"
        subprocess.run(
            ["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes", "-sha256",
             "-keyout", str(key), "-out", str(certificate), "-days", "7300", "-subj", "/CN=nrc-robot"],
            check=True, capture_output=True, env=os.environ | {"MSYS_NO_PATHCONV": "1"},
        )  # fmt: skip
        text = key.read_text(encoding="ascii") + certificate.read_text(encoding="ascii")
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w", encoding="ascii") as file:
        file.write(text)


def proof(plain_code: str, fingerprint: str) -> str:
    return hashlib.pbkdf2_hmac("sha256", plain_code.encode(), b"nrc-pair-1:" + fingerprint.encode(), PROOF_ROUNDS).hex()


def pairing_link(code: str, port: int, fingerprint: str, robot_id: str | None) -> str | None:
    """What the QR code holds. Everything follows the #, which a browser never sends to the website."""
    host = _address()
    if host is None:
        return None
    parts = {"h": host, "p": port, "c": code, "f": fingerprint} | ({"r": robot_id} if robot_id else {})
    return f"{PAIR_PAGE}#{urlencode(parts)}"


def _address() -> str | None:
    """This computer's address on its main network. Nothing is sent."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
        try:
            probe.connect(("192.0.2.1", 9))
            address = probe.getsockname()[0]
        except OSError:
            return None
    return None if address.startswith("127.") else address


def print_qr(link: str) -> None:
    import segno

    print("Or point the phone's camera at this code:", flush=True)
    segno.make(link, error="l", micro=False).terminal(compact=True)
