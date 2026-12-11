import argparse
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
java = Path("app/src/main/java/com/jun1wata/astrocameravr")
res = root / "app/src/main/res"
parser = argparse.ArgumentParser()
parser.add_argument("--baseline", type=Path)
args = parser.parse_args()


def load(name, base=root):
    return (base / java / f"{name}.java").read_text(encoding="utf-8")


def options(qualifier):
    return [item.text for item in ET.parse(res / qualifier / "diagnostic_arrays.xml").findall("./string-array/item")]


outcome_labels = re.search(r"OUTCOMES = List.of\((.*?)\);", load("DiagnosticReport"), re.S)
assert options("values") == re.findall(r'"([^"]+)"', outcome_labels[1])
assert options("values-ja") == [
    "正常に動作した", "一部の機能が動作しない", "カメラを認識しない", "カメラに接続できない",
    "LIVE画像が表示されない", "LIVE画像が途中で停止する", "色が正しく表示されない",
    "画像保存に失敗する", "その他",
]
assert "R.array.diag_outcomes" in load("DiagnosticDialog")
assert "outcome.setSelection(options.length - 1)" in load("DiagnosticDialog")
print("Diagnostic outcome locale and initial selection contract PASS")

dialog = load("DiagnosticDialog")
activity = load("MainActivity")
show = activity.split("private void showDiagnostic()", 1)[1].split('void saveDiagnosticDocument', 1)[0]
assert "new java.util.LinkedHashMap<>(diagnosticValues)" in show
assert "getPackageInfo" in show and "info.versionName" in show and "info.getLongVersionCode()" in show
assert not re.search(r"\bcamera\b|Wire\.|\bsend\(", show)
assert "detail.setText(report.get().text())" in dialog
assert "setPrimaryClip(ClipData.newPlainText" in dialog and "result.content(index)" in dialog
assert "saveDiagnosticDocument(FORMATS[index], report.get().content(index))" in dialog
assert "report.markdown(), report.url()" in dialog
assert "Intent.ACTION_VIEW, Uri.parse(report.url())" in dialog
report = load("DiagnosticReport")
assert 'GITHUB_ISSUE = "https://github.com/jun1wata/Astro-Camera-VR/issues/new"' in report
assert "json(report), GITHUB_ISSUE)" in report
assert "GITHUB_TEST_MODE" not in report and "?title=" not in report and "&body=" not in report
assert dialog.count("setNegativeButton(AppText.get(R.string.diag_close), null)") == 3
assert "ACTION_CREATE_DOCUMENT" in activity
print("Diagnostic cache-only access, review, copy, save, confirmed GitHub link and close contract PASS")

if args.baseline:
    worker = load("CaptureService")
    old_worker = load("CaptureService", args.baseline)
    sdk_sites = r"\bcamera(?:\.|::)([A-Za-z]\w*)"
    assert re.findall(sdk_sites, worker) == re.findall(sdk_sites, old_worker), "SDK call sites or method references changed"
    for implementation in ("QhyCamera", "FrameFormat", "UsbCameraProfiles", "TrafficRestart", "TrafficSetting"):
        assert load(implementation) == load(implementation, args.baseline), implementation
    for directory in ("camera-adapter", "app/src/main/cpp"):
        for path in (root / directory).rglob("*"):
            if path.is_file():
                assert path.read_bytes() == (args.baseline / path.relative_to(root)).read_bytes(), path
    print("Baseline SDK call sites, capture policies and native source match PASS")
