[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Ndk,
    [Parameter(Mandatory)][string] $Archive,
    [Parameter(Mandatory)][string] $Output,
    [switch] $ReplacementProbe
)

$ErrorActionPreference = 'Stop'
$ndkPath = (Resolve-Path -LiteralPath $Ndk).Path
$archivePath = (Resolve-Path -LiteralPath $Archive).Path
$archiveSha = 'ffaa41d741a8a3bee244ac8e54a72ea05bf2879663c098c82fc5757853441575'
if ((Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash -ne $archiveSha) {
    throw 'Unexpected libusb v1.0.27 source archive checksum.'
}
if (-not (Select-String -LiteralPath (Join-Path $ndkPath 'source.properties') -Pattern '^Pkg.Revision = 27\.2\.12479018$')) {
    throw 'This build uses Android NDK r27c (27.2.12479018).'
}
if (Test-Path -LiteralPath $Output) { throw "Output already exists: $Output" }
$root = (New-Item -ItemType Directory -Path $Output).FullName
& tar.exe -xf $archivePath -C $root
if ($LASTEXITCODE -ne 0) { throw 'Unable to extract the official source archive.' }
$source = Join-Path $root 'libusb-1.0.27'
$android = Join-Path $source 'android'
$sourcePrefix = $source.Replace('\', '/')
$arguments = @(
    '-C', $android, 'APP_ABI=arm64-v8a', 'APP_PLATFORM=android-30',
    'APP_OPTIM=release', 'NDK_DEBUG=0', 'USE_PC_NAME=0',
    "APP_CONLYFLAGS=-fdebug-compilation-dir=/libusb-build -ffile-prefix-map=$sourcePrefix=/libusb-1.0.27",
    'APP_MODULES=usb1.0', 'V=1'
)
if ($ReplacementProbe) {
    $patch = Join-Path $PSScriptRoot 'replacement-probe.patch'
    & git.exe -C $source apply -- $patch
    if ($LASTEXITCODE -ne 0) { throw 'Unable to apply the replacement test patch.' }
}
$ndkShortPath = (& cmd.exe /d /c ('for %I in ("{0}") do @echo %~sI' -f $ndkPath)).Trim()
if ($ndkShortPath -match '\s') { throw 'ndk-build requires an NDK path without spaces.' }
$ndkBuild = Join-Path $ndkShortPath 'ndk-build.cmd'
@("Commit d52e355daa09f17ce64819122cb067b8a2ee0d4b", "Archive SHA-256 $archiveSha",
    "Command: $ndkBuild $($arguments -join ' ')") |
    Set-Content -LiteralPath (Join-Path $root 'configuration.txt')
& $ndkBuild @arguments 2>&1 | Tee-Object -FilePath (Join-Path $root 'build.log')
if ($LASTEXITCODE -ne 0) { throw 'ndk-build failed.' }
$binary = Join-Path $android 'libs/arm64-v8a/libusb1.0.so'
if (-not (Test-Path -LiteralPath $binary)) { throw 'Expected Android shared library is missing.' }
Get-FileHash -LiteralPath $binary -Algorithm SHA256 |
    ForEach-Object { "$($_.Hash.ToLowerInvariant())  $($_.Path)" } |
    Tee-Object -FilePath (Join-Path $root 'libusb.sha256')
