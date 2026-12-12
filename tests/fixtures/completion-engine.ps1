param([string]$Command, [string]$WorkDirectory, [string]$Language, [switch]$GuiMode,
      [string]$Adb, [int]$Port, [string]$Mode = 'success')
$ErrorActionPreference = 'Stop'
if (!$GuiMode -or [Console]::ReadLine() -cne 'READY') { exit 2 }
function Emit($message) {
    [Console]::Out.WriteLine('@@ASTRO@@' + ($message | ConvertTo-Json -Compress))
}
if ($Command -ceq 'download-only') {
    Emit @{ type='release'; version='0.2.9.1-stage2.9.1' }
    Emit @{ type='phase'; phase='verify'; percent=81 }
    Emit @{ type='apk'; version='0.2.9.1-stage2.9.1' }
    Emit @{ type='complete'; command=$Command; percent=100; outcome='downloaded' }
    exit 0
}
if ($Command -in @('all','update-all')) {
    Emit @{ type='phase'; phase='adb-start'; percent=90 }
    Emit @{ type='phase'; phase='adb-ready'; percent=91 }
    Emit @{ type='quest'; state='ADB_UNAUTHORIZED' }
    Emit @{ type='phase'; phase='usb-authorization'; percent=92 }
    Start-Sleep -Milliseconds 500
}
Emit @{ type='phase'; phase='install'; percent=95 }
if ([Console]::ReadLine() -cne 'INSTALL_READY') { exit 3 }
Start-Sleep -Milliseconds 350
$env:ADB_SERVER_SOCKET=$null
$env:ADB_LOCAL_TRANSPORT_MAX_PORT='0'
$env:ADB_MDNS_AUTO_CONNECT='0'
$env:ANDROID_USER_HOME=$WorkDirectory
$ErrorActionPreference='Continue'
& $Adb -P $Port --one-device 'Astro-Completion-Regression-No-Device' start-server 2>&1 |
    ForEach-Object { Emit @{ type='log'; message=$_.ToString() } }
if ($LASTEXITCODE -ne 0) { exit 4 }
[IO.File]::WriteAllText((Join-Path $WorkDirectory 'adb-fixture-started.txt'), [string]$Port)
$ErrorActionPreference='Stop'
if ($Mode -ceq 'cancelled') { Emit @{ type='cancelled' }; exit 3 }
if ($Mode -ceq 'missing') { exit 0 }
if ($Mode -ceq 'wrong-command') { Emit @{ type='complete'; command='different'; percent=100; outcome='installed' }; exit 0 }
Emit @{ type='complete'; command=$Command; percent=100; outcome='installed' }
if ($Mode -ceq 'nonzero') { exit 7 }
exit 0
