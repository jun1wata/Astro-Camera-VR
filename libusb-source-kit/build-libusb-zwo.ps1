[CmdletBinding()]
param([Parameter(Mandatory)][string]$Ndk,
      [string]$Archive,
      [Parameter(Mandatory)][string]$Output)
$ErrorActionPreference='Stop'
if (!$Archive) { $Archive = Join-Path $PSScriptRoot 'libusb-v1.0.29.zip' }
$src=(Resolve-Path -LiteralPath $Archive).Path
if ((Get-FileHash -LiteralPath $src).Hash -ne 'F3D18A4F0C617BD3DA0B9A4F70DB0397744E0C15C05B709B4DE40BEF5D57D4B2') {
    throw 'Expected the v1.0.29 source archive.'
}
$root=(New-Item -ItemType Directory -Path $Output).FullName
Expand-Archive -LiteralPath $src -DestinationPath $root
$tree=Join-Path $root 'libusb-1.0.29'
$android=Join-Path $tree 'android'
$ndkBuild=Join-Path (Resolve-Path -LiteralPath $Ndk).Path 'ndk-build.cmd'
$makefile = Join-Path $android 'jni\zwo-library-only.mk'
# Limit the NDK build to the upstream library module, not optional examples.
[IO.File]::WriteAllText($makefile, 'include $(call my-dir)/libusb.mk' + [char]10)
& $ndkBuild -C $android "APP_BUILD_SCRIPT=$makefile" APP_ABI=arm64-v8a APP_PLATFORM=android-30 APP_OPTIM=release NDK_DEBUG=0 USE_PC_NAME=1 APP_MODULES=usb-1.0
if($LASTEXITCODE){throw 'Android libusb build failed.'}
$file=Join-Path $android 'libs\arm64-v8a\libusb-1.0.so'
if(!(Test-Path -LiteralPath $file)){throw 'Expected libusb-1.0.so was not produced.'}
Copy-Item -LiteralPath $file -Destination (Join-Path $root 'libusb-1.0.so')
Get-FileHash -LiteralPath (Join-Path $root 'libusb-1.0.so')