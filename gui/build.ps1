
[CmdletBinding()]
param([Parameter(Mandatory)][string]$OutputDirectory)
$ErrorActionPreference = 'Stop'
$source = Split-Path -Parent $PSScriptRoot
$target = [IO.Directory]::CreateDirectory($OutputDirectory).FullName
$engine = Join-Path $target 'embedded-engine.zip'
$framework = Join-Path $env:SystemRoot 'Microsoft.NET/Framework64/v4.0.30319'
$csc = Join-Path $framework 'csc.exe'
$references = @('System','System.Core','System.Drawing','System.Windows.Forms','System.IO.Compression',
               'System.IO.Compression.FileSystem','System.Web.Extensions','System.Security') |
    ForEach-Object { '/reference:' + (Join-Path $framework ($_ + '.dll')) }
$support = Join-Path $target 'ReleaseSupport.dll'
$sources = @(Get-ChildItem -File -Filter '*.cs' -LiteralPath (Join-Path $source 'verification') | ForEach-Object FullName)
& $csc /nologo /warn:4 /warnaserror+ /optimize+ /target:library /platform:x64 "/out:$support" @references @sources
if ($LASTEXITCODE -ne 0) { throw 'Release verifier compilation failed.' }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$files = @('VERSION','LICENSE','config/adb.lock.json','config/release-trust.json','scripts/installer.ps1',
           'installer/Core.ps1','installer/Release.ps1','installer/Quest.ps1','installer/AdbServer.ps1',
           'installer/ReleaseSupport.dll')
$staged = $engine + '.' + [guid]::NewGuid().ToString('N') + '.tmp'
try {
    $zip = [IO.Compression.ZipFile]::Open($staged,'Create')
    try {
        foreach ($name in $files) {
            $inputFile = if ($name -eq 'installer/ReleaseSupport.dll') { $support } else { Join-Path $source $name }
            $entry = $zip.CreateEntry($name,[IO.Compression.CompressionLevel]::Optimal)
            $entry.LastWriteTime = [DateTimeOffset]::Parse('2026-12-11T00:00:00+09:00')
            $inputStream = [IO.File]::OpenRead($inputFile)
            try {
                $entryStream = $entry.Open()
                try { $inputStream.CopyTo($entryStream) } finally { $entryStream.Dispose() }
            } finally { $inputStream.Dispose() }
        }
    } finally { $zip.Dispose() }
    [IO.File]::Copy($staged,$engine,$true)
} finally { if ([IO.File]::Exists($staged)) { [IO.File]::Delete($staged) } }

$exe = Join-Path $target 'Astro-Camera-VR-Installer.exe'
$sources = @(Get-ChildItem -LiteralPath $PSScriptRoot -File -Filter '*.cs' | ForEach-Object FullName)
$options = @('/nologo','/warn:4','/warnaserror+','/optimize+','/target:winexe','/platform:x64',"/out:$exe",
    "/win32manifest:$(Join-Path $PSScriptRoot 'app.manifest')","/resource:$engine,AstroEngine.zip")
& $csc @options @references @sources
if ($LASTEXITCODE -ne 0) { throw 'Installer GUI compilation failed.' }
Get-FileHash -LiteralPath $exe,$engine,$support