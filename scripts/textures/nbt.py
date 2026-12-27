"""A small reader for Minecraft's NBT format, enough for structure templates (.nbt files).

Structure templates are gzip-compressed big-endian NBT. read() returns plain Python values:
compounds as dicts, lists and arrays as lists, strings as str, numbers as int/float. Nothing here
writes NBT, and nothing needs a third-party package.
"""
import gzip
import io
import struct

END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTE_ARRAY, STRING, LIST, COMPOUND, INT_ARRAY, LONG_ARRAY = range(13)
_NUMBERS = {BYTE: ">b", SHORT: ">h", INT: ">i", LONG: ">q", FLOAT: ">f", DOUBLE: ">d"}
_ARRAYS = {BYTE_ARRAY: ">b", INT_ARRAY: ">i", LONG_ARRAY: ">q"}


class NbtError(ValueError):
    """The bytes are not NBT this reader understands."""


def read(data: bytes):
    """The root compound of an NBT file, gzip-compressed or not."""
    if data[:2] == b"\x1f\x8b":
        data = gzip.decompress(data)
    stream = io.BytesIO(data)
    tag = _unpack(stream, ">b")
    if tag != COMPOUND:
        raise NbtError(f"root tag is {tag}, not a compound")
    _string(stream)  # the root's name, always empty in templates
    return _payload(stream, COMPOUND)


def _take(stream, n):
    data = stream.read(n)
    if len(data) != n:
        raise NbtError("file ends early")
    return data


def _unpack(stream, fmt):
    return struct.unpack(fmt, _take(stream, struct.calcsize(fmt)))[0]


def _string(stream):
    # Java's "modified UTF-8": plain UTF-8 for everything a template holds.
    return _take(stream, _unpack(stream, ">H")).decode("utf-8", errors="replace")


def _payload(stream, tag):
    if tag in _NUMBERS:
        return _unpack(stream, _NUMBERS[tag])
    if tag in _ARRAYS:
        count = _unpack(stream, ">i")
        fmt = _ARRAYS[tag]
        return list(struct.unpack(f">{count}{fmt[1]}", _take(stream, count * struct.calcsize(fmt))))
    if tag == STRING:
        return _string(stream)
    if tag == LIST:
        item = _unpack(stream, ">b")
        count = _unpack(stream, ">i")
        return [_payload(stream, item) for _ in range(max(count, 0))]
    if tag == COMPOUND:
        out = {}
        while True:
            child = _unpack(stream, ">b")
            if child == END:
                return out
            name = _string(stream)
            out[name] = _payload(stream, child)
    raise NbtError(f"unknown tag {tag}")
