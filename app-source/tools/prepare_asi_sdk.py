"""Stage the approved Android SDK binaries and the independently built libusb fingerprint."""
import hashlib
import io
import json
from pathlib import Path
import sys
import zipfile


def sha(data):
    return hashlib.sha256(data).hexdigest()


def main():
    outer, usb, dest = (Path(arg).resolve() for arg in sys.argv[1:])
    source = Path(__file__).resolve().parents[1]
    if dest == source or source in dest.parents:
        raise SystemExit("Stage SDK inputs outside the source repository.")
    lock = json.loads((source / "config/asi-sdk.json").read_text(encoding="utf-8"))
    with zipfile.ZipFile(outer) as carrier:
        android = carrier.read(lock["outerEntry"])
    if sha(android) != lock["androidZipSha256"]:
        raise SystemExit("Android SDK archive fingerprint differs.")
    with zipfile.ZipFile(io.BytesIO(android)) as sdk:
        prepared = {name: sdk.read(item["sdkEntry"]) if "sdkEntry" in item else usb.read_bytes()
                    for name, item in lock["files"].items()}
    for name, data in prepared.items():
        if sha(data) != lock["files"][name]["sha256"]:
            raise SystemExit("Input fingerprint differs: " + name)
    for name, data in prepared.items():
        path = dest / name
        if not path.resolve().is_relative_to(dest):
            raise SystemExit("Output escapes SDK input directory.")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    print("Verified and staged", len(prepared), "external ASI build inputs.")


if __name__ == "__main__":
    main()
