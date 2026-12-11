"""Check bilingual resources and the isolated capture shutdown contract."""

from pathlib import Path
import re
import xml.etree.ElementTree as xml

root = Path(__file__).resolve().parents[1] / "app/src/main"
java = root / "java/com/jun1wata/astrocameravr"
res = root / "res"

def strings(directory, *, translatable=True):
    return {item.attrib["name"]: item.text for path in (res / directory).glob("*.xml")
            for item in xml.parse(path).getroot().findall("string")
            if (item.get("translatable") != "false") == translatable}

english = strings("values")
japanese = strings("values-ja")
global_strings = strings("values", translatable=False)
assert global_strings.get("app_name") == "Astro Camera VR"
assert english.keys() == japanese.keys()
gradle = (root.parent.parent / "build.gradle").read_text(encoding="utf-8")
generated_strings = set(re.findall(r"resValue\s+'string',\s*'([a-zA-Z0-9_]+)'", gradle))
declared_strings = english.keys() | global_strings.keys() | generated_strings
tokens = re.compile(r"%(?:\d+\$)?(?:\d+)?(?:\.\d+)?[dsxfi]")
for key, text in japanese.items():
    assert text.strip() and english[key].strip()
    assert tokens.findall(text) == tokens.findall(english[key]), key
for path in java.glob("*.java"):
    for key in re.findall(r"AppText\.get\(R\.string\.(\w+)", path.read_text(encoding="utf-8")):
        assert key in declared_strings, (path, key)
print("Bilingual resource contract PASS: matched placeholders, defined resource references")

worker = (java / "CaptureService.java").read_text(encoding="utf-8")
ui = (java / "MainActivity.java").read_text(encoding="utf-8")
shutdown = worker.split("private void armShutdownDeadline()", 1)[1].split("private void command", 1)[0]
assert "serviceMain.postDelayed" in shutdown and "Process.killProcess(Process.myPid())" in shutdown
assert all(api not in shutdown for api in ("camera.stopLive", "camera.closeCamera", "connection.close"))
assert "if (shutdownArmed) return" in shutdown and "SHUTDOWN_LIMIT_MS = 12_000" in worker
assert 'case SELECT_CAMERA -> selectCamera' in worker and "pendingCameraIds = null" in worker
assert 'case CAMERA_CHOICES -> showSdkChoices' in ui and 'showUsbChoices(matches, true)' in ui
assert 'source.bootResult == 0' in ui and 'if (!detached' not in shutdown
print("Capture selection and shutdown source contract PASS")
