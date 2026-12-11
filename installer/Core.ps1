$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Stop-Installer([string] $Code, [string] $Message) {
    throw "[$Code] $Message"
}

function Get-Sha256([string] $Path) {
    $stream = [IO.File]::OpenRead($Path)
    $sha = [Security.Cryptography.SHA256]::Create()
    try { ([BitConverter]::ToString($sha.ComputeHash($stream))).Replace('-', '').ToLowerInvariant() }
    finally { $sha.Dispose(); $stream.Dispose() }
}

function Confirm-Hash([string] $Path, [string] $Expected, [string] $Context) {
    if ($Expected -notmatch '^[0-9a-f]{64}$') { Stop-Installer LOCK_INCOMPLETE "$Context has no verified SHA-256." }
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { Stop-Installer FILE_MISSING "$Context is missing." }
    if ((Get-Sha256 $Path) -ne $Expected) { Stop-Installer HASH_MISMATCH "$Context did not match the locked SHA-256." }
}

function Write-JsonFile([string] $Path, $Value) {
    $temp = $Path + '.' + [guid]::NewGuid().ToString('N') + '.tmp'
    $previous = $temp + '.previous'
    try {
        [IO.File]::WriteAllText($temp, ($Value | ConvertTo-Json -Depth 16), (New-Object Text.UTF8Encoding))
        if ([IO.File]::Exists($Path)) { [IO.File]::Replace($temp, $Path, $previous) }
        else { [IO.File]::Move($temp, $Path) }
    } finally {
        if ([IO.File]::Exists($temp)) { [IO.File]::Delete($temp) }
        if ([IO.File]::Exists($previous)) { [IO.File]::Delete($previous) }
    }
}

function Read-JsonFile([string] $Path) {
    Get-Content -Raw -Encoding UTF8 -LiteralPath $Path | ConvertFrom-Json
}

function Protect-LogText([string] $Line) {
    foreach ($privatePath in @($script:Root, $script:WorkRoot, $script:Project, $env:USERPROFILE, $env:LOCALAPPDATA)) {
        if ($privatePath) {
            $Line = $Line -replace ([regex]::Escape($privatePath)), '<local>'
            $Line = $Line -replace ([regex]::Escape($privatePath.Replace('\', '/'))), '<local>'
        }
    }
    if ($env:USERNAME) { $Line = $Line -replace ('(?i)(?<![\w])' + [regex]::Escape($env:USERNAME) + '(?![\w])'), '<user>' }
    $Line = $Line -replace '(?i)\b[A-Z]:[\\/][^"<>|\r\n]+', '<path>'
    $Line = $Line -replace '(?i)(?<![\w])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![\w])', '<mac>'
    $Line = $Line -replace '(?i)(?<![\w])(?:[0-9a-f]{0,4}:){2,7}[0-9a-f]{0,4}(?:%[\w]+)?(?![\w])', '<ipv6>'
    $Line = $Line -replace '(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?![\w.])', '<address>'
    $Line = $Line -replace '[\w.+-]+@[\w.-]+\.[a-zA-Z]{2,}', '<email>'
    $Line
}

function Write-RunLog([string] $Line) {
    $safe = Protect-LogText $Line
    if ($script:LogFile) {
        [IO.File]::AppendAllText($script:LogFile, "$(Get-Date -Format o) $safe`r`n", (New-Object Text.UTF8Encoding))
    }
    if ($script:GuiMode) { Write-InstallerEvent @{ type = 'log'; message = $safe } }
    Write-Verbose $safe
}

function Write-InstallerEvent($Event) {
    if ($script:GuiMode) {
        [Console]::Out.WriteLine('@@ASTRO@@' + ($Event | ConvertTo-Json -Depth 8 -Compress))
    }
}

function Invoke-Tool([string] $Path, [string[]] $Arguments, [string] $Failure, [switch] $Quiet) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { Stop-Installer $Failure 'Required executable is missing.' }
    $previousPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        # Native stderr is a record in Windows PowerShell even when the exit status is zero.
        $lines = @(& $Path @Arguments 2>&1 | ForEach-Object {
            $line = $_.ToString()
            if (!$Quiet) { Write-RunLog $line }
            $line
        })
        $status = $LASTEXITCODE
    } finally { $ErrorActionPreference = $previousPreference }
    if ($status -ne 0) { Stop-Installer $Failure "Tool exited with code $status." }
    $lines
}

function Assert-SafeZipName([string] $Name) {
    $parts = $Name.TrimEnd('/').Split('/')
    if (!$Name -or $Name.StartsWith('/') -or $Name -match '[\\:*?"<>|\x00-\x1f]' -or @($parts | Where-Object {
        !$_ -or $_ -match '[. ]$' -or $_ -match '^(?i:CON|PRN|AUX|NUL|COM[1-9\u00b9\u00b2\u00b3]|LPT[1-9\u00b9\u00b2\u00b3])(?:\.|$)'
    }).Count) { Stop-Installer ZIP_UNSAFE 'Unsafe archive entry name.' }
}

function Get-ExtendedLocalPath([string] $Path) {
    $full = [IO.Path]::GetFullPath($Path)
    if ($full -notmatch '^[A-Za-z]:\\') { Stop-Installer LOCAL_PATH 'A local drive is required.' }
    '\\?\' + $full
}

function Remove-OwnedScratch([string] $Path) {
    $absolute = [IO.Path]::GetFullPath($Path)
    $scratch = [IO.Path]::GetFullPath((Join-Path $script:Root 'build/scratch')) + '\'
    if (!$absolute.StartsWith($scratch, [StringComparison]::OrdinalIgnoreCase)) {
        Stop-Installer LOCAL_PATH 'Scratch path is outside the installer work folder.'
    }
    $extended = Get-ExtendedLocalPath $absolute
    if ([IO.Directory]::Exists($extended)) {
        if ([IO.File]::GetAttributes($extended) -band [IO.FileAttributes]::ReparsePoint) {
            Stop-Installer LOCAL_PATH 'Scratch link refused.'
        }
        [IO.Directory]::Delete($extended, $true)
    }
}

function New-ScratchPath {
    param([string] $Prefix = '')
    Join-Path $script:Root ('build/scratch/' + $Prefix + [guid]::NewGuid().ToString('N'))
}

