function Convert-AdbDeviceLines([string[]] $Lines) {
    foreach ($line in $Lines) {
        if ($line -notmatch '^([^\s]+)\s+(device|unauthorized|offline|recovery|sideload|bootloader)\b(.*)$') { continue }
        $serial = $Matches[1]
        $state = $Matches[2]
        $properties = $Matches[3]
        $model = if ($properties -match '\bmodel:([A-Za-z0-9_-]+)') { $Matches[1] } else { '' }
        $transport = if ($properties -match '(?:^|\s)transport_id:([1-9]\d*)(?:\s|$)') { $Matches[1] } else { $null }
        [pscustomobject]@{ Serial = $serial; State = $state; Model = $model
            TransportId = $transport
            Wireless = $serial -match '[:.]|_adb-tls-connect\b'; Emulator = $serial -match '^emulator-' }
    }
}

function Invoke-QuestAdb($Tools, $Quest, [string[]] $Arguments, [string] $Failure) {
    $target = if ($Quest.TransportId) { @('-t', $Quest.TransportId) } else { @('-s', $Quest.Serial) }
    $timeout = if ($Arguments[0] -in @('pull','install')) { 180000 } else { 10000 }
    Invoke-VerifiedAdb $Tools (@($target) + $Arguments) $Failure $timeout
}

function Get-QuestTarget($Tools, [switch] $AllowNone, [switch] $ProbeOnly) {
    $lines = Invoke-VerifiedAdb $Tools @('devices', '-l') 'ADB_DEVICES' 5000
    $visible = @(Convert-AdbDeviceLines $lines | Where-Object {
        !$_.Emulator -and !$_.Wireless
    })
    Write-RunLog "ADB candidates $($visible.Count); unauthorized $(@($visible | Where-Object State -EQ 'unauthorized').Count); offline $(@($visible | Where-Object State -EQ 'offline').Count)"
    $ready = @(
        foreach ($entry in $visible | Where-Object State -EQ 'device') {
            $model = ((Invoke-QuestAdb $Tools $entry @('shell', 'getprop', 'ro.product.model') 'ADB_MODEL') -join '').Trim()
            $maker = ((Invoke-QuestAdb $Tools $entry @('shell', 'getprop', 'ro.product.manufacturer') 'ADB_MODEL') -join '').Trim()
            if ($model -match '^(Meta[ _-]+|Oculus[ _-]+)?Quest(?:[ _-]+(?:[2-4]S?|Pro))?$' -and
                $maker -match '^(Meta|Oculus)( Platforms([, ]+Inc\.?)?| VR)?$') {
                $entry.Model = $model; $entry
            }
        }
    )
    if (!$ready.Count) {
        if (@($visible | Where-Object State -EQ 'unauthorized').Count) {
            Stop-Installer ADB_UNAUTHORIZED 'Unlock the Quest and approve USB debugging on the headset.'
        }
        if (@($visible | Where-Object State -EQ 'offline').Count) {
            Stop-Installer ADB_OFFLINE 'Quest is offline. Reconnect the data cable.'
        }
        if ($AllowNone) { return $null }
        Stop-Installer ADB_NO_QUEST 'Connect a Quest with a USB data cable and enable developer mode and USB debugging.'
    }
    if ($ready.Count -eq 1) { return $ready[0] }
    if ($ProbeOnly) { Stop-Installer ADB_MULTIPLE 'More than one Quest is connected.' }
    for ($index = 0; $index -lt $ready.Count; $index++) { Write-Host "$($index + 1) $($ready[$index].Model)" }
    $number = 0
    $answer = if ($script:GuiMode) {
        Write-InstallerEvent @{ type = 'select-device'; models = @($ready | ForEach-Object { $_.Model }) }
        [Console]::ReadLine()
    } else { Read-Host $script:Messages.selectDevice }
    if ($answer -ceq '0' -or $null -eq $answer) { Stop-Installer INSTALL_CANCELLED 'Quest selection was cancelled.' }
    if (![int]::TryParse($answer, [ref]$number) -or $number -lt 1 -or $number -gt $ready.Count) {
        Stop-Installer ADB_MULTIPLE 'Choose one Quest. Use -Device with its adb serial for non-interactive use.'
    }
    $ready[$number - 1]
}

function Get-InstalledAstroApp($Tools, $Quest, [switch] $CompareSignature) {
    $list = Invoke-QuestAdb $Tools $Quest @('shell', 'pm', 'list', 'packages', '--user', '0', $script:PackageName) 'ADB_PACKAGES'
    if ($list -cnotcontains "package:$script:PackageName") { return $null }
    $dump = (Invoke-QuestAdb $Tools $Quest @('shell', 'dumpsys', 'package', $script:PackageName) 'ADB_PACKAGES') -join "`n"
    $code = [regex]::Match($dump, '(?m)^\s*versionCode=(\d+)\b')
    $name = [regex]::Match($dump, '(?m)^\s*versionName=([^\s]+)')
    if (!$code.Success -or !$name.Success) { Stop-Installer ADB_PACKAGES 'Could not verify the installed application version.' }
    $certificate = $null
    $apkPath = $null
    if ($CompareSignature) {
        $paths = @(Invoke-QuestAdb $Tools $Quest @('shell', 'pm', 'path', '--user', '0', $script:PackageName) 'ADB_APK_PATH' |
            Where-Object { $_ -match '^package:/data/app/[A-Za-z0-9_~./=+-]+/base\.apk$' })
        if ($paths.Count -ne 1) { Stop-Installer ADB_APK_PATH 'Could not locate the base APK for installed signature verification.' }
        $apkPath = $paths[0].Substring(8)
        $scratch = New-ScratchPath
        try {
            [IO.Directory]::CreateDirectory($scratch) | Out-Null
            $base = Join-Path $scratch 'installed-base.apk'
            Invoke-QuestAdb $Tools $Quest @('pull', $apkPath, $base) 'ADB_APK_CERTIFICATE' | Out-Null
            $certificate = (Get-ApkSigner $Tools $base).Sha256
        } finally { Remove-OwnedScratch $scratch }
    }
    [pscustomobject]@{
        VersionCode = [long]$code.Groups[1].Value; VersionName = $name.Groups[1].Value
        Certificate = $certificate; ApkPath = $apkPath
    }
}

function Confirm-QuestInstallReadiness($Tools, $Quest, [long] $ApkBytes) {
    $serial = (Invoke-QuestAdb $Tools $Quest @('get-serialno') 'ADB_TARGET_CHANGED') -join ''
    if ($serial.Trim() -cne $Quest.Serial) { Stop-Installer ADB_TARGET_CHANGED 'The selected Quest connection changed.' }
    $names = @(Invoke-QuestAdb $Tools $Quest @('shell', 'ps', '-A', '-o', 'NAME') 'ADB_CAMERA_ISOLATION')
    if ($names -match '^com\.jun1wata\.astrocameravr(?:\.installertest)?:(camera|boot)\s*$') {
        Stop-Installer ADB_CAMERA_ISOLATION 'Disconnect the camera in Astro Camera VR and close the app before proceeding.'
    }
    $space = (Invoke-QuestAdb $Tools $Quest @('shell', 'df', '-k', '/data') 'ADB_STORAGE') -join [Environment]::NewLine
    $rows = [regex]::Matches($space, '(?m)^\S+[ \t]+\d+[ \t]+\d+[ \t]+(\d+)[ \t]+\d+%[ \t]+/\S*[ \t]*\r?$')
    if ($rows.Count -ne 1) { Stop-Installer ADB_STORAGE 'The Quest internal storage could not be checked.' }
    # Allow space for the staged APK, its installed copy, and runtime preparation.
    $required = 2 * $ApkBytes + 64MB
    if (([long]$rows[0].Groups[1].Value * 1KB) -lt $required) {
        Stop-Installer ADB_STORAGE_LOW 'Free space on the Quest before retrying the verified APK.'
    }
}

function Confirm-SingleUserReplacement($Tools, $Quest) {
    $thirdParty = Invoke-QuestAdb $Tools $Quest @('shell', 'pm', 'list', 'packages', '-3', '--user', '0', $script:PackageName) 'ADB_PACKAGES'
    if ($thirdParty -cnotcontains "package:$script:PackageName") {
        Stop-Installer ADB_REPLACE_SCOPE 'The installed package is not a removable app for the owner.'
    }
    $users = (Invoke-QuestAdb $Tools $Quest @('shell', 'pm', 'list', 'users') 'ADB_REPLACE_SCOPE') -join [Environment]::NewLine
    $ids = @([regex]::Matches($users, 'UserInfo\{(\d+):') | ForEach-Object { $_.Groups[1].Value })
    if ($ids -cnotcontains '0') { Stop-Installer ADB_REPLACE_SCOPE 'The Quest owner account could not be verified.' }
    foreach ($userId in $ids | Where-Object { $_ -ne '0' }) {
        $packages = Invoke-QuestAdb $Tools $Quest @('shell', 'pm', 'list', 'packages', '--user', $userId, $script:PackageName) 'ADB_REPLACE_SCOPE'
        if ($packages -ccontains "package:$script:PackageName") {
            Stop-Installer ADB_REPLACE_SCOPE 'This app is also installed for another Quest user.'
        }
    }
}

function Request-QuestReplacement($Quest, $Installed) {
    if ($script:GuiMode) {
        Write-InstallerEvent @{ type = 'phase'; phase = 'replace'; percent = 94 }
        Write-InstallerEvent @{ type = 'confirm-replace'; model = $Quest.Model; installedVersion = $Installed.VersionName }
        $answer = [Console]::ReadLine()
    } else {
        $answer = Read-Host 'Replacing Astro Camera VR can delete settings, saved images and other app data. Type REPLACE to continue'
    }
    if ($answer -cne 'REPLACE') { Stop-Installer INSTALL_CANCELLED 'Replacement was cancelled; the existing app was kept.' }
    Write-RunLog "Replacement authorized for $($Quest.Model), installed version code $($Installed.VersionCode)."
}

function Start-QuestInstallWrite {
    if ($script:GuiMode) {
        Write-InstallerEvent @{ type = 'phase'; phase = 'install'; percent = 95 }
        if ([Console]::ReadLine() -cne 'INSTALL_READY') {
            Stop-Installer INSTALL_CANCELLED 'Install did not receive the write-phase acknowledgement.'
        }
    }
}

function Install-QuestApp {
    if ($script:PackageName -cne 'com.jun1wata.astrocameravr') { Stop-Installer ADB_REPLACE_SCOPE 'Unexpected package target.' }
    $tools = Get-ToolPaths
    $apk = Get-VerifiedApk
    Write-InstallerEvent @{ type = 'apk'; path = $apk.Path; sha256 = $apk.Sha256; version = $apk.VersionName }
    Initialize-LocalAdbServer $tools
    Write-InstallerEvent @{ type = 'phase'; phase = 'quest'; percent = 92 }
    $quest = if ($script:GuiMode) { Wait-GuiQuest $tools } else { Get-QuestTarget $tools }
    if (!$quest.TransportId) { Stop-Installer ADB_TARGET_CHANGED 'The Quest connection could not be pinned. Reconnect and retry.' }
    $apkBytes = (Get-Item -LiteralPath $apk.Path).Length
    Confirm-QuestInstallReadiness $tools $quest $apkBytes
    $installed = Get-InstalledAstroApp $tools $quest -CompareSignature
    if ($installed -and $installed.VersionCode -gt $apk.VersionCode) {
        Stop-Installer ADB_DOWNGRADE 'A newer app is installed. This installer will not downgrade it.'
    }
    Write-InstallerEvent @{ type = 'quest'; state = 'ready'; model = $quest.Model; version = $installed.VersionName }
    $replace = $installed -and $installed.Certificate -cne $apk.Certificate
    if ($Command -eq 'update-all' -and $installed -and !$replace -and
        $installed.VersionCode -eq $apk.VersionCode -and $installed.VersionName -ceq $apk.VersionName) {
        Write-RunLog 'Quest already has the latest verified version.'
        return 'current'
    }
    if ($replace) {
        Confirm-SingleUserReplacement $tools $quest
        Request-QuestReplacement $quest $installed
        # The selected transport ID is used for every recheck and write. A USB reconnect invalidates it.
        Confirm-QuestInstallReadiness $tools $quest $apkBytes
        Confirm-SingleUserReplacement $tools $quest
        $current = Get-InstalledAstroApp $tools $quest -CompareSignature
        if (!$current -or $current.Certificate -cne $installed.Certificate -or
            $current.VersionCode -ne $installed.VersionCode -or $current.ApkPath -cne $installed.ApkPath) {
            Stop-Installer ADB_TARGET_CHANGED 'The existing app changed while approval was pending.'
        }
    } elseif ($Command -eq 'update-all' -and !$installed) {
        Stop-Installer ADB_UPDATE_MISSING 'There is no installed Astro Camera VR to update. Use Install.'
    }
    $lockedApk = [IO.File]::Open($apk.Path, 'Open', 'Read', 'Read')
    try {
        Confirm-Hash $apk.Path $apk.Sha256 'verified release APK'
        Start-QuestInstallWrite
        if ($replace) {
            $removed = Invoke-QuestAdb $tools $quest @('shell', 'pm', 'uninstall', '--user', '0', '--versionCode',
                ([string]$installed.VersionCode), $script:PackageName) 'ADB_REMOVE'
            if ($removed -cnotcontains 'Success') { Stop-Installer ADB_REMOVE 'The Quest did not confirm replacement removal.' }
            Write-RunLog 'Prior app removed for the selected Quest owner.'
        }
        $arguments = @('install', '--user', '0')
        if ($installed -and !$replace) { $arguments += '-r' }
        $failure = if ($replace) { 'ADB_INSTALL_AFTER_REPLACE' } else { 'ADB_INSTALL' }
        $result = Invoke-QuestAdb $tools $quest ($arguments + $apk.Path) $failure
        if ($result -cnotcontains 'Success') { Stop-Installer $failure 'ADB did not report successful installation.' }
    } finally { $lockedApk.Dispose() }
    $verified = Get-InstalledAstroApp $tools $quest -CompareSignature
    if (!$verified -or $verified.Certificate -ne $apk.Certificate -or $verified.VersionCode -ne $apk.VersionCode -or
        $verified.VersionName -cne $apk.VersionName) {
        Stop-Installer ADB_POST_VERIFY 'Installed certificate or version could not be verified.'
    }
    Write-RunLog "Quest install verified; version $($apk.VersionCode), certificate SHA-256 $($apk.Certificate)"
    Write-InstallerEvent @{ type = 'quest'; state = 'ready'; model = $quest.Model; version = $verified.VersionName }
    'installed' 
}


function Get-QuestConnectionStatus {
    try { $tools = Get-ToolPaths }
    catch {
        if ($_.Exception.Message -notmatch '^\[(FILE_MISSING|HASH_MISMATCH)\]') { throw }
        Write-InstallerEvent @{ type = 'quest'; state = 'tools-needed' }
        return
    }
    try {
        Initialize-LocalAdbServer $tools -QuietPhase
        $quest = Get-QuestTarget $tools -AllowNone -ProbeOnly
        $state = if ($quest) { 'ready' } else { 'ADB_NO_QUEST' }
        $installed = if ($quest) { Get-InstalledAstroApp $tools $quest }
        Write-InstallerEvent @{ type = 'quest'; state = $state; model = $quest.Model; version = $installed.VersionName }
        if (!$script:GuiMode) { Write-Output $state }
    } catch {
        $state = [regex]::Match($_.Exception.Message, '^\[([A-Z_]+)\]').Groups[1].Value
        if (!$state) { $state = 'ADB_SERVER' }
        Write-InstallerEvent @{ type = 'quest'; state = $state }
        if (!$script:GuiMode) { Write-Output $state }
    }
}

function Wait-GuiQuest($tools) {
    $wait = [Diagnostics.Stopwatch]::StartNew()
    $previousState = ''
    do {
        try {
            $quest = Get-QuestTarget $tools
            Write-InstallerEvent @{ type = 'quest'; state = 'ready'; model = $quest.Model }
            return $quest
        } catch {
            $state = [regex]::Match($_.Exception.Message, '^\[([A-Z_]+)\]').Groups[1].Value
            if ($state -notin @('ADB_NO_QUEST','ADB_UNAUTHORIZED','ADB_OFFLINE','ADB_MODEL') -or $wait.ElapsedMilliseconds -ge 90000) { throw }
            if ($state -ne $previousState) {
                Write-RunLog "Quest wait state=$state; elapsedMs=$($wait.ElapsedMilliseconds)"
                $displayState = if ($state -eq 'ADB_MODEL') { 'ADB_NO_QUEST' } else { $state }
                Write-InstallerEvent @{ type = 'quest'; state = $displayState }
                $phase = if ($state -eq 'ADB_UNAUTHORIZED') { 'usb-authorization' } else { 'quest' }
                Write-InstallerEvent @{ type = 'phase'; phase = $phase; percent = 92 }
                $previousState = $state
            }
            Start-Sleep -Milliseconds ([Math]::Min(2000, [Math]::Max(0, 90000 - $wait.ElapsedMilliseconds)))
        }
    } while ($true)
}
