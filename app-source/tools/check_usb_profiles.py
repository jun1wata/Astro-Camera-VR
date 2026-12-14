"""Generate or check the three USB consumers against the checked-in profile table."""
import argparse
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "config/usb-camera-profiles.json"
JAVA = "app/src/main/java/com/jun1wata/astrocameravr/UsbCameraProfiles.java"
CPP = "camera-adapter/qhy/usb_profiles.generated.hpp"
XML = "app/src/main/res/xml/device_filter.xml"
PERMISSIONS = ("usbInfo", "androidPermission", "runtimeRegistration", "identify",
               "initialize", "live", "ramTransfer", "normal", "attach")


def outputs(profiles):
    java = []
    cpp = []
    xml = []
    usb_keys = set()
    inventory = json.loads((ROOT / "config/qhy-ram-firmware-inventory.json").read_text(encoding="utf-8"))
    sdk_lock = json.loads((ROOT / "config/qhy-sdk.json").read_text(encoding="utf-8"))
    if inventory["runtimeVersion"] != sdk_lock["runtimeVersion"] or inventory["archiveSha256"] != sdk_lock["zipSha256"]:
        raise ValueError("QHY RAM inventory must match the packaged SDK lock")
    for row in profiles:
        for key in ("vendor", "sdkVersion", "family", "confidence", "fwSymbol", "reason"):
            if not re.fullmatch(r"[\w.]+", row[key], re.ASCII):
                raise ValueError(f"Invalid profile {key}")
        if type(row["hardwareVerified"]) is not bool or row["confidence"] not in "ABCDE":
            raise ValueError("Invalid hardware evidence")
        if type(row["usbSlot"]) is not int or not 0 <= row["usbSlot"] < 200:
            raise ValueError("Missing USB inventory slot")
        policy = row["permissions"]
        if set(policy) != set(PERMISSIONS) or any(type(v) is not bool for v in policy.values()):
            raise ValueError("Expected all USB policy flags")
        for action, prerequisite in (("androidPermission", "usbInfo"),
                                     ("runtimeRegistration", "androidPermission"),
                                     ("identify", "runtimeRegistration"), ("initialize", "identify"),
                                     ("live", "initialize"), ("normal", "live"),
                                     ("ramTransfer", "androidPermission"), ("attach", "androidPermission")):
            if policy[action] and not policy[prerequisite]:
                raise ValueError(f"{action} requires {prerequisite}")
        ids = [row[key] for key in ("vid", "bootPid", "runtimePid")]
        if any(not re.fullmatch(r"0x[0-9a-f]{4}", value) or int(value, 16) == 0 for value in ids):
            raise ValueError("USB IDs must be nonzero 16-bit hex values")
        vendor, boot, runtime = ids
        for pid in (boot, runtime):
            if (vendor, pid) in usb_keys:
                raise ValueError("Duplicate or overlapping USB role")
            usb_keys.add((vendor, pid))
        verified = row["hardwareVerified"] and row["confidence"] == "A"
        if (policy["normal"] or policy["attach"]) and not verified:
            raise ValueError("Normal or automatic connections require verified hardware evidence")
        ram_boot = policy["ramTransfer"]
        payload = inventory["payloads"].get(row["fwSymbol"], {})
        if ram_boot and (not payload.get("fdReferences") or not payload.get("bytes")):
            raise ValueError("RAM boot requires a corresponding payload in the locked SDK")
        if ram_boot and not verified and (row["reason"] != "experimental_ram_live"
                or row["confidence"] != "B" or not policy["live"] or not row["sdkModels"]):
            raise ValueError("Unverified RAM boot requires a named experimental LIVE profile")
        models = row["sdkModels"]
        if len({model.casefold() for model in models}) != len(models) or any(
                not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9 ._+()-]{0,79}", model)
                or model != model.strip() for model in models):
            raise ValueError("Expected an explicit, unique list of SDK model names")
        candidates = row["staticModels"]
        sixteen = row.get("raw16LeModels", [])
        if (any(name not in models for name in sixteen) or len(set(sixteen)) != len(sixteen)
                or (sixteen and not policy["live"])):
            raise ValueError("RAW16 layout requires exact eligible model names")
        if not candidates or any(not re.fullmatch(r"[A-Za-z0-9_-]+", model) for model in candidates):
            raise ValueError("Invalid static identifier")
        traffic = row["initialTraffic"]
        if traffic is not None and (type(traffic) is not int or traffic < 0):
            raise ValueError("Invalid initial Traffic")
        labels = ", ".join(json.dumps(row[k]) for k in ("vendor", "sdkVersion", "family"))
        evidence = ", ".join(json.dumps(row[k]) for k in ("confidence", "fwSymbol", "reason"))
        flags = ", ".join(str(policy[k]).lower() for k in PERMISSIONS)
        java.append(f"            new Profile({labels}, {vendor}, {boot}, {runtime}, {row['usbSlot']}, "
                    + f"{evidence}, {str(row['hardwareVerified']).lower()}, new Policy({flags}), "
                    + (str(traffic) if traffic is not None else "null")
                    + f', List.of({", ".join(map(json.dumps, models))}), List.of({", ".join(map(json.dumps, candidates))}), '
                    + f'List.of({", ".join(map(json.dumps, sixteen))}))')
        cpp.append(f'    {{{vendor}, {boot}, {runtime}, "{"|".join(models)}", "{"|".join(sixteen)}", {str(ram_boot).lower()}, '
                   + ", ".join(str(policy[k]).lower() for k in
                               ("runtimeRegistration", "identify", "initialize", "live", "normal")) + "},")
        if policy["attach"]:
            xml += [f'    <usb-device vendor-id="{vendor}" product-id="{pid}" />'
                    for pid in ((boot, runtime) if ram_boot else (runtime,))]
    # ZWO USB matching is a candidate; the Android ASI SDK verifies the camera after permission.
    xml.append('    <usb-device vendor-id="0x03c3" />')
    pkg = "com.jun1wata.astrocameravr"
    return {
        JAVA: f"""package {pkg};

// Generated by tools/check_usb_profiles.py from config/usb-camera-profiles.json.
import java.util.List;

final class UsbCameraProfiles {{
    enum Role {{ BOOT, RUNTIME }}

    record Policy(boolean usbInfo, boolean androidPermission, boolean runtimeRegistration,
                  boolean identify, boolean initialize, boolean live, boolean ramTransfer,
                  boolean normal, boolean attach) {{}}

    record Profile(String vendor, String sdkVersion, String family, int vid, int bootPid, int runtimePid,
                   int usbSlot, String confidence, String fwSymbol, String reason, boolean hardwareVerified,
                   Policy policy, Integer initialTraffic, List<String> sdkModels, List<String> staticModels,
                   List<String> raw16LeModels) {{
        Role role(int vendorId, int productId) {{
            if (vendorId != vid || !policy.androidPermission()) return null;
            if (productId == bootPid && policy.ramTransfer()) return Role.BOOT;
            return productId == runtimePid && policy.runtimeRegistration() ? Role.RUNTIME : null;
        }}

        boolean acceptsModel(String model) {{ return sdkModels.stream().anyMatch(name -> name.equalsIgnoreCase(model)); }}
        boolean knowsRaw16Layout(String model) {{ return raw16LeModels.stream().anyMatch(name -> name.equalsIgnoreCase(model)); }}
        String firmware() {{ return policy.ramTransfer() ? "QHY_ANDROID_RAM" : "RUNTIME_ONLY"; }}
    }}

    static final List<Profile> PROFILES = List.of(
{("," + chr(10)).join(java)}
    );

    static Profile connectProfile(int vid, int pid) {{
        for (Profile p : PROFILES) {{
            if (p.role(vid, pid) != null) return p;
        }}
        return null;
    }}

    static Profile observedProfile(int vid, int pid) {{
        for (Profile p : PROFILES) {{
            if (p.policy().usbInfo() && p.vid() == vid && (p.bootPid() == pid || p.runtimePid() == pid)) return p;
        }}
        return null;
    }}

    private UsbCameraProfiles() {{}}
}}
""",
        CPP: """#pragma once

// Generated by tools/check_usb_profiles.py from config/usb-camera-profiles.json.
namespace astro::qhy {
struct UsbProfile {
    int vendor, boot, runtime;
    const char* models;
    const char* raw16LeModels;
    bool bootAllowed, runtimeAllowed;
    bool identifyAllowed, initializeAllowed, liveAllowed, normalAllowed;
};

inline constexpr UsbProfile usbProfiles[] = {
""" + "\n".join(cpp) + """
};
}
""",
        XML: '<?xml version="1.0" encoding="utf-8"?>\n'
             '<!-- Generated by tools/check_usb_profiles.py from config/usb-camera-profiles.json. -->\n'
             '<resources>\n' + "\n".join(xml) + '\n</resources>\n',
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args()
    profiles = json.loads(SOURCE.read_text(encoding="utf-8"))
    for relative, content in outputs(profiles).items():
        path = ROOT / relative
        if args.write:
            path.write_text(content, encoding="utf-8", newline="\n")
        elif path.read_text(encoding="utf-8") != content:
            raise SystemExit(f"USB profile output differs: {relative}")
    print(f"USB profile parity PASS: {len(profiles)} profiles; Java, Android XML, C++")


if __name__ == "__main__":
    main()

