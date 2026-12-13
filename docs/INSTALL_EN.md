# Install Astro Camera VR on Meta Quest

[日本語](INSTALL_JA.md) · [Operation manual](USER_GUIDE_EN.md)

## 1. Prepare Windows and Quest

You need Windows 11 x64, internet access, a USB data cable, and a Quest with Developer Mode enabled. Developer Mode requires a Meta developer account. In the Meta Horizon mobile app, open your paired headset and go to **Headset Settings → Developer Mode**. If Quest prompts you to allow USB debugging, approve it for a PC you trust. Meta’s official instructions also cover the Oculus ADB driver if Windows does not recognize the headset. [Meta setup and Windows driver](https://developers.meta.com/vr/documentation/native/android/mobile-device-setup/)

The Installer downloads the finished, signed APK and fetches Google’s official Platform-Tools when needed. For normal use, you do not need Android Studio, a manual Java or JDK installation, the Android SDK, NDK, Gradle, CMake, Python, a manually downloaded QHY SDK, a local APK build, or a personal signing key.

## 2. Download the Windows Installer

**[Download Windows Installer 1.0.8.0 (.exe)](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)** · Windows 11 x64 · Free · About 87 KB

**Use Installer 1.0.8.0 above for v71 (v0.2.10.31).** Older installers cannot fetch v71. [Release](https://github.com/jun1wata/Astro-Camera-VR/releases/tag/v0.2.10.31)

For a normal installation, all you need to download is **Astro-Camera-VR-Installer.exe**. On GitHub, **Code → Download ZIP** downloads the source code. Use the Installer EXE to install the app.

**Optional manual check**. You can download [SHA256SUMS.txt](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/SHA256SUMS.txt) and compare the listed SHA-256 for the EXE with the output of the following PowerShell command. The Installer automatically verifies the APK it downloads.

~~~powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Astro-Camera-VR-Installer.exe
~~~

The Windows EXE has no Authenticode signature. If SmartScreen or another security tool issues a warning, verify the source and checksum and note the warning or quarantine details. Keep security protections enabled. The Android APK has its own official signature. [Releases](https://github.com/jun1wata/Astro-Camera-VR/releases) [Microsoft SmartScreen](https://learn.microsoft.com/windows/apps/package-and-deploy/smartscreen-reputation)

## 3. Install

1. If Astro Camera VR is running, close it. Disconnect the QHY camera from Quest. Connect Quest to the PC with a USB data cable and approve USB debugging if prompted.
2. Run **Astro-Camera-VR-Installer.exe**. Select Japanese or English using the language controls, then select **Check connection**. On first use, you may need to download the connection tools first.
3. Select **Install**. Review the terms for Google’s connection tools if shown. The Installer checks the manifest and the APK’s size, SHA-256, and signing certificate before installing on the selected Quest.
4. Wait for **100%** and **Installation complete**, then select **Finish**. Disconnect the PC cable and connect the QHY camera to Quest. Open **Astro Camera VR** in **Library → Unknown Sources**, allow USB access, and select **Connect**. [Meta’s instructions for opening the app](https://developers.meta.com/vr/documentation/android-apps/enable-developer-mode/)

![Quest connected to the camera through a powered USB hub after the PC cable is removed](../images/system_image.jpg)

*Example system layout for connecting the camera after installation.*

## 4. APK downloads, updates, and existing data

**Download APK Only** downloads and verifies the APK without connecting Quest. **Show APK** opens its location. If you already know how to install with ADB, you can download the same officially signed [Astro-Camera-VR_v0.2.10.31.apk](https://github.com/jun1wata/Astro-Camera-VR/releases/download/v0.2.10.31/Astro-Camera-VR_v0.2.10.31.apk) directly from Releases. Verify its SHA-256 before installing.

Disconnect the camera, connect Quest to the PC, and select **Update**. A newer version with the same official signing certificate updates the installed app in place. If the exact same version is already installed, the Installer reports that it is current and skips the update. Switching from a differently signed development or test build may require replacing the existing app. Back up your settings and saved images first, and cancel if you are unsure. The Installer asks for confirmation before removing the existing app.

After installation, see [SER recording to SSD](USER_GUIDE_EN.md#ser-recording) and [flat correction](USER_GUIDE_EN.md#flat-correction) in the user guide.

## 5. Troubleshooting

- **Quest is undetected or awaiting approval** — Check Developer Mode, the USB data cable, and the prompt on Quest. If needed, try another data port and review Meta’s driver instructions.
- **Download or verification fails** — Try downloading again from the official Releases page and compare the published hash. Do not use a file with a different hash.
- **The app is missing from the regular app list** — Check the installation result and reopen **Library → Unknown Sources**. Visibility can depend on Quest policy or the Horizon OS version.
- **Reporting an issue** — Select **Open log folder** and review the logs for personal information. Share the Installer and app versions, the error message, and your USB setup. [Diagnostics and reporting](USER_GUIDE_EN.md)