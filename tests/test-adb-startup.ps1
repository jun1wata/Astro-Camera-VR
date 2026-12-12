param([Parameter(Mandatory)][string]$Dll,[Parameter(Mandatory)][string]$Adb,
      [Parameter(Mandatory)][string]$Output)
$ErrorActionPreference='Stop'
$source=Split-Path -Parent $PSScriptRoot
. (Join-Path $source 'installer/Core.ps1')
. (Join-Path $source 'installer/Quest.ps1')
. (Join-Path $source 'installer/AdbServer.ps1')
Add-Type -Path $Dll
[IO.Directory]::CreateDirectory($Output) | Out-Null
$script:LogFile=Join-Path $Output 'sanitized-engine.log'
$script:PackageName='com.jun1wata.astrocameravr'
$tools=@{Adb=$Adb}

function Check($Condition,[string]$Failure) {
    if (!$Condition) { throw $Failure }
}
function ExpectError([string]$Code,[scriptblock]$Action) {
    try { & $Action | Out-Null }
    catch {
        if (!$_.Exception.Message.StartsWith("[$Code] ")) { throw }
        "PASS $Code"
        return
    }
    throw "Expected $Code"
}
function Get-FreePort {
    $l=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
    try { $l.Start(); $l.LocalEndpoint.Port } finally { $l.Stop() }
}

$oldPort=Get-FreePort
. ([ScriptBlock]::Create([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'fixtures/AdbPrecheckLegacy.ps1')).Replace('5037',[string]$oldPort)))
$old= [Diagnostics.Stopwatch]::StartNew()
try { Confirm-LocalAdbServerVersion; "Legacy precheck allowed empty loopback; elapsedMs=$($old.ElapsedMilliseconds)" }
catch { "Legacy precheck: $($_.Exception.Message); elapsedMs=$($old.ElapsedMilliseconds)" }
$socket=[Net.Sockets.TcpClient]::new()
$slow=[Diagnostics.Stopwatch]::StartNew()
try {
    try {
        if (!$socket.ConnectAsync([Net.IPAddress]::Loopback,$oldPort).Wait(6000)) { 'Cold connect exceeded six seconds' }
    } catch { "Cold connect completed with $($_.Exception.GetBaseException().SocketErrorCode); elapsedMs=$($slow.ElapsedMilliseconds)" }
} finally { $socket.Dispose() }
$fast=[Diagnostics.Stopwatch]::StartNew()
Check ((Get-LocalAdbServerState $oldPort) -eq 'absent') 'Empty port was not classified as absent'
"PASS empty local port classified separately; elapsedMs=$($fast.ElapsedMilliseconds)"

$port=Get-FreePort
$env:ANDROID_USER_HOME=Join-Path $Output 'isolated-adb-identity'
$null=New-Item -ItemType Directory -Path $env:ANDROID_USER_HOME -Force
$env:ADB_LOCAL_TRANSPORT_MAX_PORT='0'
$env:ADB_MDNS_AUTO_CONNECT='0'
$env:ADB_SERVER_SOCKET=$null
$env:ANDROID_ADB_SERVER_PORT=$null
$script:launches=0
function Start-LocalAdbProcess($Tools,[int]$Port) {
    $script:launches++
    [AstroRelease.AdbServerProcess]::Start($Tools.Adb,$Port,'Astro-Stage1074-Host-Fixture-No-Device')
}
try {
    $time=[Diagnostics.Stopwatch]::StartNew()
    Initialize-LocalAdbServer $tools $port -QuietPhase
    Check ($script:launches -eq 1) 'Cold start did not launch exactly once'
    Check ((Get-LocalAdbServerState $port) -eq 'ready') 'Verified ADB did not become reachable'
    $list=[AstroRelease.AdbCommand]::Run($Adb,@('-H','127.0.0.1','-P',[string]$port,'devices','-l'),5000)
    Check ($list.ExitCode -eq 0 -and @(Convert-AdbDeviceLines $list.Output).Count -eq 0) 'Isolated ADB did not give the expected empty list'
    "PASS real verified ADB cold start and devices -l with isolated empty transport; elapsedMs=$($time.ElapsedMilliseconds)"
    Initialize-LocalAdbServer $tools $port -QuietPhase
    Check ($script:launches -eq 1) 'A working ADB server was restarted'
    'PASS real verified ADB server reused'
} finally {
    if ($script:launches -eq 1 -and (Get-LocalAdbServerState $port) -eq 'ready') {
        # This port was allocated solely to the one-device test server above.
        [AstroRelease.AdbCommand]::Run($Adb,@('-H','127.0.0.1','-P',[string]$port,'kill-server'),3000) | Out-Null
    }
}

Add-Type -Path (Join-Path $PSScriptRoot 'fixtures/AdbSocketFixture.cs')
foreach ($entry in @(@{reply='NOPE';state='port-conflict';code='ADB_PORT_CONFLICT'},
                     @{reply='OKAY0004002a';state='version-conflict';code='ADB_VERSION_CONFLICT'},
                     @{reply='';state='unresponsive';code='ADB_SERVER'},
                     @{reply='OKAY00040029';state='ready';code=''})) {
    $fixture=[AdbSocketFixture]::new($entry.reply)
    try {
        Check ((Get-LocalAdbServerState $fixture.Port) -ceq $entry.state) "Bad probe classification $($entry.state)"
        if ($entry.code) { ExpectError $entry.code { Initialize-LocalAdbServer $tools $fixture.Port -QuietPhase } }
        else { Initialize-LocalAdbServer $tools $fixture.Port -QuietPhase; 'PASS fragmented ready response' }
        Check ($script:launches -eq 1) 'Installer launched over an existing listener'
    } finally { $fixture.Dispose() }
}

$script:states=[Collections.Generic.Queue[string]]::new()
foreach ($state in 'absent','absent','absent','unresponsive','ready') { $script:states.Enqueue($state) }
$script:retries=0
function Get-LocalAdbServerState { if ($script:states.Count) { $script:states.Dequeue() } else { 'absent' } }
function Start-LocalAdbProcess {
    $script:retries++
    $code = if ($script:alwaysExit -or $script:retries -eq 1) { 17 } else { $null }
    $object=[pscustomobject]@{ExitCode=$code}
    Add-Member -InputObject $object -MemberType ScriptMethod -Name Dispose -Value {}
    $object
}
Initialize-LocalAdbServer $tools -QuietPhase
Check ($script:retries -eq 2) 'Early exit did not allow exactly one retry'
'PASS early startup exit recorded and one safe retry'
$script:retries=0
$script:alwaysExit=$true
ExpectError ADB_START { Initialize-LocalAdbServer $tools -QuietPhase }
Check ($script:retries -eq 2) 'Failed startup exceeded two attempts'
'PASS failed startup bounded retry count'

function Get-LocalAdbServerState { 'ready' }
$script:deviceLines=@()
$script:commandExit=0
function Get-AdbCommandResult($Tools,$Arguments,$TimeoutMs) {
    $output = if ($Arguments[-1] -eq '-l') { $script:deviceLines }
              elseif ($Arguments[-1] -eq 'ro.product.manufacturer') { @('Meta') }
              elseif ($Arguments[-1] -eq 'ro.product.model') { @('Quest 3') }
    [pscustomobject]@{ExitCode=$script:commandExit; Output=$output}
}
ExpectError ADB_NO_QUEST { Get-QuestTarget $tools }
$script:deviceLines=@('fixture123 unauthorized usb:1 transport_id:3')
ExpectError ADB_UNAUTHORIZED { Get-QuestTarget $tools }
$script:deviceLines=@('fixture123 offline usb:1 transport_id:3')
ExpectError ADB_OFFLINE { Get-QuestTarget $tools }
$script:deviceLines=@('fixture123 device usb:1 transport_id:3')
$quest=Get-QuestTarget $tools
Check ($quest.TransportId -eq '3' -and $quest.Model -eq 'Quest 3') 'Verified Quest was not identified'
'PASS device state pins the Quest transport'
$script:deviceLines+= 'fixture456 device usb:2 transport_id:4'
ExpectError ADB_MULTIPLE { Get-QuestTarget $tools -ProbeOnly }
$script:commandExit=1
ExpectError ADB_TARGET_CHANGED { Invoke-QuestAdb $tools $quest @('get-serialno') 'ADB_TARGET_CHANGED' }
$script:commandExit=$null
ExpectError ADB_DEVICES { Get-QuestTarget $tools }
'PASS disconnect and bounded client failure'
$script:Sequence=[Collections.Generic.Queue[string]]::new()
$script:Sequence.Enqueue('fixture123 unauthorized usb:1 transport_id:3')
$script:Sequence.Enqueue('fixture123 device usb:1 transport_id:3')
$script:events=[Collections.Generic.List[object]]::new()
function Get-AdbCommandResult($Tools,$Arguments,$TimeoutMs) {
    $output=if ($Arguments[-1] -eq '-l') { @($script:Sequence.Dequeue()) }
        elseif ($Arguments[-1] -eq 'ro.product.manufacturer') { @('Meta') } else { @('Quest 3') }
    [pscustomobject]@{ExitCode=0; Output=$output}
}
function Write-InstallerEvent($Event) { $script:events.Add($Event) }
$quest=Wait-GuiQuest $tools
Check ($quest.TransportId -eq '3') 'Authorization wait did not advance'
Check (@($script:events|Where-Object phase -EQ 'usb-authorization').Count -eq 1) 'Authorization transition not emitted'
'PASS USB authorization is a separate wait and advances on approval'

Write-RunLog 'Trusted {release-version}; Installer {installer-version}; other endpoint 192.0.2.25; test@example.org; C:\Users\fixture\secret' -VerifiedReleaseVersion '0.2.9.2-stage2.9.2' -VerifiedInstallerVersion '1.0.7.4'
$redacted=[IO.File]::ReadAllText($script:LogFile)
Check ($redacted.Contains('0.2.9.2-stage2.9.2') -and $redacted.Contains('36.0.0-13206524') -and $redacted.Contains('Installer 1.0.7.4')) 'Version text not retained'
Check (!$redacted.Contains('192.0.2.25') -and !$redacted.Contains('fixture123') -and !$redacted.Contains('test@example.org') -and !$redacted.Contains('C:\Users\fixture')) 'Log leaked sensitive fixture input'
'PASS structured version logging and redaction'
