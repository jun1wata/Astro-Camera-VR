# Meta Questへのインストール

[English](INSTALL_EN.md) · [操作マニュアル](USER_GUIDE_JA.md)

## 1. WindowsとQuestの準備

Windows 11 x64、インターネット接続、USBデータ通信ケーブル、開発者モードを有効にしたQuestを用意します。開発者モードにはMetaの開発者アカウント設定が必要です。Meta Horizonモバイルアプリでペアリング済みの機器を開き、**ヘッドセットの設定 → 開発者モード** を有効にします。QuestにUSBデバッグ確認が表示されたら、信頼できるPCに対して許可します。WindowsがQuestを認識しない場合のOculus ADBドライバーもMetaの公式手順で案内されています。 [Metaの設定とWindowsドライバー](https://developers.meta.com/vr/documentation/native/android/mobile-device-setup/)

インストーラーは完成済みの署名APKと、必要時にGoogle公式Platform-Toolsを取得します。通常利用にAndroid Studio、Java／JDKの手動導入、Android SDK、NDK、Gradle、CMake、Python、QHY SDKの手動取得、ローカルAPKビルド、利用者固有署名鍵の作成は不要です。

## 2. Windows Installerを取得する

**[Windows Installer 1.0.8.0をダウンロード（.exe）](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)** · Windows 11 x64 · 無料 · 約87 KB

**v71（v0.2.10.31）に更新する場合は上のInstaller 1.0.8.0を使ってください。** 旧版ではv71を取得できません。 [リリース](https://github.com/jun1wata/Astro-Camera-VR/releases/tag/v0.2.10.31)

通常の導入で取得するファイルは **Astro-Camera-VR-Installer.exe** だけです。GitHubの **Code → Download ZIP** で取得できるのはソースコードです。アプリの導入にはInstallerのEXEを使います。

**手動での照合は任意です。** 照合する場合は [SHA256SUMS.txt](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/SHA256SUMS.txt) を取得し、一覧のEXEのSHA-256を次のPowerShellコマンドの結果と比較します。Installerが取得するAPKは自動で検証されます。

~~~powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Astro-Camera-VR-Installer.exe
~~~

WindowsのEXEにはAuthenticode署名がありません。SmartScreen等の警告が表示される場合は取得元とチェックサムを照合し、警告・隔離の内容を記録してください。セキュリティ機能は有効のまま使います。Android APKには別個の正式署名があります。 [Releases](https://github.com/jun1wata/Astro-Camera-VR/releases) [Microsoft SmartScreen](https://learn.microsoft.com/windows/apps/package-and-deploy/smartscreen-reputation)

## 3. インストールする

1. Astro Camera VRが動作中なら閉じ、QHYカメラをQuestから外します。QuestとPCをUSBデータ通信ケーブルで接続し、USBデバッグ確認が出たら許可します。
2. **Astro-Camera-VR-Installer.exe** を起動し、画面の言語切り替えで日本語か英語を選択します。**接続を確認** を押します。初回は接続ツールの取得が先に必要な場合があります。
3. **インストール** を押します。初回にGoogle接続ツールの利用条件が表示されたら確認します。Installerはmanifest、APKの容量・SHA-256・APKの署名証明書を確認してから、選択したQuestへ導入します。
4. **100%** と **インストールが完了しました** を確認して **終了** を押します。PCとのUSBを外し、QHYカメラをQuestへつなぎます。**ライブラリ → 提供元不明（Unknown Sources）** からAstro Camera VRを起動し、USBアクセスを許可して **接続** を押します。 [Metaのアプリ起動手順](https://developers.meta.com/vr/documentation/android-apps/enable-developer-mode/)

![PCケーブルを外した後のQuestと給電USBハブ経由のカメラ接続構成](../images/system_image.jpg)

*導入完了後にカメラをつなぐ際のシステム例です。*

## 4. APK取得のみ・更新・既存データ

**APKのダウンロードのみ** ではQuestを接続せずにAPKを取得して検証できます。**APKを表示** で保存場所を開けます。ADBでの導入手順を既に把握している場合は、同じ正式署名 [Astro-Camera-VR_v0.2.10.31.apk](https://github.com/jun1wata/Astro-Camera-VR/releases/download/v0.2.10.31/Astro-Camera-VR_v0.2.10.31.apk) をReleasesから直接取得できます。導入前にSHA-256を確認します。

カメラを外しQuestをPCへ接続して **アップデート** を選びます。同一正式証明書の新版は上書き更新されます。完全に同じ版なら最新として上書きを省略します。異なる署名の旧開発版・試験版等からは入れ替えが必要な場合があります。設定や保存画像を先に保全し、不明な場合はキャンセルします。Installerが旧アプリを削除する前に確認が表示されます。

導入後に撮影を始める場合は、操作マニュアルの [SSDへのSER録画](USER_GUIDE_JA.md#ser-recording) と [フラット補正](USER_GUIDE_JA.md#flat-correction) をご覧ください。

## 5. トラブルシューティング

- **Questが未検出／承認待ち** — 開発者モード、USBデータ通信ケーブル、Quest側の確認を見直します。必要ならデータポートを変更し、Metaのドライバー案内を確認します。
- **ダウンロード・検証の失敗** — 正式Releasesの取得を再試行し、公開ハッシュと比較します。不一致のファイルは使わないでください。
- **アプリが通常一覧に表示されない** — 導入結果を確認し、**ライブラリ → 提供元不明** を開き直します。QuestのポリシーやHorizon OSによって表示条件が異なる場合があります。
- **報告** — **ログフォルダーを開く** でログを確認し、個人情報を確認したうえで、Installerとアプリの版、エラー表示、USB構成を共有します。 [診断と報告](USER_GUIDE_JA.md)
