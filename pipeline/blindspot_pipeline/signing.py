"""Ed25519 signing of manifest.json (docs/spec/packs.md).

Private key: PKCS#8 PEM, kept outside the repo (default ~/.config/blindspot/pack-signing.key).
Public key: the raw 32-byte key, base64, one line (pipeline/keys/pack-key.pub), which the app pins.
Signature: base64 of the 64-byte Ed25519 signature over manifest.json's exact bytes.
"""
from __future__ import annotations

import base64
import os

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey, Ed25519PublicKey

DEFAULT_KEY = os.path.expanduser("~/.config/blindspot/pack-signing.key")


def generate(path: str) -> Ed25519PrivateKey:
    if os.path.exists(path):
        raise FileExistsError(f"{path} exists; refusing to overwrite the signing key")
    os.makedirs(os.path.dirname(path), mode=0o700, exist_ok=True)
    key = Ed25519PrivateKey.generate()
    pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                            serialization.NoEncryption())
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "wb") as fh:
        fh.write(pem)
    return key


def load_private(path: str = DEFAULT_KEY) -> Ed25519PrivateKey:
    with open(path, "rb") as fh:
        key = serialization.load_pem_private_key(fh.read(), password=None)
    if not isinstance(key, Ed25519PrivateKey):
        raise ValueError(f"{path} is not an Ed25519 key")
    return key


def public_b64(key: Ed25519PrivateKey) -> str:
    raw = key.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)
    return base64.b64encode(raw).decode()


def load_public(b64_or_path: str) -> Ed25519PublicKey:
    text = b64_or_path
    if os.path.exists(b64_or_path):
        with open(b64_or_path) as fh:
            text = fh.read()
    raw = base64.b64decode(text.strip())
    if len(raw) != 32:
        raise ValueError("public key must be 32 raw bytes")
    return Ed25519PublicKey.from_public_bytes(raw)


def sign(key: Ed25519PrivateKey, data: bytes) -> str:
    return base64.b64encode(key.sign(data)).decode()


def verify(pub: Ed25519PublicKey, data: bytes, sig_b64: str) -> bool:
    try:
        pub.verify(base64.b64decode(sig_b64.strip()), data)
        return True
    except (InvalidSignature, ValueError):
        return False
