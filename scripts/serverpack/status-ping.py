#!/usr/bin/env python3
"""Ask a Minecraft server for its status (the server-list ping) and print what it answers.

Proves the server is really listening and speaking the protocol, which a "Done" log line alone
does not. Stdlib only. Exit 0 when a status came back, 1 otherwise.

Usage: python3 scripts/serverpack/status-ping.py [--host 127.0.0.1] --port 25565
"""
from __future__ import annotations

import argparse
import json
import socket
import struct
import sys


def varint(value: int) -> bytes:
    """Encode a non-negative int as a Minecraft protocol VarInt."""
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        out.append(byte | (0x80 if value else 0))
        if not value:
            return bytes(out)


def read_exact(sock: socket.socket, count: int) -> bytes:
    data = bytearray()
    while len(data) < count:
        chunk = sock.recv(count - len(data))
        if not chunk:
            raise ConnectionError("server closed the connection mid-reply")
        data.extend(chunk)
    return bytes(data)


def read_varint(sock: socket.socket) -> int:
    value = 0
    for shift in range(0, 35, 7):
        byte = read_exact(sock, 1)[0]
        value |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return value
    raise ValueError("VarInt too long")


def decode_varint(data: bytes, offset: int) -> tuple[int, int]:
    value = 0
    for shift in range(0, 35, 7):
        byte = data[offset]
        offset += 1
        value |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return value, offset
    raise ValueError("VarInt too long")


def status(host: str, port: int, timeout: float = 10.0) -> dict:
    """Run the handshake + status request and return the parsed status JSON."""
    encoded_host = host.encode("utf-8")
    handshake = (
        varint(0x00) + varint(767) + varint(len(encoded_host)) + encoded_host
        + struct.pack(">H", port) + varint(1)
    )
    with socket.create_connection((host, port), timeout=timeout) as sock:
        sock.settimeout(timeout)
        sock.sendall(varint(len(handshake)) + handshake)
        sock.sendall(varint(1) + varint(0x00))
        length = read_varint(sock)
        if not 0 < length < 4 * 1024 * 1024:
            raise ValueError(f"implausible reply length {length}")
        packet = read_exact(sock, length)
    packet_id, offset = decode_varint(packet, 0)
    if packet_id != 0x00:
        raise ValueError(f"unexpected packet id {packet_id}")
    text_length, offset = decode_varint(packet, offset)
    return json.loads(packet[offset:offset + text_length].decode("utf-8"))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, required=True)
    args = parser.parse_args(argv)
    try:
        reply = status(args.host, args.port)
    except (OSError, ValueError) as err:
        print(f"status ping failed: {err}", file=sys.stderr)
        return 1
    version = (reply.get("version") or {}).get("name", "?")
    players = reply.get("players") or {}
    print(f"status ping ok: version {version}, players {players.get('online', '?')}/{players.get('max', '?')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
