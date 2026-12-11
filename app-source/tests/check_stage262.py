"""Verify the production LIVE diagnostic and histogram rendering source contract."""

from pathlib import Path
import re

PROJECT = Path(__file__).resolve().parents[1]
JAVA = PROJECT / "app/src/main/java/com/jun1wata/astrocameravr"


def load(name):
    return (JAVA / (name + ".java")).read_text(encoding="utf-8")


camera = load("CaptureService")
ui = load("MainActivity")
diagnostics = load("FrameDiagnostics")
wire = load("Wire")
histogram = load("RgbHistogramView")
localized_ui = (PROJECT / "app/src/main/res/values-ja/ui_strings.xml").read_text(encoding="utf-8")
assert not list(JAVA.glob("FramePacing*.java"))
for text in (camera, ui, wire, diagnostics, histogram):
    assert not re.search(r"frame_pacing_test|FramePacing|PACING_MEMORY|PixelStatistics|Stage3Log\.addLogcat", text)

poll = camera.split("private void getFrame()", 1)[1].split("private void collectHistogram", 1)[0]
assert "FrameDiagnostics.crc32(buffer, size)" in poll
assert "configuredFormat.matches(metadata)" in poll and "lastPixelLog >= 1000 || saveRequested" in poll
assert "crc32=%08x" in poll and "log.add(" in poll
assert not re.search(r"\b(sum|stddev)\b|FrameDiagnostics\.summarize|mae:|changed:", poll)
assert not re.search(r"\b(for|while)\s*\(", poll + diagnostics)
assert "crc.update(pixels)" in diagnostics and "pixels.limit(size)" in diagnostics
assert "collectHistogram(now)" in poll and "if (usesHalfPreview()) cacheLatestRaw(size)" in poll
snapshot = camera.split("private void cacheLatestRaw(", 1)[1].split("private void sample()", 1)[0]
assert "latestRaw.put(buffer).flip()" in snapshot and "buffer.clear()" in snapshot
assert "latestRaw = ByteBuffer.allocateDirect(payload)" in camera
assert "rawStaging" not in load("DebayerPreview")
assert "gammaRawChecksum(raw)" in camera and "buffer.position(0)" in camera
assert "R.string.metrics_base" in camera and "SDK=%.2f fps" in localized_ui and "now - lastMemory >= 5000" in camera
assert "void reportDisplay()" in ui and "preview.drawn" in ui
assert 'log.add("ZOOM_RENDER' in ui and "source.transmit(ACK, ack)" in ui
assert histogram.count("HistogramUpdate.logHeights(") == 1
assert histogram.index("boolean accept(") < histogram.index("HistogramUpdate.logHeights(") < histogram.index("void onSizeChanged(")
assert "float y = bottom - (bottom - top) * heights[offset + dn]" in histogram
assert "R.string.histogram_clipping" in histogram and "255 DN 推定飽和率" in localized_ui
assert "monochrome ? Color.WHITE : COLORS[color]" in histogram
print("Stage 2.6.2 production contract PASS: no diagnostic sweep or test IPC, CRC/log cadence/format/ACK and cached log heights")
