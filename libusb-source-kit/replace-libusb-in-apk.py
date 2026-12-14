"""Replace the ARM64 libusb in a local APK, then align and sign the result."""

import argparse
from hashlib import sha256
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile


LIBUSB = {"qhy": "libusb1.0.so", "zwo": "libusb-1.0.so"}
SIGNATURE = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", re.I)


def payloads(apk, entry_path):
    with ZipFile(apk) as archive:
        entries = archive.infolist()
        names = [entry.filename for entry in entries]
        if len(names) != len(set(names)) or entry_path not in names:
            raise ValueError("Expected a single ARM64 libusb entry and unique APK paths.")
        return {entry.filename: sha256(archive.read(entry)).hexdigest()
                for entry in entries if not SIGNATURE.fullmatch(entry.filename)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--component", choices=LIBUSB, default="qhy", help="Which USB library to replace (default: qhy).")
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--libusb", type=Path, required=True)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--llvm", type=Path, required=True)
    parser.add_argument("--keystore", type=Path, required=True)
    parser.add_argument("--alias", required=True)
    parser.add_argument("--debug-key", action="store_true", help="Use the standard Android debug passwords.")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        parser.error("The output already exists.")
    soname = LIBUSB[args.component]
    entry_path = "lib/arm64-v8a/" + soname
    replacement = args.libusb.read_bytes()
    if not (replacement[:6] == b"\x7fELF\x02\x01" and replacement[18:20] == b"\xb7\0"):
        parser.error("The replacement must be a little-endian ELF64 AArch64 library.")
    dynamic = subprocess.check_output([args.llvm / "llvm-readelf.exe", "-d", args.libusb], text=True)
    if not re.search(r"\(SONAME\).*\[" + re.escape(soname) + r"\]", dynamic):
        parser.error("The replacement must have the SONAME " + soname + ".")
    expected = payloads(args.apk, entry_path)
    expected[entry_path] = sha256(replacement).hexdigest()
    signer = ["cmd.exe", "/d", "/c", str(args.build_tools / "apksigner.bat")]
    align = args.build_tools / "zipalign.exe"
    with TemporaryDirectory(dir=args.output.parent) as directory:
        unaligned = Path(directory) / "unsigned.apk"
        aligned = Path(directory) / "aligned.apk"
        signed = Path(directory) / "signed.apk"
        with ZipFile(args.apk) as original, ZipFile(unaligned, "w") as rebuilt:
            for entry in original.infolist():
                if SIGNATURE.fullmatch(entry.filename):
                    continue
                contents = replacement if entry.filename == entry_path else original.read(entry)
                entry.extra = b""  # zipalign recreates padding for the new offsets.
                rebuilt.writestr(entry, contents)
        subprocess.run([align, "-P", "16", "-f", "4", unaligned, aligned], check=True)
        options = ["--ks-pass", "pass:android", "--key-pass", "pass:android"] if args.debug_key else []
        subprocess.run([*signer, "sign", "--ks", args.keystore, "--ks-key-alias", args.alias, *options,
                        "--v1-signing-enabled", "false", "--v2-signing-enabled", "true",
                        "--v3-signing-enabled", "false", "--v4-signing-enabled", "false",
                        "--out", signed, aligned], check=True)
        subprocess.run([align, "-c", "-P", "16", "4", signed], check=True)
        subprocess.run([*signer, "verify", "--verbose", "--print-certs", signed], check=True)
        if payloads(signed, entry_path) != expected:
            raise ValueError("An APK entry outside the libusb payload changed.")
        with args.output.open("xb") as output:
            output.write(signed.read_bytes())
    print(f"APK bytes={args.output.stat().st_size} sha256={sha256(args.output.read_bytes()).hexdigest()}")
    print(f"{entry_path} sha256={expected[entry_path]}; other APK payloads byte-identical")


if __name__ == "__main__":
    main()
