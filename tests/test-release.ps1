
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Verifier,[Parameter(Mandatory)][string]$ApkPath,
      [Parameter(Mandatory)][string]$OtherApk,[Parameter(Mandatory)][string]$AdbZip,
      [Parameter(Mandatory)][string]$Work)
$ErrorActionPreference = 'Stop'
$script:Project = Split-Path -Parent $PSScriptRoot
$script:Root = [IO.Path]::GetFullPath($Work)
$script:WorkRoot = $script:Root
foreach ($part in @('logs','build/scratch','apk','manifests','downloads','adb','mock')) {
    [IO.Directory]::CreateDirectory((Join-Path $script:Root $part)) | Out-Null
}
$script:LogFile = Join-Path $script:Root 'logs/fixture.log'
. (Join-Path $script:Project 'installer/Core.ps1')
. (Join-Path $script:Project 'installer/Release.ps1')
. (Join-Path $script:Project 'installer/Quest.ps1')
Add-Type -Path $Verifier
$script:Trust = Read-JsonFile (Join-Path $script:Project 'config/release-trust.json')
$script:AdbLock = Read-JsonFile (Join-Path $script:Project 'config/adb.lock.json')
$script:PackageName=$script:Trust.packageName
function ExpectError([string] $Code,[scriptblock] $Action) {
    try { & $Action | Out-Null }
    catch {
        if ($_.Exception.Message -notmatch ('^\[' + $Code + '\]')) { throw }
        Write-Output "PASS rejects $Code"
        return
    }
    throw "Expected $Code"
}
$officialPin=$script:Trust.certificateSha256
$script:Trust.certificateSha256=''
ExpectError RELEASE_TRUST_PENDING { Confirm-ReleaseTrust }
$script:Trust.certificateSha256=$officialPin
$real = [AstroRelease.Apk]::Verify($ApkPath)
if ($real.Certificate -cne $officialPin) { throw 'APK is missing the formal certificate' }
$tag='v'+$real.VersionName.Split('-')[0]
$file="Astro-Camera-VR_$tag.apk"
$approved = [pscustomobject]@{ schema=1; packageName=$script:Trust.packageName; versionName=$real.VersionName
    versionCode=$real.VersionCode; file=$file; bytes=(Get-Item -LiteralPath $ApkPath).Length; sha256=(Get-Sha256 $ApkPath)
    certificateSha256=$real.Certificate; minimumInstaller='1.0.7'; androidAbi='arm64-v8a'; tag=$tag }
$checked = Confirm-ReleaseApk $approved $ApkPath
if ($checked.VersionCode -ne $real.VersionCode) { throw 'Unexpected manifest version' }
'PASS signed APK integrity, fingerprint pin, version and package.'
$invalid = Join-Path $script:Root 'mock/tampered.apk'
[byte[]]$copy = [IO.File]::ReadAllBytes($ApkPath)
$copy[300] = $copy[300] -bxor 1
[IO.File]::WriteAllBytes($invalid,$copy)
ExpectError HASH_MISMATCH { Confirm-ReleaseApk $approved $invalid }
$wrong = $approved.PSObject.Copy()
$wrong.sha256 = Get-Sha256 $invalid
ExpectError APK_SIGNATURE { Confirm-ReleaseApk $wrong $invalid }
$wrong = $approved.PSObject.Copy()
$wrong.sha256 = Get-Sha256 $OtherApk
$wrong.bytes = (Get-Item -LiteralPath $OtherApk).Length
ExpectError APK_CERTIFICATE { Confirm-ReleaseApk $wrong $OtherApk }
$wrong = $approved.PSObject.Copy()
$wrong.versionCode=$real.VersionCode+1
if ($real.VersionName -in @('0.2.10.31-qhy-raw16-trial','0.2.11.0')) {
    ExpectError RELEASE_METADATA { Confirm-ReleaseApk $wrong $ApkPath }
    $wrong.versionName=$real.VersionName.Split('-')[0] + '-stage' + $real.VersionName.Split('-')[0].Substring(2)
}
ExpectError APK_VERSION { Confirm-ReleaseApk $wrong $ApkPath }
$wrong.versionCode=37
ExpectError RELEASE_METADATA { Confirm-ReleaseApk $wrong $ApkPath }
$wrong = $approved.PSObject.Copy()
$wrong.packageName='example.invalid'
ExpectError RELEASE_METADATA { Confirm-ReleaseApk $wrong $ApkPath }
$wrong = $approved.PSObject.Copy()
$wrong.versionName='0.2.10.31-arbitrary-trial'
ExpectError RELEASE_METADATA { Confirm-ReleaseMetadata $wrong }

$mockMeta=Join-Path $script:Root 'mock/release-manifest.json'
$mockApi=Join-Path $script:Root 'mock/api.json'
Write-JsonFile $mockMeta $approved
$index = [pscustomobject]@{ draft=$false; prerelease=$false; tag_name=$tag; assets=@(
    @{ name='release-manifest.json'; state='uploaded'; browser_download_url=$script:Trust.assetBase+$tag+'/release-manifest.json'; size=(Get-Item $mockMeta).Length },
    @{ name=$file; state='uploaded'; browser_download_url=$script:Trust.assetBase+$tag+'/'+$file; size=$approved.bytes }) }
Write-JsonFile $mockApi $index
$script:AssetTransfers=0
$script:SimulateInterruption=$false
function Receive-ReleaseFile($Url,$Path,$Limit,$Source) {
    $chosen = if ($Source -eq 'api') { $mockApi } elseif ($Url.EndsWith('/release-manifest.json')) { $mockMeta }
        elseif ($Source -eq 'adb') { $AdbZip } else {
            $script:AssetTransfers++
            if ($script:SimulateInterruption) {
                [IO.File]::WriteAllBytes($Path, [byte[]](1,2,3))
                Stop-Installer NETWORK_INTERRUPTED 'Simulated incomplete transfer.'
            }
            $ApkPath
        }
    [IO.File]::Copy($chosen,$Path,$false)
}
$clock=[Diagnostics.Stopwatch]::StartNew()
$script:SimulateInterruption=$true
ExpectError NETWORK_INTERRUPTED { Receive-StableRelease }
if ((Get-ChildItem (Join-Path $script:Root apk)).Count -or (Get-ChildItem (Join-Path $script:Root 'build/scratch')).Count) { throw 'Partial transfer persisted' }
$script:SimulateInterruption=$false
Receive-StableRelease
$downloadMs=$clock.ElapsedMilliseconds
$clock.Restart()
Receive-StableRelease
if ($script:AssetTransfers -ne 2) { throw 'Cache was not reused.' }
"PASS local release retry and exact cache reuse. mock first with retry ms=$downloadMs; cached ms=$($clock.ElapsedMilliseconds)"
$index.prerelease=$true
Write-JsonFile $mockApi $index
ExpectError RELEASE_MISSING { Receive-StableRelease }
$cached = Get-VerifiedApk
if ($cached.Sha256 -cne $approved.sha256) { throw 'Verified cache changed' }
$clock.Restart()
Initialize-Adb -Agreed
$adbFirst=$clock.ElapsedMilliseconds
$clock.Restart()
Initialize-Adb
"PASS official archived ADB inputs, extraction and four pinned cached files. mock acquisition ms=$adbFirst; cache ms=$($clock.ElapsedMilliseconds)"

# Replace ADB and Quest functions only inside this detached test process.
$script:writes = [Collections.Generic.List[string]]::new()
$script:versionMode='new'
$script:cancelReplace=$false
$script:installedAfter=$false
$script:replaceApproved=$false
function Initialize-LocalAdbServer {}
function Get-QuestTarget { [pscustomobject]@{ Serial='mock'; TransportId='1'; Model='Quest 3' } }
function Confirm-QuestInstallReadiness {}
function Confirm-SingleUserReplacement {}
function Start-QuestInstallWrite {}
function Request-QuestReplacement {
    if ($script:cancelReplace) { Stop-Installer INSTALL_CANCELLED 'Mock decline.' }
    $script:replaceApproved=$true
}
function Invoke-QuestAdb($Tools,$Quest,[string[]]$Arguments,$Failure) {
    $command=$Arguments -join ' '
    if ($command -match 'uninstall' -and !$script:replaceApproved) { throw 'Unapproved uninstall path' }
    $script:writes.Add($command)
    if ($Arguments[0] -eq 'install') { $script:installedAfter=$true }
    'Success'
}
function Get-InstalledAstroApp($Tools,$Quest,[switch]$CompareSignature) {
    if ($script:installedAfter -or $script:versionMode -eq 'current') {
        return [pscustomobject]@{ VersionCode=$approved.versionCode; VersionName=$approved.versionName; Certificate=$approved.certificateSha256 }
    }
    if ($script:versionMode -eq 'new') { return $null }
    $cert = if ($script:versionMode -eq 'other') { 'f'*64 } else { $approved.certificateSha256 }
    $code = if ($script:versionMode -eq 'newer') { $approved.versionCode+1 } else { $approved.versionCode-1 }
    [pscustomobject]@{ VersionCode=$code; VersionName='0.2.9.0-stage2.9.0'; Certificate=$cert; ApkPath='/data/app/mock/base.apk' }
}
function StartScenario($Mode,$Verb) {
    $script:versionMode=$Mode
    $script:Command=$Verb
    $script:writes.Clear()
    $script:installedAfter=$false
    $script:replaceApproved=$false
}
StartScenario new all
if ((Install-QuestApp) -cne 'installed' -or $script:writes.Count -ne 1 -or $script:writes[0] -match '\s-r\s') { throw 'New install routing differs' }
StartScenario same update-all
if ((Install-QuestApp) -cne 'installed' -or $script:writes.Count -ne 1 -or $script:writes[0] -notmatch '\s-r\s') { throw 'Same signer routing differs' }
StartScenario current update-all
if ((Install-QuestApp) -cne 'current' -or $script:writes.Count) { throw 'Current version attempted a write' }
StartScenario newer update-all
ExpectError ADB_DOWNGRADE { Install-QuestApp }
StartScenario other all
$script:cancelReplace=$true
ExpectError INSTALL_CANCELLED { Install-QuestApp }
if ($script:writes.Count) { throw 'Declined replace attempted writes' }
$script:cancelReplace=$false
if ((Install-QuestApp) -cne 'installed' -or $script:writes.Count -ne 2 -or $script:writes[0] -notmatch 'uninstall') { throw 'Replace routing differs' }
'PASS Quest branches in fixture: new, same-signer preserve (-r), already current, reject downgrade, cancel and approved replacement. Zero device commands.'
