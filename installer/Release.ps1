function Assert-LocalRegularFile([string] $Path) {
    if ([IO.File]::Exists($Path) -and ([IO.File]::GetAttributes($Path) -band [IO.FileAttributes]::ReparsePoint)) {
        Stop-Installer LOCAL_PATH 'A cache entry is a file-system link.'
    }
}

function Receive-ReleaseFile([string] $Url, [string] $Path, [long] $Limit, [string] $Source) {
    try { [AstroRelease.HttpsDownload]::Get($Url, $Path, $Limit, $Source) }
    catch {
        $message = $_.Exception.GetBaseException().Message
        if ($message -match '^\[[A-Z_]+\] ') { throw $message }
        Stop-Installer NETWORK_INTERRUPTED 'Transfer was interrupted or the destination could not be written. Retry.'
    }
}

function Get-ReleaseAsset($Release, [string] $Name, [long] $Limit) {
    $assets = @($Release.assets | Where-Object { $_.name -ceq $Name -and $_.state -ceq 'uploaded' })
    $url = $script:Trust.assetBase + $Release.tag_name + '/' + $Name
    if ($assets.Count -ne 1 -or $assets[0].browser_download_url -cne $url -or
        $assets[0].size -isnot [ValueType] -or $assets[0].size -lt 1 -or $assets[0].size -gt $Limit) {
        Stop-Installer RELEASE_ASSET 'The release asset is missing, duplicated, or inconsistent.'
    }
    $assets[0]
}

function Confirm-ReleaseTrust {
    if ($script:Trust.certificateSha256 -cnotmatch '^[0-9a-f]{64}$') {
        Stop-Installer RELEASE_TRUST_PENDING 'This preview has no official signing certificate. APK installation is disabled.'
    }
}

function Confirm-ReleaseMetadata($Metadata) {
    $version = [string]$Metadata.versionName
    # Accept the already-tested, formally signed v71 binary without changing its version or signature.
    $legacyStage = $version -cmatch '^(0\.((?:0|[1-9][0-9]{0,4})\.(?:0|[1-9][0-9]{0,4})\.(?:0|[1-9][0-9]{0,4})))-stage\2$'
    $released71 = $version -ceq '0.2.10.31-qhy-raw16-trial' -and $Metadata.versionCode -eq 71
    # Accept the multi-camera release and retain the existing v71 fallback.
    $released89 = $version -ceq '0.2.11.0' -and $Metadata.versionCode -eq 89
    if ($Metadata.schema -ne 1 -or $Metadata.packageName -cne $script:Trust.packageName -or
        $Metadata.androidAbi -cne 'arm64-v8a' -or (!$legacyStage -and !$released71 -and !$released89)) {
        Stop-Installer RELEASE_METADATA 'Release manifest version or package is invalid.'
    }
    $tag = 'v' + $version.Split('-')[0]
    $file = "Astro-Camera-VR_$tag.apk"
    $min = [version]'0.0.0'
    if ($Metadata.tag -cne $tag -or $Metadata.file -cne $file -or
        ($Metadata.versionCode -isnot [int] -and $Metadata.versionCode -isnot [long]) -or
        $Metadata.versionCode -lt $script:Trust.minimumVersionCode -or $Metadata.versionCode -gt [int]::MaxValue -or
        ($Metadata.bytes -isnot [int] -and $Metadata.bytes -isnot [long]) -or
        $Metadata.bytes -lt 1 -or $Metadata.bytes -gt 64MB -or $Metadata.sha256 -cnotmatch '^[0-9a-f]{64}$' -or
        $Metadata.certificateSha256 -cne $script:Trust.certificateSha256 -or
        [string]$Metadata.minimumInstaller -cnotmatch '^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}$' -or
        ![version]::TryParse([string]$Metadata.minimumInstaller, [ref]$min) -or $min -gt [version]$script:Trust.installerVersion) {
        Stop-Installer RELEASE_METADATA 'Release metadata differs from installer policy.'
    }
}

function Get-ApkSigner($Tools, [string] $ApkPath) {
    try { $signed = [AstroRelease.Apk]::Verify($ApkPath) }
    catch { Stop-Installer APK_SIGNATURE $_.Exception.GetBaseException().Message }
    if ($signed.Package -cne $script:Trust.packageName) { Stop-Installer APK_PACKAGE 'APK package is not Astro Camera VR.' }
    [pscustomobject]@{ Sha256 = $signed.Certificate; VersionCode = $signed.VersionCode; VersionName = $signed.VersionName }
}

function Confirm-ReleaseApk($Metadata, [string] $Path) {
    Confirm-ReleaseTrust
    Confirm-ReleaseMetadata $Metadata
    Assert-LocalRegularFile $Path
    if (![IO.File]::Exists($Path) -or (Get-Item -LiteralPath $Path).Length -ne $Metadata.bytes) {
        Stop-Installer APK_SIZE 'APK file is missing or has a different size.'
    }
    if ((Get-Sha256 $Path) -cne $Metadata.sha256) { Stop-Installer HASH_MISMATCH 'APK SHA-256 differs.' }
    $signer = Get-ApkSigner $null $Path
    if ($signer.Sha256 -cne $script:Trust.certificateSha256) { Stop-Installer APK_CERTIFICATE 'APK signing certificate differs.' }
    if ($signer.VersionCode -ne $Metadata.versionCode -or $signer.VersionName -cne $Metadata.versionName) {
        Stop-Installer APK_VERSION 'Signed APK version differs from the release manifest.'
    }
    [pscustomobject]@{ Path = $Path; Sha256 = $Metadata.sha256; Certificate = $signer.Sha256
        VersionCode = $signer.VersionCode; VersionName = $signer.VersionName }
}

function Get-VerifiedApk {
    Confirm-ReleaseTrust
    $receipt = Join-Path $script:Root 'manifests/latest-verified.json'
    Assert-LocalRegularFile $receipt
    if (![IO.File]::Exists($receipt)) { Stop-Installer RELEASE_MISSING 'Download a verified APK first.' }
    $metadata = Read-JsonFile $receipt
    Confirm-ReleaseMetadata $metadata
    $path = Join-Path $script:Root ('apk/' + $metadata.file)
    Confirm-ReleaseApk $metadata $path
}

function Receive-StableRelease {
    Confirm-ReleaseTrust
    Write-InstallerEvent @{ type = 'phase'; phase = 'release'; percent = 15 }
    $scratch = New-ScratchPath
    [IO.Directory]::CreateDirectory($scratch) | Out-Null
    try {
        $index = Join-Path $scratch 'release.json'
        Receive-ReleaseFile $script:Trust.latest $index 1MB 'api'
        $release = Read-JsonFile $index
        if ($release.draft -isnot [bool] -or $release.draft -or $release.prerelease -isnot [bool] -or $release.prerelease -or
            $release.tag_name -cnotmatch '^v0\.\d{1,5}\.\d{1,5}\.\d{1,5}$') {
            Stop-Installer RELEASE_MISSING 'No eligible stable release.'
        }
        $manifestAsset = Get-ReleaseAsset $release 'release-manifest.json' 32KB
        $manifest = Join-Path $scratch 'manifest.json'
        Receive-ReleaseFile $manifestAsset.browser_download_url $manifest $manifestAsset.size 'asset'
        if ((Get-Item -LiteralPath $manifest).Length -ne $manifestAsset.size) { Stop-Installer RELEASE_METADATA 'Truncated release manifest.' }
        $meta = Read-JsonFile $manifest
        Confirm-ReleaseMetadata $meta
        $asset = Get-ReleaseAsset $release $meta.file 64MB
        if ($release.tag_name -cne $meta.tag -or $asset.size -ne $meta.bytes) {
            Stop-Installer RELEASE_METADATA 'Release assets disagree with their manifest.'
        }
        $receipt = Join-Path $script:Root 'manifests/latest-verified.json'
        Assert-LocalRegularFile $receipt
        if ([IO.File]::Exists($receipt)) {
            $prior = Read-JsonFile $receipt
            Confirm-ReleaseMetadata $prior
            if ($prior.versionCode -gt $meta.versionCode -or
                ($prior.versionCode -eq $meta.versionCode -and ($prior.sha256 -cne $meta.sha256 -or $prior.versionName -cne $meta.versionName))) {
                Stop-Installer APK_DOWNGRADE 'Release changed without an increased version or is older than the last verified release.'
            }
        }
        $dest = Join-Path $script:Root ('apk/' + $meta.file)
        Assert-LocalRegularFile $dest
        Write-InstallerEvent @{ type = 'release'; version = $meta.versionName }
        if ([IO.File]::Exists($dest) -and (Get-Item -LiteralPath $dest).Length -eq $meta.bytes -and (Get-Sha256 $dest) -ceq $meta.sha256) {
            Write-InstallerEvent @{ type = 'phase'; phase = 'verify'; percent = 81 }
            $apk = Confirm-ReleaseApk $meta $dest
            Write-RunLog 'Verified cached release {release-version}.' -VerifiedReleaseVersion $apk.VersionName
        } else {
            Write-InstallerEvent @{ type = 'phase'; phase = 'download'; percent = 40 }
            $temp = Join-Path $scratch $meta.file
            Receive-ReleaseFile $asset.browser_download_url $temp $meta.bytes 'asset'
            Write-InstallerEvent @{ type = 'phase'; phase = 'verify'; percent = 81 }
            $apk = Confirm-ReleaseApk $meta $temp
            if ([IO.File]::Exists($dest)) { [IO.File]::Replace($temp, $dest, (Join-Path $scratch 'previous.apk')) }
            else { [IO.File]::Move($temp, $dest) }
            $apk.Path = $dest
            Write-RunLog "Verified downloaded release {release-version} / $($meta.bytes) bytes / SHA-256 $($apk.Sha256)" -VerifiedReleaseVersion $apk.VersionName
        }
        Write-JsonFile $receipt $meta
        Write-InstallerEvent @{ type = 'apk'; path = $apk.Path; sha256 = $apk.Sha256; version = $apk.VersionName }
    } finally { Remove-OwnedScratch $scratch }
}

function Get-ToolPaths {
    $dir = Join-Path $script:Root 'adb/platform-tools'
    if ([IO.Directory]::Exists($dir) -and ([IO.File]::GetAttributes($dir) -band [IO.FileAttributes]::ReparsePoint)) {
        Stop-Installer LOCAL_PATH 'ADB cache is a directory link.'
    }
    if ([IO.Directory]::Exists($dir) -and @(Get-ChildItem -Force -LiteralPath $dir | Where-Object {
        $_.PSIsContainer -or $_.Name -cnotin $script:AdbLock.files.PSObject.Properties.Name
    }).Count) { Stop-Installer LOCAL_PATH 'Unexpected files in ADB executable directory.' }
    foreach ($item in $script:AdbLock.files.PSObject.Properties) {
        $path = Join-Path $dir $item.Name
        Assert-LocalRegularFile $path
        Confirm-Hash $path $item.Value $item.Name
    }
    @{ Adb = Join-Path $dir 'adb.exe' }
}

function Initialize-Adb([switch] $Agreed) {
    try { Get-ToolPaths | Out-Null; Write-RunLog 'Verified cached ADB 36.0.0.'; return }
    catch { if ($_.Exception.Message -notmatch '^\[(FILE_MISSING|HASH_MISMATCH)\]') { throw } }
    if (!$Agreed) { Stop-Installer ADB_TERMS 'Review the Google Platform-Tools terms before downloading.' }
    Write-InstallerEvent @{ type = 'phase'; phase = 'adb'; percent = 86 }
    $archive = Join-Path $script:Root ('downloads/' + $script:AdbLock.file)
    Assert-LocalRegularFile $archive
    $scratch = New-ScratchPath
    [IO.Directory]::CreateDirectory($scratch) | Out-Null
    try {
        if (![IO.File]::Exists($archive) -or (Get-Sha256 $archive) -cne $script:AdbLock.sha256) {
            $temp = Join-Path $scratch 'adb.zip'
            Receive-ReleaseFile $script:AdbLock.url $temp $script:AdbLock.bytes 'adb'
            Confirm-Hash $temp $script:AdbLock.sha256 'Google Platform-Tools'
            if ([IO.File]::Exists($archive)) { [IO.File]::Replace($temp, $archive, $null) }
            else { [IO.File]::Move($temp, $archive) }
        }
        # Extract only the four pinned entries from the authenticated Google archive.
        $stage = Join-Path $scratch 'platform-tools'
        [IO.Directory]::CreateDirectory($stage) | Out-Null
        $zip = [IO.Compression.ZipFile]::OpenRead($archive)
        try {
            foreach ($entry in $zip.Entries) { Assert-SafeZipName $entry.FullName }
            foreach ($pin in $script:AdbLock.files.PSObject.Properties) {
                $entries = @($zip.Entries | Where-Object FullName -CEQ ('platform-tools/' + $pin.Name))
                if ($entries.Count -ne 1) { Stop-Installer ZIP_UNSAFE 'Missing or duplicated ADB archive member.' }
                if ((($entries[0].ExternalAttributes -shr 16) -band 0xf000) -eq 0xa000) {
                    Stop-Installer ZIP_UNSAFE 'ADB archive member is a link.'
                }
                $file = Join-Path $stage $pin.Name
                [IO.Compression.ZipFileExtensions]::ExtractToFile($entries[0], $file, $false)
                Confirm-Hash $file $pin.Value $pin.Name
            }
        } finally { $zip.Dispose() }
        $target = Join-Path $script:Root 'adb/platform-tools'
        if ([IO.Directory]::Exists($target)) {
            [IO.Directory]::Move($target, (Join-Path $scratch 'old'))
        }
        [IO.Directory]::Move($stage, $target)
        Get-ToolPaths | Out-Null
    } finally { Remove-OwnedScratch $scratch }
}
