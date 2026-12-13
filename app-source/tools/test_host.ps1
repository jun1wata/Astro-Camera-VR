[CmdletBinding()]
param([Parameter(Mandatory = $true)][string] $Output)

$ErrorActionPreference = 'Stop'
$project = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$out = [IO.Path]::GetFullPath($Output)
if ($out.Equals($project, [StringComparison]::OrdinalIgnoreCase) -or
    $out.StartsWith($project + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Keep test outputs outside the public source tree.'
}
[void][IO.Directory]::CreateDirectory($out)
$classes = Join-Path $out 'java'
[void][IO.Directory]::CreateDirectory($classes)
$source = Join-Path $project 'app\src\main\java\com\jun1wata\astrocameravr'
$names = @('BayerDetection', 'DebayerPreview', 'PreviewDisplayMode', 'FixedRgbPreview', 'FrameDiagnostics',
    'FrameFiles', 'HistogramUpdate', 'PreviewCrop', 'Raw8HalfPreview', 'Raw16Samples', 'SdkControlRange',
    'LiveControlQueue', 'MonoHistogram', 'PreviewGamma', 'ZoomCenter', 'ZoomViewport', 'ZoomResampler',
    'UsbCameraProfiles', 'UsbSession', 'CameraDiagnostics', 'DiagnosticReport', 'DiagnosticSettings', 'DiagnosticFrameStats',
    'CaptureMemoryBudget', 'FrameFormat', 'CameraCapabilities', 'ZoomPress', 'ZoomRevisions',
    'PreviewLayout', 'PreviewLease', 'RoiChoices', 'PngEncoder', 'StillRgb', 'SavedFrames', 'SavedPng', 'SavedStillRenderer', 'SavedFileOps', 'UiLanguage', 'LiveTiming', 'TrafficSetting', 'TrafficRequests', 'TrafficRestart', 'Ser16', 'SerRecordingInfo', 'Flat16', 'SerRange', 'CaptureSaveLayout', 'CapturePreferences')
$javaFiles = @($names | ForEach-Object { Join-Path $source ($_ + '.java') })
$fixtures = Get-ChildItem -LiteralPath (Join-Path $project 'tests\java') -Filter '*.java' -Recurse
$javaFiles += $fixtures.FullName
$jdk = Join-Path $env:JAVA_HOME 'bin'
& (Join-Path $jdk 'javac.exe') -encoding UTF-8 -d $classes @javaFiles
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
foreach ($test in $fixtures | Where-Object { $_.BaseName -like '*SelfTest' }) {
    & (Join-Path $jdk 'java.exe') -ea -cp $classes ("com.jun1wata.astrocameravr." + $test.BaseName) $out
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

$cpp = Join-Path $project 'app\src\main\cpp'
$adapter = Join-Path $project 'camera-adapter\qhy'
$tests = Join-Path $project 'tests\cpp'
Push-Location $out
try {
    & cl.exe /nologo /std:c++17 /EHsc /O2 /utf-8 "/I$cpp" "$tests\PreviewPipelineSelfTest.cpp" "$cpp\preview_pipeline.cpp" /Fe:PreviewPipelineSelfTest.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & .\PreviewPipelineSelfTest.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & cl.exe /nologo /std:c++17 /EHsc /O2 /utf-8 "/I$cpp" "$tests\RawHistogramSelfTest.cpp" "$cpp\raw_histogram.cpp" "$cpp\preview_pipeline.cpp" "$cpp\preview_color.cpp" /Fe:RawHistogramSelfTest.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & .\RawHistogramSelfTest.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & cl.exe /nologo /std:c++17 /EHsc /O2 /utf-8 "/I$cpp" "$tests\StillRgbLiveReference.cpp" "$cpp\preview_pipeline.cpp" /Fe:StillRgbLiveReference.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & .\StillRgbLiveReference.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & cl.exe /nologo /std:c++17 /EHsc /O2 /utf-8 /DASTRO_CAMERA_HOST_TEST "/I$adapter" "/I$tests" "$tests\CameraSelfTest.cpp" "$adapter\camera.cpp" /Fe:CameraSelfTest.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & .\CameraSelfTest.exe
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}
& python -B (Join-Path $project 'tests\check_ipc.py')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& python -B (Join-Path $project 'tests\check_stage262.py')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& python -B (Join-Path $project 'tests\check_stage27.py')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& python -B (Join-Path $project 'tests\check_stage272.py')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& python -B (Join-Path $project 'tests\check_stage288.py')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& python -B (Join-Path $PSScriptRoot 'check_usb_profiles.py')
exit $LASTEXITCODE
