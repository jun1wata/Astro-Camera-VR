"""Verify a locally built APK against approved reviewed Stage 2.9.1 payload fingerprints."""
from hashlib import sha256
import json
from pathlib import Path
import struct
import sys
from zipfile import ZipFile


CAMERA = "lib/arm64-v8a/libqhycamera.so"
WRAPPERS = {CAMERA, "lib/arm64-v8a/libqhypreview.so"}


def elf_sections(data):
    if data[:6] != b"\x7fELF\x02\x01" or data[18:20] != b"\xb7\0":
        raise ValueError("Expected little-endian ELF64 AArch64")
    offset = struct.unpack_from("<Q", data, 40)[0]
    size, count, name_index = struct.unpack_from("<HHH", data, 58)
    if size != 64 or not name_index < count or offset + size * count > len(data):
        raise ValueError("Malformed ELF section headers")
    headers = [struct.unpack_from("<IIQQQQIIQQ", data, offset + i * size) for i in range(count)]
    names = headers[name_index]
    strings = data[names[4]:names[4] + names[5]]
    return {
        strings[name:strings.index(b"\0", name)].decode(): (addr, start, length)
        for name, kind, _, addr, start, length, *_ in headers if kind != 8
    }


def payload_hash(name, data):
    if name in WRAPPERS:
        _, start, length = elf_sections(data)[".note.gnu.build-id"]
        if length != 36 or start + length > len(data):
            raise ValueError("Unexpected GNU build ID encoding")
        # Preserve the GNU note header and mask only its 20-byte build identifier.
        start += 16
        data = data[:start] + b"\0" * 20 + data[start + 20:]
    return sha256(data).hexdigest()


def verify(apk, lock):
    expected = json.loads(lock.read_text(encoding="utf-8"))
    with ZipFile(apk) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)) or set(names) != set(expected["entries"]):
            raise ValueError("APK member set differs from reviewed lock")
        changed = [name for name in names
                   if payload_hash(name, archive.read(name)) != expected["entries"][name]]
        if changed:
            raise ValueError("APK payload changed: " + ", ".join(changed))
        data = archive.read(CAMERA)
        sections = elf_sections(data)
        firmware = expected["firmware"]
    count = expected.get("firmwareCount", 87)
    if len(firmware) != count or len({row["symbol"] for row in firmware}) != count:
        raise ValueError(f"Firmware inventory must include {count} distinct symbols")
    for row in firmware:
        addr, length = row["address"], row["bytes"]
        for start, file_offset, section_length in sections.values():
            delta = addr - start
            if start and 0 <= delta <= section_length - length:
                offset = file_offset + delta
                if sha256(data[offset:offset + length]).hexdigest() == row["sha256"]:
                    break
        else:
            raise ValueError("Firmware bytes changed: " + row["symbol"])
    print(f"APK payload checked: {len(names)} exact member fingerprints, native build IDs masked, {count}/{count} RAM firmware.")


if __name__ == "__main__":
    verify(*map(Path, sys.argv[1:]))
