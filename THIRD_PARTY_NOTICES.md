# Third-party notices / 第三者通知

Project-authored code is licensed under the MIT License. Copyright (c) 2026 Junichi Watanabe. The launcher icon was created for this project. Its original vector is retained. [MIT license](LICENSE)

独自コードにはMIT Licenseが適用されます。Copyright (c) 2026 Junichi Watanabe。ランチャーアイコンは本プロジェクトで独自制作し、既存ベクターを保持しています。 [MITライセンス](LICENSE)

## QHYCCD SDK and camera firmware / QHYCCD SDKとカメラファームウェア

The free Android application includes the official QHYCCD Android ARM64 SDK 26.6.8.12 and 94 embedded RAM firmware images with QHYCCD's permission to incorporate them into the finished app. The SDK archive, standalone static library, and individual firmware binaries are outside the release assets and the project's MIT License. The included images remain unmodified and are used for the designated QHY cameras. [QHYCCD official SDK](https://www.qhyccd.com/sdk-demo-and-sample-project/)

無償Androidアプリに公式QHYCCD Android ARM64 SDK 26.6.8.12と内包RAMファームウェア94件を収録します。QHYCCDから完成アプリへの組み込み許諾を取得しています。SDKアーカイブ、静的ライブラリ単体、個別のファームウェアは配布資産および本プロジェクトのMIT適用範囲外です。対象QHYカメラには収録元と同じファームウェアを転送します。 [QHYCCD公式SDK](https://www.qhyccd.com/sdk-demo-and-sample-project/)

## Cypress / Infineon FX3 and legacy Express Logic ThreadX / FX3と旧版ThreadX

Sixty-three firmware images contain the FX3 image signature and the identifier ThreadX ARM9/RVDS Version G5.1.5.1. Their original attribution is retained: **Copyright (c) 1996-2008 Express Logic Inc.** The FX3 SDK source and standalone firmware are outside the release assets. The November 18, 2026 Infineon Developer Community accepted answer concerns the distribution of a RAM-loaded FX3 image based on precompiled SDK libraries, with the full SDK source excluded. It informs the project’s assessment of the finished APK. The old firmware’s terms remain separate from the current Eclipse ThreadX license. [Infineon Developer Community](https://community.infineon.com/t5/USB-superspeed-peripherals/May-a-firmware-image-built-with-the-FX3-SDK-be-offered-for-download-when-the/td-p/1291153)

63件にはFX3形式の識別子とThreadX ARM9/RVDS Version G5.1.5.1の版表記があり、元の **Copyright (c) 1996-2008 Express Logic Inc.** を保持しています。FX3 SDKのソースとファームウェア単体は配布資産の範囲外です。2026年11月18日のInfineon公式コミュニティの採択回答は、プリコンパイル済みSDKライブラリを使い、SDK全体のソースを含めないFX3 RAM転送用イメージの配布に関するもので、完成APKの配布判断に参照しました。旧版ファームウェアの条件は現行Eclipse ThreadXのライセンスと区別しています。 [Infineon Developer Community](https://community.infineon.com/t5/USB-superspeed-peripherals/May-a-firmware-image-built-with-the-FX3-SDK-be-offered-for-download-when-the/td-p/1291153)

## libusb

The APK dynamically loads unmodified upstream libusb v1.0.27 under LGPL 2.1 or later. The original copyright notices and license accompany the APK. Obtain the complete corresponding source, build script, replacement and re-signing tools, and the bilingual instructions alongside the finished APK on the release page. Recipients may modify the work for their own use and reverse engineer it to debug those modifications as provided by LGPL 2.1 section 6. Android requires a compatible certificate for in-place updates. Use a key you control and a separate device when the installed app uses a different certificate. [COPYING](licenses/libusb/COPYING.txt) [Copyright](licenses/libusb/COPYRIGHT.txt) [Replacement instructions](docs/LIBUSB_REPLACEMENT_JA_EN.md)

APKは公式libusb v1.0.27を動的に読み込みます。LGPL 2.1以降の原文と著作権表示をAPKに収録します。リリースページでは完成APKと併せて完全対応ソース、ビルド・交換・再署名ツール、日英手順を提供します。LGPL 2.1第6条の範囲で、利用者は自己使用のための改変と、その改変をデバッグするためのリバースエンジニアリングを行えます。Androidの上書き更新には同一性を満たす証明書が必要です。既存アプリと証明書が異なる場合は、ご自身の署名鍵を使って別端末で試験してください。 [LGPL原文](licenses/libusb/COPYING.txt) [著作権表示](licenses/libusb/COPYRIGHT.txt) [交換手順](docs/LIBUSB_REPLACEMENT_JA_EN.md)

## ZWO Android SDK / ZWO Android SDK

> Our original intention is that users can freely use our SDK.

[Software@ZWO, “ASI ZWO Android Sdk Critical Bugs,” ZWO User Forum](https://bbs.zwoastro.com/d/16038/5)

## libusb 1.0.29

The ZWO USB path uses libusb 1.0.29 under LGPL 2.1 or later. The QHY USB path separately uses libusb 1.0.27.

ZWO側のUSB通信にはLGPL 2.1以降のlibusb 1.0.29を使用します。QHY側では別にlibusb 1.0.27を使用します。

## Android and Windows components / その他の構成要素

| Component / 構成要素 | License and scope / ライセンスと範囲 |
|---|---|
| Android NDK r27c / 27.2.12479018, LLVM | Official Android ARM64 C++ runtime and applicable linked runtime components. Apache License 2.0 with LLVM Exceptions. Preserve applicable legacy UIUC/NCSA and MIT notices and NDK NOTICE files. 公式ARM64ランタイムとリンクされたランタイム構成部分。LLVM例外および該当する旧ライセンス・NDK通知を保持。 |
| libc++ / libc++abi / libunwind / compiler-rt / CRT | NDK and LLVM attributions and license texts for the relevant runtime parts. 該当部分にはNDKとLLVMの帰属・ライセンス原文を適用。 |
| Kotlin stdlib 2.2.10 / JetBrains Annotations 13.0 | Apache License 2.0. Applicable upstream texts and attributions included. Apache 2.0原文と該当する上流の表示を収録。 |
| Android/Gradle build tooling | Development-time tools only. 開発時に取得するビルド用ツール。 |
| .NET Framework and Windows PowerShell | The Installer uses the Windows-provided runtimes. InstallerはWindows標準ランタイムを利用。 |
| Android SDK Platform-Tools 36.0.0 | Obtained separately from Google by the Windows Installer, subject to the applicable Google terms. The archive and necessary files are verified. Windows InstallerがGoogle公式サイトから取得し、ZIPおよび必要ファイルを検証。該当するGoogle利用条件を適用。 |

[License texts and attributions / ライセンス原文と著作権表示](licenses/) [Google Platform-Tools](https://developer.android.com/tools/releases/platform-tools)
