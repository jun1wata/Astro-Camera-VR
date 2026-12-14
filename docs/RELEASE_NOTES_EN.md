# Astro Camera VR 0.2.9.2 — Production build

- [v0.2.11.0](RELEASE_NOTES_v0.2.11.0_EN.md)


[日本語](RELEASE_NOTES_JA.md)

Release tag **v0.2.9.2**. Astro Camera VR **0.2.9.2** (versionCode **39**, arm64-v8a), lightweight Windows Installer **1.0.7.4**.

Windows Installer 1.0.7.4 improves automatic ADB server startup and Quest connection handling when the ADB server is not running. The Astro Camera VR 0.2.9.2 application remains unchanged.

- The production APK uses the non-debuggable release build. The same-signer update from 0.2.9.1 and device checks are part of prerelease testing.
- USB camera live preview on Quest, without a Windows PC during capture. Adjust exposure and camera controls in RAW8 LIVE, save RAW + PNG in 8-bit or 16-bit when enabled, review saved captures, and export diagnostics.
- Windows Installer installation and app operation were verified on Quest 2, Quest 3, and Quest 3S for version 0.2.9.1. Capture was verified on Quest 3 with QHY5III585C. Capture performance, extended capture, and RAW16 saving remain unverified individually on Quest 2 and Quest 3S. QHY5III585M, QHY5III462M and QHY5III678M have experimental profiles with no confirmed capture on this build. The shipped SDK version blocks the trial LIVE path. [Compatibility](COMPATIBILITY_EN.md)
- On Windows 11 x64, download **Astro-Camera-VR-Installer.exe**, check **SHA256SUMS.txt**, and select **Install**. Use **Download APK Only** or the attached signed APK if you manage your own deployment. [Installation guide](INSTALL_EN.md)
- Use a USB data path and appropriate power. Long continuous capture and other hardware arrangements have limited verification. Use **Diag** to generate an English report, review it and submit it manually. [Known limitations](LIMITATIONS_EN.md) [Report an issue](https://github.com/jun1wata/Astro-Camera-VR/issues/new)
- Project code is MIT. The assembled APK includes QHYCCD components under the applicable inclusion permission. libusb corresponding source and the replacement instructions accompany the app. [LICENSE](../LICENSE) [Third-party notices](../THIRD_PARTY_NOTICES.md)

## Attached assets

- **Astro-Camera-VR-Installer.exe**, **Astro-Camera-VR_v0.2.9.2.apk**
- **release-manifest.json**, **Astro-Camera-VR-release.cer**, **SHA256SUMS.txt**
- **libusb-source-kit.zip**, **LIBUSB_REPLACEMENT_JA_EN.md**, **THIRD_PARTY_NOTICES.md**, **LICENSE**, **Astro-Camera-VR_licenses.zip**
- **Astro-Camera-VR_v0.2.9.2-source.zip**
