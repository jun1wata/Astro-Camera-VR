function Get-LocalAdbServerState([int] $Port = 5037) {
    # On Windows, connecting to an unused port can outlast a short ConnectAsync timeout.
    # Consult the listener table before probing the ADB protocol.
    $listeners = $null
    try { $listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() }
    catch [Net.NetworkInformation.NetworkInformationException] { }
    if ($null -ne $listeners -and !($listeners | Where-Object Port -EQ $Port)) { return 'absent' }
    $socket = [Net.Sockets.TcpClient]::new()
    try {
        $connect = $socket.ConnectAsync([Net.IPAddress]::Loopback, $Port)
        try {
            if (!$connect.Wait(600)) { return 'unresponsive' }
        } catch {
            $cause = $_.Exception.GetBaseException()
            if ($cause -is [Net.Sockets.SocketException] -and $cause.SocketErrorCode -eq 'ConnectionRefused') {
                if ($null -eq $listeners) { return 'absent' }
                return 'unresponsive'
            }
            return 'unresponsive'
        }
        $stream = $socket.GetStream()
        $stream.WriteTimeout = 600
        $request = [Text.Encoding]::ASCII.GetBytes('000chost:version')
        $stream.Write($request, 0, $request.Length)
        $response = [byte[]]::new(12)
        $offset = 0
        $watch = [Diagnostics.Stopwatch]::StartNew()
        while ($offset -lt $response.Length) {
            $left = 750 - [int]$watch.ElapsedMilliseconds
            if ($left -le 0) { return 'unresponsive' }
            $read = $stream.ReadAsync($response, $offset, $response.Length - $offset)
            if (!$read.Wait($left)) { return 'unresponsive' }
            if (!$read.Result) { return 'port-conflict' }
            $offset += $read.Result
            if ($offset -ge 4 -and [Text.Encoding]::ASCII.GetString($response, 0, 4) -cne 'OKAY') { return 'port-conflict' }
        }
        $reply = [Text.Encoding]::ASCII.GetString($response)
        if ($reply -cnotmatch '^OKAY0004([0-9a-fA-F]{4})$') { return 'port-conflict' }
        if ([Convert]::ToInt32($Matches[1], 16) -ne 41) { return 'version-conflict' }
        'ready'
    } catch {
        'unresponsive'
    } finally { $socket.Dispose() }
}

function Stop-AdbForServerState([string] $State) {
    switch ($State) {
        'port-conflict' { Stop-Installer ADB_PORT_CONFLICT 'A non-ADB application is listening on port 5037.' }
        'version-conflict' { Stop-Installer ADB_VERSION_CONFLICT 'The running ADB server uses a different protocol version.' }
        'unresponsive' { Stop-Installer ADB_SERVER 'The process on port 5037 did not answer the ADB probe.' }
        default { Stop-Installer ADB_SERVER 'The local ADB server is not listening.' }
    }
}

function Get-AdbCommandResult($Tools, [string[]] $Arguments, [int] $TimeoutMs) {
    [AstroRelease.AdbCommand]::Run($Tools.Adb, $Arguments, $TimeoutMs)
}

function Invoke-VerifiedAdb($Tools, [string[]] $Arguments, [string] $Failure, [int] $TimeoutMs = 15000) {
    # adb clients can try to restart an incompatible server; validate before each call.
    $state = Get-LocalAdbServerState
    if ($state -ne 'ready') {
        if ($state -eq 'absent' -and $Failure -ne 'ADB_DEVICES') {
            Stop-Installer $Failure 'The selected ADB connection is no longer available.'
        }
        Stop-AdbForServerState $state
    }
    $watch = [Diagnostics.Stopwatch]::StartNew()
    try { $result = Get-AdbCommandResult $Tools (@('-H','127.0.0.1','-P','5037') + $Arguments) $TimeoutMs }
    catch {
        Write-RunLog "ADB client failed to launch; stage=$Failure"
        Stop-Installer $Failure 'The verified ADB client could not run.'
    }
    if ($null -eq $result.ExitCode) {
        Write-RunLog "ADB client timed out; stage=$Failure; elapsedMs=$($watch.ElapsedMilliseconds)"
        Stop-Installer $Failure 'The ADB client exceeded its response deadline.'
    }
    if ($result.ExitCode -ne 0) {
        Write-RunLog "ADB client failed; stage=$Failure; exitCode=$($result.ExitCode); elapsedMs=$($watch.ElapsedMilliseconds)"
        Stop-Installer $Failure "ADB client exited with code $($result.ExitCode)."
    }
    $result.Output
}

function Start-LocalAdbProcess($Tools, [int] $Port) {
    [AstroRelease.AdbServerProcess]::Start($Tools.Adb, $Port, $null)
}

function Initialize-LocalAdbServer($Tools, [int] $Port = 5037, [switch] $QuietPhase) {
    $version = try { Get-AdbCommandResult $Tools @('version') 3000 }
               catch { Stop-Installer ADB_START 'Windows could not run the verified ADB executable.' }
    $revision = @($version.Output | Where-Object { $_ -cmatch '^Version \d+\.\d+\.\d+-\d+$' })
    $bridge = @($version.Output | Where-Object { $_ -cmatch '^Android Debug Bridge version \d+\.\d+\.\d+$' })
    if ($version.ExitCode -ne 0 -or $revision.Count -ne 1 -or $bridge.Count -ne 1) {
        Write-RunLog "ADB version check failed; exitCode=$($version.ExitCode)"
        Stop-Installer ADB_START 'The verified ADB client did not report its version.'
    }
    Write-RunLog "$($bridge[0]); Platform-Tools $($revision[0].Substring(8))."

    $state = Get-LocalAdbServerState $Port
    Write-RunLog "ADB server initial state=$state"
    if ($state -eq 'ready') { return }

    if ($state -eq 'unresponsive') {
        if (!$QuietPhase) { Write-InstallerEvent @{ type='phase'; phase='adb-ready'; percent=91 } }
        $wait = [Diagnostics.Stopwatch]::StartNew()
        do {
            Start-Sleep -Milliseconds 250
            $state = Get-LocalAdbServerState $Port
        } while ($state -eq 'unresponsive' -and $wait.ElapsedMilliseconds -lt 3500)
        Write-RunLog "ADB existing listener check=$state; elapsedMs=$($wait.ElapsedMilliseconds)"
        if ($state -eq 'ready') { return }
    }

    for ($attempt = 1; $attempt -le 2; $attempt++) {
        if ($state -ne 'absent') { Stop-AdbForServerState $state }
        if (!$QuietPhase -and $attempt -eq 1) { Write-InstallerEvent @{ type='phase'; phase='adb-start'; percent=90 } }
        $elapsed = [Diagnostics.Stopwatch]::StartNew()
        try { $server = Start-LocalAdbProcess $Tools $Port }
        catch {
            $cause = $_.Exception.GetBaseException()
            $native = if ($cause -is [ComponentModel.Win32Exception]) { $cause.NativeErrorCode } else { 'unknown' }
            Write-RunLog "ADB start failed; attempt=$attempt; win32=$native; elapsedMs=$($elapsed.ElapsedMilliseconds)"
            Stop-Installer ADB_START 'Windows could not start the verified ADB server.'
        }
        try {
            if (!$QuietPhase) { Write-InstallerEvent @{ type='phase'; phase='adb-ready'; percent=91 } }
            do {
                $state = Get-LocalAdbServerState $Port
                $serverExit = $server.ExitCode
                if ($state -eq 'ready' -or $state -in @('version-conflict','port-conflict') -or $null -ne $serverExit) { break }
                Start-Sleep -Milliseconds 250
            } while ($elapsed.ElapsedMilliseconds -lt 6000)
            $exitLabel = if ($null -eq $serverExit) { 'running' } else { [string]$serverExit }
            Write-RunLog "ADB start result=$state; attempt=$attempt; process=$exitLabel; elapsedMs=$($elapsed.ElapsedMilliseconds)"
            if ($state -eq 'ready') { return }
            if ($state -in @('version-conflict','port-conflict')) { Stop-AdbForServerState $state }
            if ($null -eq $serverExit) {
                Stop-Installer ADB_SERVER 'ADB started but did not answer before the readiness deadline.'
            }
        } finally { $server.Dispose() }

        Start-Sleep -Milliseconds 400
        $state = Get-LocalAdbServerState $Port
        if ($state -eq 'ready') { return }
    }
    if ($state -ne 'absent') { Stop-AdbForServerState $state }
    Stop-Installer ADB_START 'The verified ADB server exited before becoming ready. See the startup result in the log.'
}
