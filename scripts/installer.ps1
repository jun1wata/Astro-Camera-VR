[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('check','all','update-all','download-only','install','quest-status')]
    [string] $Command = 'check',
    [string] $WorkDirectory = (Join-Path $env:LOCALAPPDATA 'AstroCameraVR-Lite'),
    [switch] $GuiMode,
    [ValidateSet('ja','en')][string] $Language = 'ja'
)
$ErrorActionPreference = 'Stop'
$script:GuiMode = $GuiMode.IsPresent
if ($script:GuiMode) {
    [Console]::InputEncoding = New-Object Text.UTF8Encoding
    [Console]::OutputEncoding = New-Object Text.UTF8Encoding
    if ([Console]::ReadLine() -cne 'READY') { exit 2 }
}
$script:Project = Split-Path -Parent $PSScriptRoot
. (Join-Path $script:Project 'installer/Core.ps1')
. (Join-Path $script:Project 'installer/Release.ps1')
. (Join-Path $script:Project 'installer/Quest.ps1')
. (Join-Path $script:Project 'installer/AdbServer.ps1')
$script:Trust = Read-JsonFile (Join-Path $script:Project 'config/release-trust.json')
$script:AdbLock = Read-JsonFile (Join-Path $script:Project 'config/adb.lock.json')
$script:PackageName = $script:Trust.packageName
$script:Root = [IO.Path]::GetFullPath($WorkDirectory).TrimEnd('\')
$script:WorkRoot = $script:Root
$script:Messages = @{ selectDevice = 'Choose a Quest, or enter 0 to cancel' }
$lockStream = $null
$status = 0
$outcome = 'checked'
try {
    if ([Environment]::OSVersion.Version.Build -lt 22000 -or $env:PROCESSOR_ARCHITECTURE -cne 'AMD64' -or
        $env:PROCESSOR_ARCHITEW6432) {
        Stop-Installer WINDOWS_UNSUPPORTED 'Windows 11 x64 is required.'
    }
    if ($script:Root -notmatch '^[A-Za-z]:\\[^\\]' -or
        ($script:Root + '\').StartsWith($script:Project + '\', [StringComparison]::OrdinalIgnoreCase) -or
        ($script:Project + '\').StartsWith($script:Root + '\', [StringComparison]::OrdinalIgnoreCase)) {
        Stop-Installer LOCAL_PATH 'Use a local cache directory separate from the engine.'
    }
    for ($p = [IO.DirectoryInfo]$script:Root; $p -ne $null; $p = $p.Parent) {
        if ($p.Exists -and ($p.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            Stop-Installer LOCAL_PATH 'The cache must use a local path without links.'
        }
    }
    [IO.Directory]::CreateDirectory($script:Root) | Out-Null
    $lockPath = Join-Path $script:Root 'installer.lock'
    Assert-LocalRegularFile $lockPath
    try { $lockStream = [IO.File]::Open($lockPath, 'OpenOrCreate', 'ReadWrite', 'None') }
    catch [IO.IOException] { Stop-Installer INSTALLER_BUSY 'Another Installer operation is using the cache.' }
    foreach ($relative in @('downloads','adb','build','build/scratch','apk','logs','manifests')) {
        $directory = [IO.Directory]::CreateDirectory((Join-Path $script:Root $relative))
        if ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            Stop-Installer LOCAL_PATH 'The cache must use a local path without links.'
        }
    }
    $script:LogFile = Join-Path $script:Root ('logs/' + (Get-Date -Format 'yyyyMMdd-HHmmssfff') + "-$Command.log")
    Assert-LocalRegularFile $script:LogFile
    Add-Type -Path (Join-Path $script:Project 'installer/ReleaseSupport.dll')
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    # Use the local ADB server and default Android debugging identity.
    foreach ($name in @('ADB_SERVER_SOCKET','ANDROID_ADB_SERVER_PORT','ANDROID_ADB_SERVER_ADDRESS','ANDROID_SERIAL',
                       'ADB_VENDOR_KEYS','ADB_LIBUSB','ADB_MDNS_OPENSCREEN','ANDROID_USER_HOME','ANDROID_SDK_HOME')) {
        Remove-Item -LiteralPath "Env:$name" -ErrorAction SilentlyContinue
    }
    $env:PATH = (Join-Path $env:SystemRoot 'System32') + ';' + $env:SystemRoot
    Write-RunLog "Lightweight Installer {installer-version}: $Command." -VerifiedInstallerVersion $script:Trust.installerVersion
    if ($Command -in @('all','update-all','download-only','install','check')) {
        Write-InstallerEvent @{ type = 'phase'; phase = 'environment'; percent = 3 }
        $space = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($script:Root)).AvailableFreeSpace
        $required = if ($Command -eq 'download-only') { 96MB } else { 192MB }
        Write-InstallerEvent @{ type = 'capacity'; bytes = $required; free = $space }
        if ($space -lt $required) { Stop-Installer DISK_SPACE 'Insufficient Windows drive free space.' }
    }
    if ($Command -in @('all','update-all','download-only')) { Receive-StableRelease }
    if ($Command -in @('all','update-all','install')) {
        $apk = Get-VerifiedApk
        Write-InstallerEvent @{ type = 'apk'; path = $apk.Path; sha256 = $apk.Sha256; version = $apk.VersionName }
        try { Get-ToolPaths | Out-Null }
        catch {
            if ($_.Exception.Message -notmatch '^\[(FILE_MISSING|HASH_MISMATCH)\]') { throw }
            $url = 'https://developer.android.com/tools/releases/platform-tools'
            $consent = Join-Path $script:Root 'manifests/platform-tools-terms.json'
            Assert-LocalRegularFile $consent
            if (![IO.File]::Exists($consent) -or (Read-JsonFile $consent).url -cne $url) {
                if (!$script:GuiMode) { Stop-Installer ADB_TERMS 'Open the GUI to review the Google Platform-Tools terms.' }
                Write-InstallerEvent @{ type = 'confirm-adb-terms' }
                if ([Console]::ReadLine() -cne 'ACCEPT_ADB_TERMS') {
                    Stop-Installer INSTALL_CANCELLED 'Platform-Tools terms were declined.'
                }
                Write-JsonFile $consent @{ url = $url; acceptedUtc = [DateTime]::UtcNow.ToString('o') }
            }
            Initialize-Adb -Agreed
        }
        $outcome = Install-QuestApp
    }
    if ($Command -eq 'download-only') { $outcome = 'downloaded' }
    if ($Command -eq 'quest-status') { Get-QuestConnectionStatus }
    Write-RunLog "Completed: $Command ($outcome)"
    Write-InstallerEvent @{ type = 'complete'; command = $Command; percent = 100; outcome = $outcome }
} catch {
    $message = $_.Exception.Message
    $code = [regex]::Match($message, '^\[([A-Z_]+)\]').Groups[1].Value
    if (!$code) { $code = 'HOST_ERROR' }
    Write-RunLog "Failed: $message"
    Write-InstallerEvent @{ type = 'error'; code = $code }
    if (!$script:GuiMode) { [Console]::Error.WriteLine((Protect-LogText $message)) }
    $status = if ($code -eq 'INSTALL_CANCELLED') { 3 } else { 1 }
} finally {
    if ($lockStream) { $lockStream.Dispose() }
}
exit $status