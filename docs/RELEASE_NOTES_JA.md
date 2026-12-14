# Astro Camera VR 0.2.9.2 — 製品版

- [v0.2.11.0](RELEASE_NOTES_v0.2.11.0_JA.md)


[English](RELEASE_NOTES_EN.md)

リリースタグ **v0.2.9.2**。Astro Camera VR **0.2.9.2**（versionCode **39**、arm64-v8a）、Windows軽量Installer **1.0.7.4**。

Windows Installer 1.0.7.4では、ADBサーバーが起動していない環境での自動起動およびQuest接続処理を改善しました。アプリ本体0.2.9.2に変更はありません。

- 製品版はデバッグ無効のreleaseビルドです。0.2.9.1からの同一正式署名アップデートと実機確認は公開前の試験項目です。
- QuestにUSBカメラをつなぎ、観測中はWindows PCなしでLIVE表示。RAW8 LIVE、露出等の調整、対応時の8／16ビットRAW＋PNG保存、保存画像の閲覧、診断レポート出力が可能です。
- 0.2.9.1では、Windows Installerによる導入とアプリの実機動作をQuest 2、Quest 3、Quest 3Sで確認済みです。撮像を実機確認した組み合わせはQuest 3とQHY5III585Cです。Quest 2とQuest 3Sの撮像性能、長時間撮像、RAW16保存の個別結果は未確認です。QHY5III585M、QHY5III462M、QHY5III678Mには試験プロファイルがありますが、現行SDK版に対する試験LIVEの条件を満たさず、本ビルドでの撮像を確認していません。 [対応機種](COMPATIBILITY_JA.md)
- Windows 11 x64では **Astro-Camera-VR-Installer.exe** を取得し、**SHA256SUMS.txt** と照合して **インストール** を選びます。取得だけ行う場合は **APKのダウンロードのみ**、独自の導入手順がある場合は添付の正式署名APKを利用できます。 [インストール説明書](INSTALL_JA.md)
- USBデータ通信と安定した給電を確保してください。長時間の連続撮像や他の機材構成は確認範囲に限りがあります。**診断** で英文レポートを作成し、内容を確認のうえ手動で投稿してください。 [既知の制限](LIMITATIONS_JA.md) [診断報告先](https://github.com/jun1wata/Astro-Camera-VR/issues/new)
- 独自コードはMITです。完成APKには個別の組み込み許諾でQHYCCD構成要素を収録します。libusb対応ソースと交換手順を同時に配布します。 [LICENSE](../LICENSE) [第三者通知](../THIRD_PARTY_NOTICES.md)

## 添付資産

- **Astro-Camera-VR-Installer.exe**、**Astro-Camera-VR_v0.2.9.2.apk**
- **release-manifest.json**、**Astro-Camera-VR-release.cer**、**SHA256SUMS.txt**
- **libusb-source-kit.zip**、**LIBUSB_REPLACEMENT_JA_EN.md**、**THIRD_PARTY_NOTICES.md**、**LICENSE**、**Astro-Camera-VR_licenses.zip**
- **Astro-Camera-VR_v0.2.9.2-source.zip**
